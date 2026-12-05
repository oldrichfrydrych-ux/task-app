package cz.olda.tasks.platform

import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.GoalEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.share.InboxContract
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Within a second", which is Olda's own acceptance for this phase.
 *
 * The notification hangs off Room's invalidation tracker rather than off a list of call sites,
 * because the write that matters most is the one nobody here can see coming: a task ticked in
 * Gmail, pulled down by this app's Google Tasks sync in a worker. A tracker observer catches that
 * for the same reason it catches a tap on a screen — the table was written, and that is all it
 * needs to know.
 *
 * The last test is the other half: the provider's own writes announce themselves at once, without
 * waiting for a refresh tick, so a line Olda captures in Do-day is on its Inbox screen on the
 * next frame.
 */
@RunWith(AndroidJUnit4::class)
class InboxNotifierTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var tasks: TaskRepository
    private val observers = mutableListOf<ContentObserver>()

    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), zone)

    @Before fun open() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        tasks = TaskRepository(db.taskDao(), clock)
        InboxProvider.testParts = InboxProvider.Parts(db, tasks, clock)
    }

    @After fun close() {
        observers.forEach { context.contentResolver.unregisterContentObserver(it) }
        InboxProvider.testParts = null
        db.close()
    }

    @Test fun aTickedTaskTellsTheTasksAddress() {
        InboxNotifier(context, db).start()
        val id = dated("Zavolat Petrovi")
        val told = watch(InboxContract.PATH_TASKS)

        runBlocking { tasks.setDone(id, true) }

        assertTrue("nothing was told about a ticked task", told.await(2, TimeUnit.SECONDS))
    }

    /** A rename changes `list_name` and `list_color` on every task of that list. */
    @Test fun aRenamedListTellsTheTasksAddress() {
        InboxNotifier(context, db).start()
        val listId = runBlocking { db.listDao().inboxId() }
        val told = watch(InboxContract.PATH_TASKS)

        runBlocking { db.listDao().rename(listId, "Práce", clock.millis()) }

        assertTrue("nothing was told about a renamed list", told.await(2, TimeUnit.SECONDS))
    }

    @Test fun aNewGoalTellsTheGoalsAddress() {
        InboxNotifier(context, db).start()
        val told = watch(InboxContract.PATH_GOALS)

        runBlocking {
            db.goalDao().insert(
                GoalEntity(title = "Běh", lengthMinutes = 45, timesPerPeriod = 2, period = "WEEK"),
            )
        }

        assertTrue("nothing was told about a new goal", told.await(2, TimeUnit.SECONDS))
    }

    /**
     * No notifier at all here: this is the provider's own announcement, which is what makes a
     * captured line appear on the next frame rather than on the next refresh tick.
     */
    @Test fun anItemInsertedThroughTheProviderTellsTheItemsAddressWithoutWaitingForTheTracker() {
        val told = watch(InboxContract.PATH_ITEMS)

        context.contentResolver.insert(
            uri(InboxContract.PATH_ITEMS),
            ContentValues().apply { put(InboxContract.COL_TITLE, "Někdy koupit kolo") },
        )

        assertTrue("a write of its own told nobody", told.await(2, TimeUnit.SECONDS))
    }

    // --- the fixture ---------------------------------------------------------------------------

    private fun uri(path: String): Uri = InboxProvider.uriFor(context, path)

    /** Registers an observer on [path] and gives back the latch its first change counts down. */
    private fun watch(path: String): CountDownLatch {
        val latch = CountDownLatch(1)
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = latch.countDown()
        }
        observers += observer
        context.contentResolver.registerContentObserver(uri(path), true, observer)
        return latch
    }

    private fun dated(title: String): Long = runBlocking {
        db.taskDao().insert(
            TaskEntity(
                title = title,
                titleNormalised = title.lowercase(),
                notesNormalised = "",
                listId = db.listDao().inboxId(),
                dueDate = 20791,
                updatedAt = 7,
            ),
        )
    }
}
