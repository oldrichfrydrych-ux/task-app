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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    private lateinit var trigger: SyncTrigger

    private fun start() {
        trigger = SyncTrigger(scope, db.taskDao(), db.listDao()) { asks.incrementAndGet() }
        trigger.start()
    }

    /**
     * Waits for the count to reach [target], or gives up — a flow arrives when Room says so.
     *
     * Five seconds, not two: at two it failed twice in full-suite runs and passed every time on
     * its own, which is a test crying wolf rather than a product that breaks under load. A test
     * that fails for being impatient costs more than it is worth.
     */
    private suspend fun waitForAsks(target: Int, steps: Int = 100): Int {
        repeat(steps) {
            if (asks.get() >= target) return asks.get()
            delay(50)
        }
        return asks.get()
    }

    /**
     * Waits until the collector over the table [probe] writes to is really collecting.
     *
     * `waitForAsks(0)` used to stand here, and settled nothing at all: the count is already at
     * least zero, so it returned without waiting once. That left every test below racing the
     * thing it means to measure. [SyncTrigger.start] launches its two collectors on
     * [Dispatchers.Default] — tasks first, lists second — so they subscribe only when that pool
     * gets round to them, while the write goes ahead on Room's executor regardless. A write that
     * lands before its own collector has subscribed *becomes* that collector's first emission,
     * which `drop(1)` throws away on purpose, and so asks for nothing. On a busy phone the list
     * collector, launched second, lost that race.
     *
     * A dropped emission cannot be watched from out here, so liveness is proven the only way it
     * shows: write, and see an ask. A probe swallowed as the dropped first emission leaves the
     * collector subscribed, so a later probe is answered — hence the retry rather than one go.
     */
    private suspend fun warmUp(what: String, probe: suspend () -> Unit) {
        repeat(5) {
            val before = asks.get()
            probe()
            if (waitForAsks(before + 1, steps = 40) > before) return
        }
        fail("$what never started collecting, so no write could ask for a sync")
    }

    @Test
    fun writingATaskAsksForASync() = runBlocking {
        start()
        warmUp("the task collector") { repo.add("Zahřívací úkol", inbox, null, null, 4) }
        val before = asks.get()

        repo.add("Zavolat zubaři", inbox, null, null, 4)

        assertTrue("a write must ask for a sync", waitForAsks(before + 1) > before)
    }

    @Test
    fun writingAListAsksForASync() = runBlocking {
        start()
        warmUp("the list collector") { lists.createList("Zahřívací seznam") }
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
        warmUp("the task collector") { repo.add("Zahřívací úkol", inbox, null, null, 4) }
        val before = asks.get()

        repeat(5) { repo.add("Úkol $it", inbox, null, null, 4) }
        waitForAsks(before + 1)
        delay(300)

        // The debounce is WorkManager's REPLACE policy, not this class's job, so a handful of asks
        // is correct. What must not happen is nothing at all. Counted from [before], because the
        // warm-up above has asked once already.
        val asked = asks.get() - before
        assertTrue("at least one ask", asked >= 1)
        assertTrue("and not more asks than writes", asked <= 6)
    }

    /**
     * The race the list test lost on 1 December, made certain instead of occasional.
     *
     * The collectors are launched onto a [Dispatchers.Default] that is already full, so neither
     * has subscribed when the write below happens — the exact ordering a busy phone produced by
     * accident. Without the warm-up in [warmUp] this fails every time, which is what makes it the
     * regression test for that warm-up rather than another test of the trigger.
     */
    @Test
    fun aWriteSurvivesACollectorThatStartsLate() = runBlocking {
        repeat(16) { scope.launch { Thread.sleep(400) } }
        start()

        warmUp("the list collector") { lists.createList("Zahřívací seznam") }
        val before = asks.get()

        lists.createList("Práce")

        assertTrue("a late collector must still see a write", waitForAsks(before + 1) > before)
    }

    /**
     * The bug of 2 December: an edit-debounced run cancelled itself, every time.
     *
     * `SyncScheduling.enqueueAfterEdit` is REPLACE, so an ask while that run is in flight kills
     * it. The run writes to `tasks` as it goes — `setSyncState` after each push, whole rows on a
     * pull — Room invalidates, this trigger asks, and WorkManager cancels the very run that made
     * the write. Seen twice on the phone, the second time with the replacement work scheduled
     * 28 ms before `was cancelled` in the same log.
     *
     * So nothing is asked for at all while a run is in flight. The write is answered **inside**
     * the run, by going round a second time — a write that arrived mid-run cannot be in what the
     * run already read. Asking once the run ends was tried first and is not good enough: the ask
     * still lands while `doWork` is finishing, so `REPLACE` still has a live run to kill. On the
     * phone that race was lost once and won once, 38 ms apart.
     */
    @Test
    fun aWriteDuringASyncSendsTheRunRoundAgainInsteadOfAsking() = runBlocking {
        start()
        warmUp("the task collector") { repo.add("Zahřívací úkol", inbox, null, null, 4) }
        val before = asks.get()
        var passes = 0

        trigger.whileSyncing {
            passes++
            if (passes == 1) {
                repo.add("Zapsáno za běhu synchronizace", inbox, null, null, 4)
                delay(500)
            }
        }

        assertEquals("a write the run could not have seen must send it round again", 2, passes)
        assertEquals("and nothing may ask, because an ask cancels the run", before, asks.get())
    }

    /** One extra pass, not a loop: the second pass writes shadows of its own. */
    @Test
    fun theRunGoesRoundAgainOnlyOnce() = runBlocking {
        start()
        warmUp("the task collector") { repo.add("Zahřívací úkol", inbox, null, null, 4) }
        var passes = 0

        trigger.whileSyncing {
            passes++
            repo.add("Zápis pokaždé $passes", inbox, null, null, 4)
            delay(400)
        }

        assertEquals("a run that writes every pass must still stop at two", 2, passes)
    }
}
