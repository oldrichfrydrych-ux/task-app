package cz.olda.tasks.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.TaskRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The pull cases that can duplicate a task, and the ones that can strip a local-only field.
 *
 * [aTickFromGmailArrivingTwiceStillCreatesOneOccurrence] is Review Focus 1: the one-minute overlap
 * replays a completion on the very next run, and `completeAndCreateNext` would once have inserted
 * a second occurrence for it.
 */
@RunWith(AndroidJUnit4::class)
class SyncEngineRepeatsTest {
    private lateinit var db: AppDatabase
    private lateinit var lists: ListRepository
    private lateinit var repo: TaskRepository
    private lateinit var tags: TagRepository
    private lateinit var settings: SettingsRepository
    private lateinit var api: FakeGoogleTasksApi
    private lateinit var engine: SyncEngine
    private var inbox = 0L
    private var inboxGoogleId = ""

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
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao(), clock)
        repo = TaskRepository(db.taskDao(), clock)
        tags = TagRepository(db.tagDao())
        settings = SettingsRepository(db.settingDao())
        inbox = lists.inboxId()
        api = FakeGoogleTasksApi()
        engine = SyncEngine(api, db.taskDao(), db.listDao(), repo, settings, clock)
        engine.runOnce()
        inboxGoogleId = db.listDao().getList(inbox)!!.googleListId!!
    }

    @After
    fun close() = db.close()

    private suspend fun seedSynced(
        title: String,
        due: LocalDate? = null,
        repeat: String? = null,
        listId: Long = inbox,
        googleListId: String = inboxGoogleId,
        priority: Int = 4,
        googleId: String = "g-$title",
    ): Long {
        val id = repo.add(title, listId, due, null, priority, recurrence = repeat)
        val fields = syncedFieldsOf(db.taskDao().getTask(id)!!, parentGoogleId = null)
        db.taskDao().setSyncState(id, googleId, encodeShadow(fields))
        api.seedTask(googleListId, toGoogleTask(fields).copy(id = googleId))
        return id
    }

    private fun replaceRemote(googleListId: String, googleId: String, change: (GoogleTask) -> GoogleTask) {
        val list = api.tasks[googleListId]!!
        val index = list.indexOfFirst { it.id == googleId }
        api.now += 10_000
        list[index] = change(list[index]).copy(updated = rfc3339Of(api.now))
    }

    private suspend fun openTitled(title: String) =
        db.taskDao().liveIn(inbox).filter { it.title == title && !it.done }

    // --- completions ---

    /**
     * A gesture slips one occurrence; an edit decides where the series is - and a date set in
     * Gmail is an edit. If the slip's anchor survived it, the next occurrence would be counted
     * from where the series used to be rather than from the day Google now says.
     */
    @Test
    fun aDateSetInGmailClearsASlippedRepeatsAnchor() = runBlocking {
        val id = seedSynced("Běh", due = mon, repeat = "FREQ=WEEKLY")
        repo.moveDay(id, wed)
        // The slip goes up first. The engine merges field by field, so a local day that has not
        // been pushed yet simply wins the field and no date ever comes down.
        engine.runOnce()
        assertNotNull("the gesture has to have left an anchor", db.taskDao().getTask(id)!!.seriesAnchor)

        replaceRemote(inboxGoogleId, "g-Běh") { it.copy(due = "2026-12-09T00:00:00.000Z") }
        engine.runOnce()

        assertEquals(LocalDate.of(2026, 12, 9).toEpochDay(), db.taskDao().getTask(id)!!.dueDate)
        assertNull(
            "a date set in Gmail is an edit, so the slip goes with it",
            db.taskDao().getTask(id)!!.seriesAnchor,
        )
    }

    /** A pull that does not touch the date leaves the slip exactly where the gesture put it. */
    @Test
    fun aTitleChangedInGmailLeavesASlippedRepeatsAnchorAlone() = runBlocking {
        val id = seedSynced("Běh", due = mon, repeat = "FREQ=WEEKLY")
        repo.moveDay(id, wed)
        engine.runOnce()
        val anchor = db.taskDao().getTask(id)!!.seriesAnchor

        replaceRemote(inboxGoogleId, "g-Běh") { it.copy(title = "Běh v parku") }
        engine.runOnce()

        assertEquals("Běh v parku", db.taskDao().getTask(id)!!.title)
        assertEquals("the date did not change, so neither does the slip", anchor, db.taskDao().getTask(id)!!.seriesAnchor)
    }

    @Test
    fun aTickInGmailMarksTheTaskDoneHere() = runBlocking {
        val id = seedSynced("Zavolat zubaři")

        replaceRemote(inboxGoogleId, "g-Zavolat zubaři") { it.copy(status = STATUS_DONE) }
        engine.runOnce()

        assertTrue(repo.getTask(id)!!.done)
    }

    @Test
    fun aTickInGmailOnARepeatCreatesItsNextOccurrence() = runBlocking {
        seedSynced("Běh", due = mon, repeat = "FREQ=DAILY")

        replaceRemote(inboxGoogleId, "g-Běh") { it.copy(status = STATUS_DONE) }
        engine.runOnce()

        val next = openTitled("Běh")
        assertEquals("a repeat ticked in Gmail must come back here", 1, next.size)
        assertEquals("keeping the schedule, skipping the misses", LocalDate.of(2026, 12, 3), LocalDate.ofEpochDay(next.single().dueDate!!))
        assertEquals("FREQ=DAILY", next.single().recurrence)
    }

    /** Review Focus 1. The overlap replays the completion on the very next run. */
    @Test
    fun aTickFromGmailArrivingTwiceStillCreatesOneOccurrence() = runBlocking {
        seedSynced("Běh", due = mon, repeat = "FREQ=DAILY")
        replaceRemote(inboxGoogleId, "g-Běh") { it.copy(status = STATUS_DONE) }

        engine.runOnce()
        engine.runOnce()

        assertEquals("the replay must create nothing", 1, openTitled("Běh").size)
    }

    /**
     * The repeating branch of the completion stamp, which nothing else covers. This is the one path
     * where the finished occurrence's stamp and a freshly inserted row meet: `completeAndCreateNext`
     * must give the occurrence Google's time, and the new one — which is open — must carry none.
     *
     * The two candidate values are far apart on purpose: Google says Monday evening, the clock here
     * says Wednesday morning, so a path that reached for `now` instead would read differently.
     */
    @Test
    fun aRepeatTickedInGmailStampsTheFinishedOccurrenceAndNotTheNewOne() = runBlocking {
        val id = seedSynced("Běh", due = mon, repeat = "FREQ=DAILY")
        val ticked = Instant.parse("2026-11-30T21:05:00Z").toEpochMilli()

        replaceRemote(inboxGoogleId, "g-Běh") {
            it.copy(status = STATUS_DONE, completed = "2026-11-30T21:05:00.000Z")
        }
        engine.runOnce()

        val finished = db.taskDao().getTask(id)!!
        assertTrue("the occurrence Gmail ticked is the done one", finished.done)
        assertEquals(
            "the evening it was ticked in Gmail, not the morning the phone found out",
            ticked,
            finished.completedAt,
        )
        val next = openTitled("Běh").single().id
        assertNull("the new occurrence is open, so it carries no stamp", db.taskDao().getTask(next)!!.completedAt)
    }

    @Test
    fun untickingInGmailTakesTheOccurrenceBackAgain() = runBlocking {
        val id = seedSynced("Běh", due = mon, repeat = "FREQ=DAILY")
        replaceRemote(inboxGoogleId, "g-Běh") { it.copy(status = STATUS_DONE) }
        engine.runOnce()

        replaceRemote(inboxGoogleId, "g-Běh") { it.copy(status = STATUS_OPEN) }
        engine.runOnce()

        assertEquals("one open Běh, not two", 1, openTitled("Běh").size)
        assertEquals("and it is the original", id, openTitled("Běh").single().id)
    }

    @Test
    fun aTickInGmailOnAPlainTaskCreatesNothing() = runBlocking {
        seedSynced("Zavolat zubaři")

        replaceRemote(inboxGoogleId, "g-Zavolat zubaři") { it.copy(status = STATUS_DONE) }
        engine.runOnce()

        assertEquals(0, openTitled("Zavolat zubaři").size)
        assertEquals("nothing invented", 1, db.taskDao().liveIn(inbox).size)
    }

    // --- subtasks ---

    @Test
    fun aSubtaskFindsItsParentEvenWhenItArrivesFirst() = runBlocking {
        // Seeded child first, so the remote list has it before its parent.
        api.seedTask(inboxGoogleId, GoogleTask(id = "g-child", title = "Zjistit cenu", parent = "g-parent"))
        api.seedTask(inboxGoogleId, GoogleTask(id = "g-parent", title = "Koupit kolo"))

        engine.runOnce()

        val child = db.taskDao().withGoogleId("g-child")!!
        val parent = db.taskDao().withGoogleId("g-parent")!!
        assertEquals("a subtask must find its parent whatever the order", parent.id, child.parentTaskId)
    }

    @Test
    fun aSubtaskWhoseParentIsNotInTheBatchStaysTopLevelRatherThanVanishing() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g-orphan", title = "Osiřelý", parent = "g-nowhere"))

        engine.runOnce()

        val orphan = db.taskDao().withGoogleId("g-orphan")
        assertNotNull("it must still arrive", orphan)
        assertNull("just not under a parent that is not here", orphan!!.parentTaskId)
    }

    // --- moving between lists ---

    /**
     * List membership is not one of the five synced fields, so a task dragged to another list in
     * Gmail looks identical to the merge. It still has to move here — and because the move keeps
     * the task's Google id, it must keep its tags and priority too.
     */
    @Test
    fun aTaskMovedToAnotherListInGmailKeepsItsTagsAndPriority() = runBlocking {
        val work = lists.createList("Práce")
        engine.runOnce()
        val workGoogleId = db.listDao().getList(work)!!.googleListId!!
        val id = seedSynced("Zavolat zubaři", priority = 1)
        tags.attach(id, listOf("telefon"))

        api.moveTask(inboxGoogleId, "g-Zavolat zubaři", parent = null, destinationTaskListId = workGoogleId)
        engine.runOnce()

        val moved = repo.getTask(id)!!
        assertEquals("the task must follow the list it was dragged to", work, moved.listId)
        assertEquals("and keep the priority Google never heard of", 1, moved.priority)
        assertEquals("and its tags", 1, tags.observeTagsOf(id).first().size)
    }

    @Test
    fun aTaskMovedInGmailIsNotDuplicatedIntoBothLists() = runBlocking {
        val work = lists.createList("Práce")
        engine.runOnce()
        val workGoogleId = db.listDao().getList(work)!!.googleListId!!
        seedSynced("Zavolat zubaři")

        api.moveTask(inboxGoogleId, "g-Zavolat zubaři", parent = null, destinationTaskListId = workGoogleId)
        engine.runOnce()
        engine.runOnce()

        assertEquals("one row, in one list", 1, db.taskDao().liveIn(work).size)
        assertEquals(0, db.taskDao().liveIn(inbox).size)
    }
}
