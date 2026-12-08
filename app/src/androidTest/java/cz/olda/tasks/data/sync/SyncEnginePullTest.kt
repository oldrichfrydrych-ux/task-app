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

/**
 * Pulling Google's changes down: new tasks arriving, and changed ones resolved field by field
 * against their shadow.
 */
@RunWith(AndroidJUnit4::class)
class SyncEnginePullTest {
    private lateinit var db: AppDatabase
    private lateinit var lists: ListRepository
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private lateinit var api: FakeGoogleTasksApi
    private lateinit var engine: SyncEngine
    private var inbox = 0L
    private var inboxGoogleId = ""

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 11, 29)
    private val clock = Clock.fixed(today.atTime(10, 0).atZone(zone).toInstant(), zone)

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
        // One run to line the Inbox up with Google's default list, which every pull needs.
        engine.runOnce()
        inboxGoogleId = db.listDao().getList(inbox)!!.googleListId!!
    }

    @After
    fun close() = db.close()

    /**
     * A task that already exists on both sides with a shadow — the state every run after the first
     * one starts from. Seeded directly rather than pushed, because pushing is Task 11.
     */
    private suspend fun seedSynced(
        title: String,
        due: LocalDate? = null,
        minute: Int? = null,
        priority: Int = 4,
        googleId: String = "g-$title",
    ): Long {
        val id = repo.add(title, inbox, due, minute, priority)
        val fields = syncedFieldsOf(db.taskDao().getTask(id)!!, parentGoogleId = null)
        db.taskDao().setSyncState(id, googleId, encodeShadow(fields))
        api.seedTask(inboxGoogleId, toGoogleTask(fields).copy(id = googleId))
        return id
    }

    private suspend fun remoteTask(googleId: String) = api.tasksIn(inboxGoogleId).first { it.id == googleId }

    private suspend fun replaceRemote(googleId: String, change: (GoogleTask) -> GoogleTask) {
        val list = api.tasks[inboxGoogleId]!!
        val index = list.indexOfFirst { it.id == googleId }
        api.now += 10_000
        list[index] = change(list[index]).copy(updated = rfc3339Of(api.now))
    }

    // --- new tasks arriving ---

    @Test
    fun anUnknownGoogleTaskArrivesAsANewLocalTask() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Koupit mléko", status = STATUS_OPEN))

        val outcome = engine.runOnce()

        val arrived = db.taskDao().withGoogleId("g1")
        assertNotNull("a task from Gmail must reach the phone", arrived)
        assertEquals("Koupit mléko", arrived!!.title)
        assertEquals(inbox, arrived.listId)
        assertEquals(1, outcome.pulled)
    }

    @Test
    fun aNewTaskGetsItsNormalisedColumnsSoSearchFindsIt() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Zavolat Zubaři", notes = "Příští týden"))

        engine.runOnce()

        assertEquals(1, repo.search("zubari").first().size)
        assertEquals(1, repo.search("pristi").first().size)
    }

    @Test
    fun aNewTaskArrivesWithTheShadowAlreadyAgreedSoItIsNotPushedBack() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Koupit mléko"))

        engine.runOnce()

        val arrived = db.taskDao().withGoogleId("g1")!!
        assertNotNull("an arriving task must record what both sides hold", arrived.syncShadow)
        assertEquals(syncedFieldsOf(arrived, null), decodeShadow(arrived.syncShadow))
    }

    @Test
    fun aDoneTaskArrivingFromGoogleArrivesDone() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Hotovo", status = STATUS_DONE))

        engine.runOnce()

        assertTrue(db.taskDao().withGoogleId("g1")!!.done)
    }

    // --- the date and the time ---

    @Test
    fun aDueDateFromGoogleLandsOnTheRightDayInPrague() = runBlocking {
        api.seedTask(
            inboxGoogleId,
            GoogleTask(id = "g1", title = "Štědrý den", due = "2026-12-24T00:00:00.000Z"),
        )

        engine.runOnce()

        assertEquals(
            "midnight UTC must not become the 23rd in Prague",
            LocalDate.of(2026, 12, 24),
            LocalDate.ofEpochDay(db.taskDao().withGoogleId("g1")!!.dueDate!!),
        )
    }

    @Test
    fun theTimeOfDayComesDownOutOfTheNotesLine() = runBlocking {
        api.seedTask(
            inboxGoogleId,
            GoogleTask(id = "g1", title = "Zavolat na úřad", notes = "⏰ 15:30\n\nOhledně té faktury"),
        )

        engine.runOnce()

        val arrived = db.taskDao().withGoogleId("g1")!!
        assertEquals(930, arrived.dueMinute)
        assertEquals("Ohledně té faktury", arrived.notes)
    }

    @Test
    fun editingTheTimeLineInGmailMovesTheTimeHere() = runBlocking {
        val id = seedSynced("Zavolat na úřad", due = today, minute = 930)

        replaceRemote("g-Zavolat na úřad") { it.copy(notes = "⏰ 09:00") }
        engine.runOnce()

        assertEquals("the only way to set a time from a desktop", 540, repo.getTask(id)!!.dueMinute)
    }

    // --- resolving a change ---

    @Test
    fun aTitleChangedOnlyInGoogleIsWrittenHere() = runBlocking {
        val id = seedSynced("Zavolat zubaři")

        replaceRemote("g-Zavolat zubaři") { it.copy(title = "Zavolat zubaři kvůli kontrole") }
        engine.runOnce()

        assertEquals("Zavolat zubaři kvůli kontrole", repo.getTask(id)!!.title)
    }

    @Test
    fun aTitleChangedOnlyHereIsNotOverwritten() = runBlocking {
        val id = seedSynced("Zavolat zubaři")
        val task = repo.getTask(id)!!

        repo.update(task.copy(title = "Zavolat zubaři dnes"))
        engine.runOnce()

        assertEquals("Zavolat zubaři dnes", repo.getTask(id)!!.title)
    }

    /**
     * Review Focus 2, end to end through the engine. Priority is not one of the five synced
     * fields, so changing it is not a change as far as sync is concerned — and the tick from Gmail
     * comes down even though the phone was written to more recently.
     */
    @Test
    fun raisingAPriorityHereDoesNotUndoATickMadeInGmail() = runBlocking {
        val id = seedSynced("Zavolat zubaři", priority = 4)

        replaceRemote("g-Zavolat zubaři") { it.copy(status = STATUS_DONE) }
        repo.update(repo.getTask(id)!!.copy(priority = 1))
        engine.runOnce()

        val task = repo.getTask(id)!!
        assertTrue("the tick from Gmail must survive a local priority change", task.done)
        assertEquals("and the priority must survive too", 1, task.priority)
    }

    @Test
    fun aLocalOnlyFieldChangingSendsNothingToGoogle() = runBlocking {
        val id = seedSynced("Zavolat zubaři")

        repo.update(repo.getTask(id)!!.copy(priority = 1, recurrence = "FREQ=DAILY"))
        api.log.clear()
        engine.runOnce()

        assertEquals("Google has never heard of priority or repeats", emptyList<String>(), api.writes)
    }

    @Test
    fun aRunWithNothingChangedAnywhereWritesNothing() = runBlocking {
        seedSynced("Zavolat zubaři", due = today, minute = 930)
        engine.runOnce()

        api.log.clear()
        engine.runOnce()

        assertEquals(emptyList<String>(), api.writes)
    }

    // --- deletions, and what is not one ---

    @Test
    fun aTaskGooglesDeletedIsSoftDeletedHereSoUndoStillWorks() = runBlocking {
        val id = seedSynced("Zavolat zubaři")

        replaceRemote("g-Zavolat zubaři") { it.copy(deleted = true) }
        val outcome = engine.runOnce()

        assertNull("the row must be gone from the screens", repo.getTask(id))
        assertEquals(1, outcome.deletedHere)
        repo.restore(id)
        assertNotNull("but his undo must still bring it back", repo.getTask(id))
    }

    /** `hidden` means completed and tidied away. Treating it as deleted would eat his history. */
    @Test
    fun aHiddenTaskIsNotTreatedAsDeleted() = runBlocking {
        val id = seedSynced("Zavolat zubaři")

        replaceRemote("g-Zavolat zubaři") { it.copy(hidden = true, status = STATUS_DONE) }
        engine.runOnce()

        val task = repo.getTask(id)
        assertNotNull("a tidied-away task is still a task", task)
        assertNull(task!!.deletedAt)
        assertTrue(task.done)
    }

    /**
     * The spec's case: he deletes a task, the run pushes that deletion, and **then** he changes his
     * mind. The deletion the app itself caused must not come back round and undo his restore.
     *
     * It cannot, because pushing a deletion clears the row's Google id, so there is nothing for the
     * pull to match it against — and the restored task is inserted afresh. Rewritten after the
     * whole-branch review: the old version simulated Google deleting a task that was live here,
     * which is a different thing entirely and *should* be obeyed, and it only passed because
     * `restore` used to throw the Google id away.
     */
    @Test
    fun aDeletionThisAppPushedDoesNotUndoHisRestore() = runBlocking {
        val id = seedSynced("Zavolat zubaři")
        repo.softDelete(id)
        engine.runOnce()

        assertNull("pushing the deletion forgets the Google task", db.taskDao().withGoogleId("g-Zavolat zubaři"))

        repo.restore(id)
        engine.runOnce()

        val task = repo.getTask(id)
        assertNotNull("his restore is the later word", task)
        assertNull(task!!.deletedAt)
        assertNotNull("and it goes back up as a new Google task", task.googleId)
    }

    /** The other direction is still obeyed: Google deleting a live task deletes it here. */
    @Test
    fun aDeleteFromGoogleForALiveTaskIsObeyed() = runBlocking {
        val id = seedSynced("Zavolat zubaři")

        replaceRemote("g-Zavolat zubaři") { it.copy(deleted = true) }
        engine.runOnce()

        assertNull(repo.getTask(id))
    }

    @Test
    fun aDeleteForATaskWeNeverHadCreatesNothing() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g9", title = "Nikdy", deleted = true))

        engine.runOnce()

        assertNull(db.taskDao().withGoogleId("g9"))
        assertEquals(0, repo.observeInList(inbox).first().size)
    }

    // --- the high-water mark ---

    @Test
    fun theHighWaterMarkMovesToTheLatestUpdatedSeen() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Jedna"))
        api.now += 60_000
        api.seedTask(inboxGoogleId, GoogleTask(id = "g2", title = "Dvě", updated = rfc3339Of(api.now)))

        engine.runOnce()

        val mark = settings.getString(SettingsRepository.syncMarkKey(inboxGoogleId))
        assertEquals(rfc3339Of(api.now), mark)
    }

    @Test
    fun theNextRunAsksOnlyForWhatChangedSinceTheMarkLessAMinute() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Jedna"))
        engine.runOnce()
        val mark = millisOf(settings.getString(SettingsRepository.syncMarkKey(inboxGoogleId)))!!

        api.log.clear()
        engine.runOnce()

        val asked = api.log.single { it.startsWith("listTasks") }
        assertTrue(
            "the mark must be used with a minute of overlap, not exactly: $asked",
            asked.contains(rfc3339Of(mark - SYNC_OVERLAP_MILLIS)),
        )
    }

    @Test
    fun theFirstRunAsksForEverything() = runBlocking {
        api.log.clear()
        engine.runOnce()

        val asked = api.log.single { it.startsWith("listTasks") }
        assertTrue("no mark yet means no updatedMin: $asked", asked.endsWith(",null)"))
    }

    // --- the completion time, which the statistics screen counts by ---

    /** 2026-11-23T09:14:23Z, six days before this test's fixed clock. */
    private val mondayMillis = 1795425263000L

    @Test
    fun aTaskArrivingDoneKeepsGooglesCompletionTime() = runBlocking {
        api.seedTask(
            inboxGoogleId,
            GoogleTask(
                id = "g1",
                title = "Hotovo v Gmailu",
                status = STATUS_DONE,
                completed = "2026-11-23T09:14:23.000Z",
            ),
        )

        engine.runOnce()

        assertEquals(
            "the day it was ticked, not the day the phone found out",
            mondayMillis,
            db.taskDao().withGoogleId("g1")!!.completedAt,
        )
    }

    @Test
    fun aTaskArrivingDoneWithNoCompletionTimeFallsBackToTheClock() = runBlocking {
        api.seedTask(inboxGoogleId, GoogleTask(id = "g1", title = "Hotovo", status = STATUS_DONE))

        engine.runOnce()

        assertEquals(clock.millis(), db.taskDao().withGoogleId("g1")!!.completedAt)
    }

    /**
     * The case that actually happens to Olda: the task is already on the phone, he ticks it in
     * Gmail, and the next run resolves it. This one goes through `taskRepository.setDone`, not
     * through the insert path, which is why both needed the fix.
     */
    @Test
    fun aTaskTickedInGmailKeepsGooglesCompletionTime() = runBlocking {
        val id = seedSynced("Zavolat na úřad", googleId = "g1")
        replaceRemote("g1") { it.copy(status = STATUS_DONE, completed = "2026-11-23T09:14:23.000Z") }

        engine.runOnce()

        val task = db.taskDao().getTask(id)!!
        assertTrue("Google said done", task.done)
        assertEquals(mondayMillis, task.completedAt)
    }

    /**
     * `undoCompletion` reopens a cascade by matching the subtasks' stamp to the parent's, so a
     * completion from Google must give both the same one — otherwise stamping the parent with
     * Google's time would quietly break undo for anything ticked in Gmail.
     */
    @Test
    fun aCascadeFromGmailGivesTheSubtaskTheSameStampAsItsParent() = runBlocking {
        val parent = seedSynced("Nákup", googleId = "g1")
        val subtask = repo.add("Mléko", inbox, null, null, 4, parentTaskId = parent)
        replaceRemote("g1") { it.copy(status = STATUS_DONE, completed = "2026-11-23T09:14:23.000Z") }

        engine.runOnce()

        assertEquals(mondayMillis, db.taskDao().getTask(parent)!!.completedAt)
        assertEquals(
            "a cascade must share the parent's stamp or undo cannot find it",
            mondayMillis,
            db.taskDao().getTask(subtask)!!.completedAt,
        )
    }

    @Test
    fun aTaskInAListWithNoGoogleIdIsNotPulledAtAll() = runBlocking {
        val other = lists.createList("Práce")
        api.log.clear()

        engine.runOnce()

        // The list is created in this very run, so its first pull happens next time. What must not
        // happen is a pull against a null id.
        assertFalse(api.log.any { it.contains("listTasks(null") })
        assertNotNull(db.listDao().getList(other)!!.googleListId)
    }
}
