package cz.olda.tasks.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import java.time.Clock
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What asks for a sync about a minute after an edit.
 *
 * The waiting is not politeness: a Room flow emits on Room's own executor, so there is nothing to
 * see in the same breath as the write — Phase 3's `ReminderSyncTest` learnt that the hard way.
 */
@RunWith(AndroidJUnit4::class)
class SyncTriggerTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var scope: CoroutineScope
    private val asks = AtomicInteger(0)
    private var inbox = 0L

    private val clock = Clock.system(ZoneId.of("Europe/Prague"))

    @Before
    fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao(), clock)
        inbox = lists.inboxId()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun close() {
        scope.cancel()
        db.close()
    }

    private fun start() {
        SyncTrigger(scope, db.taskDao(), db.listDao()) { asks.incrementAndGet() }.start()
    }

    /**
     * Waits for the count to reach [target], or gives up — a flow arrives when Room says so.
     *
     * Five seconds, not two: at two it failed twice in full-suite runs and passed every time on
     * its own, which is a test crying wolf rather than a product that breaks under load. A test
     * that fails for being impatient costs more than it is worth.
     */
    private suspend fun waitForAsks(target: Int): Int {
        repeat(100) {
            if (asks.get() >= target) return asks.get()
            delay(50)
        }
        return asks.get()
    }

    @Test
    fun writingATaskAsksForASync() = runBlocking {
        start()
        waitForAsks(0)
        val before = asks.get()

        repo.add("Zavolat zubaři", inbox, null, null, 4)

        assertTrue("a write must ask for a sync", waitForAsks(before + 1) > before)
    }

    @Test
    fun writingAListAsksForASync() = runBlocking {
        start()
        waitForAsks(0)
        val before = asks.get()

        lists.createList("Práce")

        assertTrue("a list is synced too", waitForAsks(before + 1) > before)
    }

    /**
     * Starting must not ask by itself. Phase 3's reminders arrived late because the alarm was
     * re-booked on every write to the table, spending an allowance Android only grants a handful of
     * times an hour; the same lesson applies to a sync that fires on nothing happening.
     */
    @Test
    fun theFirstEmissionIsNotAChange() = runBlocking {
        start()
        delay(500)

        assertEquals("opening the app is its own trigger, not this one", 0, asks.get())
    }

    @Test
    fun aBurstOfWritesIsNotOneAskPerKeystroke() = runBlocking {
        start()
        waitForAsks(0)

        repeat(5) { repo.add("Úkol $it", inbox, null, null, 4) }
        waitForAsks(1)
        delay(300)

        // The debounce is WorkManager's REPLACE policy, not this class's job, so a handful of asks
        // is correct. What must not happen is nothing at all.
        assertTrue("at least one ask", asks.get() >= 1)
        assertTrue("and not more asks than writes", asks.get() <= 6)
    }
}
