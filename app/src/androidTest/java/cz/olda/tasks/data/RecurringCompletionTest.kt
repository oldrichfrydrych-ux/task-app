package cz.olda.tasks.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * Ticking a repeating task creates the next one. The clock is fixed to Wednesday 2 December 2026
 * at 10:00, so "due Monday, ticked today" is the late case from the design document's table.
 */
@RunWith(AndroidJUnit4::class)
class RecurringCompletionTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var tags: TagRepository
    private var inbox = 0L
    private var other = 0L

    private val zone = ZoneId.of("Europe/Prague")
    private val wed = LocalDate.of(2026, 12, 2)
    private val mon = LocalDate.of(2026, 11, 30)
    private val clock = Clock.fixed(wed.atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before
    fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        tags = TagRepository(db.tagDao())
        val lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        inbox = lists.inboxId()
        other = lists.createList("Práce")
    }

    @After
    fun close() {
        db.close()
    }

    private suspend fun add(
        title: String,
        due: LocalDate? = null,
        minute: Int? = null,
        repeat: String? = null,
        listId: Long = inbox,
        parent: Long? = null,
    ) = repo.add(title, listId, due, minute, 4, parentTaskId = parent, recurrence = repeat)

    /**
     * How many live tasks the database holds, done ones included. Read with raw SQL rather than
     * through a DAO method, so the production DAO gains nothing that only a test wants.
     */
    private fun liveTasks(): Int =
        db.query("SELECT COUNT(*) FROM tasks WHERE deletedAt IS NULL", null).use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** Rows with this id, soft-deleted ones included: what tells a hard delete from a soft one. */
    private fun rowsWithId(id: Long): Int =
        db.query("SELECT COUNT(*) FROM tasks WHERE id = ?", arrayOf<Any>(id)).use {
            it.moveToFirst()
            it.getInt(0)
        }

    @Test
    fun tickingADailyTaskCreatesTomorrow() = runBlocking {
        val id = add("vynest kose", due = wed, repeat = "FREQ=DAILY")
        val created = repo.setDone(id, true)

        assertNotNull("a repeat must create its next occurrence", created)
        val next = repo.getTask(created!!)!!
        assertEquals(LocalDate.of(2026, 12, 3).toEpochDay(), next.dueDate)
        assertFalse(next.done)
    }

    @Test
    fun tickingALateDailyTaskSkipsTheMissedDays() = runBlocking {
        val id = add("vynest kose", due = mon, repeat = "FREQ=DAILY")
        val created = repo.setDone(id, true)!!

        assertEquals(LocalDate.of(2026, 12, 3).toEpochDay(), repo.getTask(created)!!.dueDate)
    }

    @Test
    fun aWeeklyMondayRuleStaysOnMonday() = runBlocking {
        val id = add("tydenni reset", due = mon, repeat = "FREQ=WEEKLY;BYDAY=MO")
        val created = repo.setDone(id, true)!!

        assertEquals(LocalDate.of(2026, 12, 7).toEpochDay(), repo.getTask(created)!!.dueDate)
    }

    @Test
    fun theNextOccurrenceKeepsEverythingAboutTheTask() = runBlocking {
        val id = repo.add("zavolat na urad", other, wed, 15 * 60, 2, recurrence = "FREQ=DAILY")
        val before = repo.getTask(id)!!
        val next = repo.getTask(repo.setDone(id, true)!!)!!

        assertEquals(before.title, next.title)
        assertEquals(before.titleNormalised, next.titleNormalised)
        assertEquals(before.notes, next.notes)
        assertEquals(other, next.listId)
        assertEquals(15 * 60, next.dueMinute)
        assertEquals(2, next.priority)
        assertEquals("FREQ=DAILY", next.recurrence)
        assertFalse(next.done)
        assertNull(next.completedAt)
        assertNull(next.snoozedUntil)
        assertNull(next.googleId)
        assertNull(next.parentTaskId)
        assertTrue("the new task is a new row", next.id != before.id)
    }

    @Test
    fun theNextOccurrenceCarriesTheTags() = runBlocking {
        val id = add("zavolat", due = wed, repeat = "FREQ=DAILY")
        tags.attach(id, listOf("telefon", "urad"))

        val created = repo.setDone(id, true)!!

        assertEquals(
            listOf("telefon", "urad"),
            tags.observeTagsOf(created).first().map { it.name }.sorted(),
        )
    }

    @Test
    fun theCompletedTaskKeepsItsRuleAndIsDone() = runBlocking {
        val id = add("vynest kose", due = wed, repeat = "FREQ=DAILY")
        repo.setDone(id, true)

        val old = repo.getTask(id)!!
        assertTrue(old.done)
        assertNotNull(old.completedAt)
        assertEquals("FREQ=DAILY", old.recurrence)
    }

    @Test
    fun theNextOccurrenceHasNoSubtasks() = runBlocking {
        val parent = add("velky nakup", due = wed, repeat = "FREQ=WEEKLY")
        add("mleko", parent = parent)
        add("chleba", parent = parent)

        val created = repo.setDone(parent, true)!!

        assertEquals(emptyList<String>(), repo.observeSubtasks(created).first().map { it.title })
        assertTrue(
            "the old subtasks are completed with their parent, as before",
            repo.observeSubtasks(parent).first().all { it.done },
        )
    }

    /**
     * A repeat can be set on a subtask — task detail draws the Repeat row there too — and ticking
     * one must leave the next occurrence where the last one was. It used to become a task of its
     * own at the top of the list, which is a task Olda never created appearing out of nowhere.
     */
    @Test
    fun theNextOccurrenceOfASubtaskStaysUnderItsParent() = runBlocking {
        val parent = add("velky nakup", due = wed)
        val sub = add("mleko", due = wed, repeat = "FREQ=DAILY", parent = parent)

        val created = repo.setDone(sub, true)!!

        val next = repo.getTask(created)!!
        assertEquals("the next one belongs to the same parent", parent, next.parentTaskId)
        assertEquals(LocalDate.of(2026, 12, 3).toEpochDay(), next.dueDate)
        assertEquals(
            listOf("mleko", "mleko"),
            repo.observeSubtasks(parent).first().map { it.title },
        )
    }

    @Test
    fun tickingASubtaskDoesNotTouchItsParent() = runBlocking {
        val parent = add("velky nakup", due = wed)
        val sub = add("mleko", due = wed, repeat = "FREQ=DAILY", parent = parent)

        repo.setDone(sub, true)

        assertFalse("the parent is not done", repo.getTask(parent)!!.done)
    }

    /** A top-level task's successor is still top-level: it inherits what the task had. */
    @Test
    fun theNextOccurrenceOfATopLevelTaskHasNoParent() = runBlocking {
        val id = add("vynest kose", due = wed, repeat = "FREQ=DAILY")

        val created = repo.setDone(id, true)!!

        assertNull(repo.getTask(created)!!.parentTaskId)
    }

    @Test
    fun aRepeatWithNoDateStartsFromToday() = runBlocking {
        val id = add("protahnout se", repeat = "FREQ=DAILY")
        val created = repo.setDone(id, true)!!

        assertEquals(LocalDate.of(2026, 12, 3).toEpochDay(), repo.getTask(created)!!.dueDate)
    }

    @Test
    fun anUnreadableRuleJustCompletesTheTask() = runBlocking {
        val id = add("neco", due = wed, repeat = "FREQ=HOURLY")

        assertNull("nothing may be created on a guessed day", repo.setDone(id, true))
        assertTrue(repo.getTask(id)!!.done)
        assertEquals(1, liveTasks())
    }

    @Test
    fun aTaskWithNoRuleJustCompletes() = runBlocking {
        val id = add("koupit kabat", due = wed)

        assertNull(repo.setDone(id, true))
        assertTrue(repo.getTask(id)!!.done)
        assertEquals(1, liveTasks())
    }

    @Test
    fun reopeningATaskCreatesNothing() = runBlocking {
        val id = add("vynest kose", due = wed, repeat = "FREQ=DAILY")
        repo.setDone(id, true)

        assertNull(repo.setDone(id, false))

        // Nothing new appears, and what the tick created goes back with it — the other half is
        // untickingARecurringTaskRemovesTheOccurrenceItCreated. This test used to assert the count
        // was unchanged, which is how it managed to encode the duplicate rather than catch it.
        assertEquals(1, liveTasks())
    }

    @Test
    fun undoRemovesTheOccurrenceItCreated() = runBlocking {
        val id = add("vynest kose", due = wed, repeat = "FREQ=DAILY")
        val created = repo.setDone(id, true)!!

        repo.undoCompletion(id)

        assertEquals("the occurrence must be gone for good, not soft-deleted", 0, rowsWithId(created))
        assertFalse("the original is open again", repo.getTask(id)!!.done)
        assertEquals(1, liveTasks())
    }

    /**
     * Ticking a repeat on task detail creates tomorrow's copy, and there is no undo snackbar
     * there — so unticking has to take the copy back with it. Without this, one tap and one
     * change of mind leave two open copies of the same task, both still repeating.
     */
    @Test
    fun untickingARecurringTaskRemovesTheOccurrenceItCreated() = runBlocking {
        val id = add("vynest kose", due = wed, repeat = "FREQ=DAILY")
        val created = repo.setDone(id, true)!!

        repo.setDone(id, false)

        assertEquals("the occurrence must go back with the tick", 0, rowsWithId(created))
        assertFalse(repo.getTask(id)!!.done)
        assertEquals(1, liveTasks())
    }

    @Test
    fun untickingAnOrdinaryTaskStillJustReopensIt() = runBlocking {
        val id = add("koupit kabat", due = wed)
        repo.setDone(id, true)

        repo.setDone(id, false)

        assertFalse(repo.getTask(id)!!.done)
        assertEquals(1, liveTasks())
    }

    @Test
    fun undoOfADifferentTaskLeavesTheOccurrenceAlone() = runBlocking {
        val repeating = add("vynest kose", due = wed, repeat = "FREQ=DAILY")
        val plain = add("koupit kabat", due = wed)
        val created = repo.setDone(repeating, true)!!
        repo.setDone(plain, true)

        repo.undoCompletion(plain)

        assertNotNull("another task's undo must not delete it", repo.getTask(created))
    }

    // Phase 4. Sync replays a completion and runs in another process, and both of those break
    // Phase 3's in-memory link between a completion and the occurrence it created.

    /**
     * Review Focus 1. Every sync re-reads the last minute on purpose, so a completion made in
     * Gmail arrives again on the very next run. `markDone` is a no-op once the task is done, but
     * `completeAndCreateNext` used to insert the successor unconditionally.
     */
    @Test
    fun tickingARepeatTwiceCreatesOneOccurrence() = runBlocking {
        val id = add("Běh", due = mon, repeat = "FREQ=DAILY")

        val first = repo.setDone(id, true)
        val second = repo.setDone(id, true)

        assertNotNull("the first tick must create the next occurrence", first)
        assertNull("a replayed completion must create nothing", second)
        assertEquals(
            "exactly one open Běh",
            1,
            repo.observeInList(inbox).first().count { it.task.title == "Běh" },
        )
    }

    /**
     * Phase 3 found the occurrence to take back through a field held in memory on
     * `TaskRepository`, because only the on-screen undo needed it. `SyncWorker` is another process
     * and has no such field, so un-ticking in Gmail would have left two open copies of the same
     * repeating task. A fresh repository here stands in for that other process — and this also
     * covers a tick, the app being killed, and an untick on screen, which is broken today.
     */
    @Test
    fun untickingARepeatTakesBackItsOccurrenceWithoutTheInMemoryLink() = runBlocking {
        val id = add("Běh", due = mon, repeat = "FREQ=DAILY")
        repo.setDone(id, true)

        val anotherProcess = TaskRepository(db.taskDao(), clock)
        anotherProcess.setDone(id, false)

        assertEquals(
            "the occurrence must be taken back whatever process unticks it",
            1,
            anotherProcess.observeInList(inbox).first().count { it.task.title == "Běh" },
        )
    }

    /** The link is a column now, so it says which completion the occurrence came from. */
    @Test
    fun theOccurrenceRecordsTheCompletionThatCreatedIt() = runBlocking {
        val id = add("Běh", due = mon, repeat = "FREQ=DAILY")
        val created = repo.setDone(id, true)!!

        assertEquals(id, repo.getTask(created)!!.rolledFromTaskId)
        assertEquals(created, db.taskDao().occurrenceRolledFrom(id))
    }

    /** A task Olda made himself was rolled from nothing, so an untick must not hunt for one. */
    @Test
    fun anOrdinaryTaskWasRolledFromNothing() = runBlocking {
        val id = add("Zavolat zubaři")
        assertNull(repo.getTask(id)!!.rolledFromTaskId)
        assertNull(db.taskDao().occurrenceRolledFrom(id))
    }

    // ---- Phase 6: a gesture slips one occurrence ----

    /**
     * The whole point of the anchor, in one test. Monday's chore is pushed to Tuesday and ticked
     * there; next week it is a Monday chore again, because the series never moved — only this
     * occurrence of it did. Without the anchor the rhythm would be read off Tuesday and the chore
     * would be a Tuesday chore for good.
     */
    @Test
    fun aWeeklyMondayTaskSlippedToTuesdayComesBackOnMonday() = runBlocking {
        val id = add("Vynést koše", due = mon, repeat = "FREQ=WEEKLY;BYDAY=MO")

        repo.moveDay(id, wed.plusDays(1))
        val created = repo.setDone(id, true)!!

        assertEquals(
            "the series kept its Monday",
            mon.plusWeeks(1).toEpochDay(),
            repo.getTask(created)!!.dueDate,
        )
    }

    /** The occurrence lands on a true series day, so it is its own anchor and carries none. */
    @Test
    fun theOccurrenceACompletionCreatesCarriesNoAnchor() = runBlocking {
        val id = add("Vynést koše", due = mon, repeat = "FREQ=WEEKLY;BYDAY=MO")
        repo.moveDay(id, wed.plusDays(1))

        val created = repo.setDone(id, true)!!

        assertNull(repo.getTask(created)!!.seriesAnchor)
    }

    /**
     * A rule the app cannot read completes the task and creates nothing rather than landing one
     * on a guessed day — and slipping such a task first must not change that.
     */
    @Test
    fun slippingATaskWhoseRuleCannotBeReadStillCompletesAndCreatesNothing() = runBlocking {
        val id = add("Vynést koše", due = mon, repeat = "FREQ=DAILY;FREQ=WEEKLY")
        val before = liveTasks()

        repo.moveDay(id, wed.plusDays(1))

        assertNull("nothing was created", repo.setDone(id, true))
        assertTrue("and the task is done", repo.getTask(id)!!.done)
        assertEquals(before, liveTasks())
    }

    /**
     * The other half of Olda's rule: an edit decides. Setting a date on task detail means "this
     * task is on Tuesdays now", so whatever a gesture remembered about the old series goes.
     */
    @Test
    fun changingTheDateOnTaskDetailClearsTheAnchor() = runBlocking {
        val id = add("Vynést koše", due = mon, repeat = "FREQ=WEEKLY")
        repo.moveDay(id, wed.plusDays(1))
        val fri = wed.plusDays(2)

        repo.update(repo.getTask(id)!!.copy(dueDate = fri.toEpochDay()))

        assertNull(repo.getTask(id)!!.seriesAnchor)
        val created = repo.setDone(id, true)!!
        assertEquals(
            "the series moved with the edit",
            fri.plusWeeks(1).toEpochDay(),
            repo.getTask(created)!!.dueDate,
        )
    }

    /** An edit that is not about the date leaves a slip alone: renaming decides nothing. */
    @Test
    fun renamingASlippedTaskKeepsItsAnchor() = runBlocking {
        val id = add("Vynést koše", due = mon, repeat = "FREQ=WEEKLY;BYDAY=MO")
        repo.moveDay(id, wed.plusDays(1))

        repo.update(repo.getTask(id)!!.copy(title = "Vynést koše a sklo"))

        assertEquals(mon.toEpochDay(), repo.getTask(id)!!.seriesAnchor)
    }
}
