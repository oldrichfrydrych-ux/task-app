package cz.olda.tasks.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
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

/**
 * Pushing local changes up, in an order that cannot orphan a subtask, and surviving a run that
 * dies partway — which the phone's network will arrange regularly.
 */
@RunWith(AndroidJUnit4::class)
class SyncEnginePushTest {
    private lateinit var db: AppDatabase
    private lateinit var lists: ListRepository
    private lateinit var repo: TaskRepository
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
        settings = SettingsRepository(db.settingDao())
        inbox = lists.inboxId()
        api = FakeGoogleTasksApi()
        engine = SyncEngine(api, db.taskDao(), db.listDao(), repo, settings, clock)
        engine.runOnce()
        inboxGoogleId = db.listDao().getList(inbox)!!.googleListId!!
    }

    @After
    fun close() = db.close()

    /**
     * A run that is expected to succeed. A silent failure inside the engine would otherwise show up
     * as a puzzling assertion three lines later, with the reason swallowed into the outcome.
     */
    private suspend fun sync(): SyncOutcome {
        val outcome = engine.runOnce()
        assertFalse("the run failed: ${outcome.error}; log=${api.log}", outcome.failed)
        return outcome
    }

    private suspend fun remote(googleId: String) = api.tasks.values.flatten().firstOrNull { it.id == googleId }

    private suspend fun googleIdOf(id: Long) = repo.getTask(id)?.googleId

    // --- inserting ---

    @Test
    fun aNewLocalTaskIsInsertedAndRemembersItsGoogleId() = runBlocking {
        val id = repo.add("Zavolat zubaři", inbox, mon, 930, 4)

        val outcome = engine.runOnce()

        val googleId = googleIdOf(id)
        assertNotNull("the row must remember which Google task it is", googleId)
        val sent = remote(googleId!!)!!
        assertEquals("Zavolat zubaři", sent.title)
        assertEquals("the time rides in the notes", "⏰ 15:30", sent.notes)
        assertEquals("2026-11-30T00:00:00.000Z", sent.due)
        assertEquals(1, outcome.pushed)
    }

    @Test
    fun aNewTaskRemembersWhatBothSidesNowHold() = runBlocking {
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)

        engine.runOnce()

        val task = repo.getTask(id)!!
        assertNotNull("so the next run does not push it again", task.syncShadow)
        assertEquals(syncedFieldsOf(task, null), decodeShadow(task.syncShadow))
    }

    @Test
    fun anEditedTaskIsPatchedAndNotReinserted() = runBlocking {
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        engine.runOnce()
        val googleId = googleIdOf(id)!!

        repo.update(repo.getTask(id)!!.copy(title = "Zavolat zubaři dnes"))
        api.log.clear()
        engine.runOnce()

        assertTrue("an edit is a patch", api.log.any { it.startsWith("patchTask(") })
        assertFalse("never a second insert", api.log.any { it.startsWith("insertTask") })
        assertEquals("Zavolat zubaři dnes", remote(googleId)!!.title)
        assertEquals("and the same Google task", googleId, googleIdOf(id))
    }

    @Test
    fun aRunWithNothingChangedPushesNothing() = runBlocking {
        repo.add("Zavolat zubaři", inbox, null, null, 4)
        engine.runOnce()

        api.log.clear()
        val outcome = engine.runOnce()

        assertEquals(emptyList<String>(), api.writes)
        assertEquals(0, outcome.pushed)
    }

    @Test
    fun theWholeOfHisDatabaseGoesUpOnTheFirstRun() = runBlocking {
        val work = lists.createList("Práce")
        repeat(12) { repo.add("Úkol $it", inbox, null, null, 4) }
        repeat(9) { repo.add("Práce $it", work, null, null, 4) }

        val outcome = engine.runOnce()

        assertEquals(21, outcome.pushed)
        assertEquals(21, api.log.count { it.startsWith("insertTask") })
        // "patchTask(" and not "patchTask": the latter also matches patchTaskList, which renaming
        // the Inbox to its own name legitimately does.
        assertEquals("nothing is patched on a first run", 0, api.log.count { it.startsWith("patchTask(") })
        assertEquals(12, api.tasksIn(inboxGoogleId).size)
    }

    // --- subtasks ---

    @Test
    fun aNewSubtaskIsInsertedThenMovedUnderItsParent() = runBlocking {
        val parent = repo.add("Koupit kolo", inbox, null, null, 4)
        val child = repo.add("Zjistit cenu", inbox, null, null, 4, parentTaskId = parent)

        engine.runOnce()

        val parentGoogleId = googleIdOf(parent)!!
        val childGoogleId = googleIdOf(child)!!
        assertEquals("a parent is output-only, so a move sets it", parentGoogleId, remote(childGoogleId)!!.parent)
        assertTrue(api.log.any { it.startsWith("moveTask") && it.contains("parent=$parentGoogleId") })
    }

    @Test
    fun aParentIsPushedBeforeItsChildren() = runBlocking {
        val parent = repo.add("Koupit kolo", inbox, null, null, 4)
        repo.add("Zjistit cenu", inbox, null, null, 4, parentTaskId = parent)

        engine.runOnce()

        val inserts = api.log.filter { it.startsWith("insertTask") }
        assertTrue(
            "the parent must exist before a child can be attached to it: $inserts",
            inserts.indexOfFirst { it.contains("Koupit kolo") } < inserts.indexOfFirst { it.contains("Zjistit cenu") },
        )
    }

    @Test
    fun aTopLevelTaskIsNeverMoved() = runBlocking {
        repo.add("Zavolat zubaři", inbox, null, null, 4)

        engine.runOnce()

        assertFalse("nothing to move", api.log.any { it.startsWith("moveTask") })
    }

    // --- moving between lists ---

    @Test
    fun aTaskMovedToAnotherListKeepsItsGoogleId() = runBlocking {
        val work = lists.createList("Práce")
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        engine.runOnce()
        val googleId = googleIdOf(id)!!
        val workGoogleId = db.listDao().getList(work)!!.googleListId!!

        db.taskDao().moveToList(id, work, clock.millis())
        api.log.clear()
        engine.runOnce()

        assertEquals("the same Google task, moved", googleId, googleIdOf(id))
        assertFalse("never a delete and reinsert; log=${api.log}", api.log.any { it.startsWith("deleteTask") })
        assertTrue(
            "a move to the new list; log=${api.log}",
            api.log.any { it.startsWith("moveTask") && it.contains("to=$workGoogleId") },
        )
        assertEquals(1, api.tasksIn(workGoogleId).size)
        assertEquals(0, api.tasksIn(inboxGoogleId).size)
    }

    /**
     * Deleting a list re-homes its tasks in the Inbox here, so Google has to be told about the
     * tasks **before** the list is deleted — deleting a Google task list takes its tasks with it.
     */
    @Test
    fun deletingAListMovesItsTasksToTheDefaultListFirst() = runBlocking {
        val work = lists.createList("Práce")
        val id = repo.add("Zavolat zubaři", work, null, null, 4)
        engine.runOnce()
        val workGoogleId = db.listDao().getList(work)!!.googleListId!!
        val googleId = googleIdOf(id)!!

        lists.deleteList(work)
        api.log.clear()
        sync()

        assertNotNull("the task must survive its list", remote(googleId))
        assertEquals("in the Inbox's Google list; log=${api.log}", 1, api.tasksIn(inboxGoogleId).size)
        assertNull("and the list itself is gone", api.taskLists[workGoogleId])
        val moveIndex = api.log.indexOfFirst { it.startsWith("moveTask") }
        val deleteIndex = api.log.indexOfFirst { it.startsWith("deleteTaskList") }
        assertTrue("the move must come first: ${api.log}", moveIndex in 0 until deleteIndex)
    }

    // --- deleting ---

    @Test
    fun aSoftDeletedTaskIsDeletedInGoogle() = runBlocking {
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        engine.runOnce()
        val googleId = googleIdOf(id)!!

        repo.softDelete(id)
        val outcome = engine.runOnce()

        assertNull("Google must not keep a task Olda deleted", remote(googleId))
        assertEquals(1, outcome.deletedThere)
        assertNull("and the row forgets it, so the delete is not retried", repo.getTask(id)?.googleId)
    }

    @Test
    fun aTaskWithNoGoogleIdAndADeletedAtIsNeverSentAtAll() = runBlocking {
        val id = repo.add("Nikdy", inbox, null, null, 4)
        repo.softDelete(id)

        api.log.clear()
        engine.runOnce()

        assertFalse("a task Google never saw needs no telling", api.log.any { it.startsWith("insertTask") })
        assertFalse(api.log.any { it.startsWith("deleteTask") })
    }

    @Test
    fun aDoneTaskIsPushedAsCompleted() = runBlocking {
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        engine.runOnce()
        val googleId = googleIdOf(id)!!

        repo.setDone(id, true)
        engine.runOnce()

        assertEquals(STATUS_DONE, remote(googleId)!!.status)
    }

    /** Deferred here from Task 10: a repeat ticked in Gmail rolls, and the successor goes up. */
    @Test
    fun theNewOccurrenceIsPushedUpInTheSameRun() = runBlocking {
        val id = repo.add("Běh", inbox, mon, null, 4, recurrence = "FREQ=DAILY")
        engine.runOnce()

        val created = repo.setDone(id, true)!!
        engine.runOnce()

        val googleId = googleIdOf(created)
        assertNotNull("the next occurrence must reach Google too", googleId)
        assertEquals("Běh", remote(googleId!!)!!.title)
    }

    // --- Review Focus 3: a run that dies partway ---

    @Test
    fun aRunThatDiesPartwayKeepsWhatItFinishedAndResumesNextTime() = runBlocking {
        repeat(4) { repo.add("Úkol $it", inbox, null, null, 4) }

        // Cleared first: the budget counts writes, and renaming the Inbox during setup was one.
        api.log.clear()
        api.failAfterWrites = 2
        val failed = engine.runOnce()
        assertTrue("the run must report its failure", failed.failed)

        val sentFirst = db.taskDao().liveIn(inbox).count { it.googleId != null }
        assertEquals("what it finished must be kept", 2, sentFirst)

        api.log.clear()
        val second = engine.runOnce()

        assertEquals("and the rest sent next time", 4, db.taskDao().liveIn(inbox).count { it.googleId != null })
        assertEquals("exactly the remainder, no re-sends", 2, api.log.count { it.startsWith("insertTask") })
        assertFalse(second.failed)
    }

    @Test
    fun aRunThatDiesLeavesNoShadowClaimingAnAgreementThatNeverHappened() = runBlocking {
        repeat(4) { repo.add("Úkol $it", inbox, null, null, 4) }

        api.log.clear()
        api.failAfterWrites = 2
        engine.runOnce()

        db.taskDao().liveIn(inbox).forEach { task ->
            if (task.googleId == null) {
                assertNull("a task that never reached Google must claim no agreement", task.syncShadow)
            } else {
                assertNotNull("and one that did must record it", task.syncShadow)
            }
        }
    }

    @Test
    fun aFailedRunReportsItsErrorInTheOutcome() = runBlocking {
        repo.add("Zavolat zubaři", inbox, null, null, 4)
        api.failNextWith = SyncHttpException(503, "Google is having a moment")

        val outcome = engine.runOnce()

        assertTrue(outcome.failed)
        assertTrue("the status belongs in the line Settings shows", outcome.error!!.contains("503"))
    }

    // --- findings from the whole-branch review ---

    /**
     * Critical. A PATCH body serialised with `explicitNulls = false` leaves a null `due` out
     * entirely, and Google's patch semantics then keep the old date. The shadow would record
     * "no date", the next pull would see Google's date as a remote change, and the date Olda
     * deleted would be back on Today with its reminder — every time, silently.
     */
    @Test
    fun clearingADueDateIsPushedAndDoesNotComeBack() = runBlocking {
        val id = repo.add("Zavolat zubaři", inbox, mon, null, 4)
        sync()
        val googleId = googleIdOf(id)!!
        assertNotNull("the date went up in the first place", remote(googleId)!!.due)

        repo.update(repo.getTask(id)!!.copy(dueDate = null))
        sync()
        assertNull("Google must be told the date is gone", remote(googleId)!!.due)

        sync()
        assertNull("and it must not come back on the next pull", repo.getTask(id)!!.dueDate)
    }

    /**
     * Critical. Google has the task the moment the insert returns, but the local row only learns
     * its id after the move. A failure in between left the row with no id at all: the next run
     * pulled the Google task down as a new local task *and* pushed the local row up as a new
     * Google task. Two copies on each side, both syncing forever.
     */
    @Test
    fun aFailureBetweenInsertingASubtaskAndMovingItDoesNotDuplicateIt() = runBlocking {
        val parent = repo.add("Koupit kolo", inbox, null, null, 4)
        val child = repo.add("Zjistit cenu", inbox, null, null, 4, parentTaskId = parent)

        api.failNextMoveWith = SyncHttpException(503, "the network went away")
        engine.runOnce()

        assertNotNull(
            "the row must remember the task Google already has",
            repo.getTask(child)!!.googleId,
        )

        api.log.clear()
        sync()

        assertEquals("one Zjistit cenu here", 1, db.taskDao().liveIn(inbox).count { it.title == "Zjistit cenu" })
        assertEquals(
            "and one in Google",
            1,
            api.tasksIn(inboxGoogleId).count { it.title == "Zjistit cenu" },
        )
        assertEquals("no second insert", 0, api.log.count { it.startsWith("insertTask") })
    }

    /**
     * Critical. After the pull follows a drag made in Gmail, the shadow still names the old list.
     * If the phone also won a field in that same run, the shadow was never repaired, so the push
     * then moved the task *from* a list Google no longer keeps it in — a 404 that aborts the whole
     * run, and repeats identically on every run afterwards. Sync would never progress again.
     */
    @Test
    fun aDragInGmailPlusALocalEditDoesNotBrickEveryLaterRun() = runBlocking {
        val work = lists.createList("Práce")
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        sync()
        val googleId = googleIdOf(id)!!
        val workGoogleId = db.listDao().getList(work)!!.googleListId!!

        // He drags it to Práce in Gmail and retitles it on the phone before the next sync.
        api.moveTask(inboxGoogleId, googleId, parent = null, destinationTaskListId = workGoogleId)
        repo.update(repo.getTask(id)!!.copy(title = "Zavolat zubaři dnes"))

        sync()
        sync()

        val task = repo.getTask(id)!!
        assertEquals("the drag must land", work, task.listId)
        assertEquals("and his retitle must survive", "Zavolat zubaři dnes", task.title)
        assertEquals("Zavolat zubaři dnes", remote(googleId)!!.title)
    }

    /**
     * Important. The move and the patch are two calls with one shadow write after both, so a patch
     * that failed left the shadow naming the old list and the next run 404'd on the move forever.
     */
    @Test
    fun aMoveThatLandsAndAPatchThatFailsDoesNotBrickEveryLaterRun() = runBlocking {
        val work = lists.createList("Práce")
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        sync()
        db.taskDao().moveToList(id, work, clock.millis())
        repo.update(repo.getTask(id)!!.copy(title = "Zavolat zubaři dnes"))

        api.failNextPatchWith = SyncHttpException(503, "the network went away")
        engine.runOnce()

        val second = engine.runOnce()
        assertFalse("the next run must not 404 on a move already made: ${second.error}", second.failed)
        assertEquals("Zavolat zubaři dnes", remote(googleIdOf(id)!!)!!.title)
    }

    /**
     * Important. One stale id stopped that list and every list after it, and the list deletions
     * never ran — so a single task Google no longer has could stop all syncing indefinitely.
     * Gone is gone: forget it and carry on.
     */
    @Test
    fun aTaskGoogleNoLongerHasDoesNotStopTheRestOfTheRun() = runBlocking {
        val gone = repo.add("Zmizelý", inbox, null, null, 4)
        sync()
        val goneGoogleId = googleIdOf(gone)!!

        // Removed behind the app's back, then edited here, so the push tries to patch it.
        api.tasks[inboxGoogleId]!!.removeAll { it.id == goneGoogleId }
        repo.update(repo.getTask(gone)!!.copy(title = "Zmizelý, upravený"))
        val fresh = repo.add("Nový", inbox, null, null, 4)

        val outcome = engine.runOnce()

        assertFalse("a task Google has lost must not stop the run: ${outcome.error}", outcome.failed)
        assertNotNull("the rest of the work must still happen", googleIdOf(fresh))
    }

    @Test
    fun beingSignedOutIsNotAnErrorAndWritesNothing() = runBlocking {
        repo.add("Zavolat zubaři", inbox, null, null, 4)
        api.failNextWith = NotSignedInException()

        val outcome = engine.runOnce()

        assertEquals(SyncOutcome.NOTHING, outcome)
        assertFalse(outcome.failed)
    }
}
