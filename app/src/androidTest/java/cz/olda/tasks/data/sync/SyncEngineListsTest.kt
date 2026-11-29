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
 * Lining the lists up, which runs first in every sync because a task cannot be pushed until its
 * list has an id.
 *
 * Against a real in-memory database rather than faked DAOs: the engine's job is largely to get the
 * queries right, and a hand-written fake of them would be the thing under test.
 */
@RunWith(AndroidJUnit4::class)
class SyncEngineListsTest {
    private lateinit var db: AppDatabase
    private lateinit var lists: ListRepository
    private lateinit var api: FakeGoogleTasksApi
    private lateinit var engine: SyncEngine
    private var inbox = 0L

    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(LocalDate.of(2026, 11, 29).atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before
    fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao(), clock)
        inbox = lists.inboxId()
        api = FakeGoogleTasksApi()
        engine = SyncEngine(
            api = api,
            taskDao = db.taskDao(),
            listDao = db.listDao(),
            taskRepository = TaskRepository(db.taskDao(), clock),
            settings = SettingsRepository(db.settingDao()),
            clock = clock,
        )
    }

    @After
    fun close() = db.close()

    private suspend fun listNamed(name: String) = db.listDao().allLive().firstOrNull { it.name == name }

    private suspend fun listById(id: Long) = db.listDao().getList(id)

    @Test
    fun aLocalListWithNoGoogleIdIsCreatedInGoogle() = runBlocking {
        val id = lists.createList("Práce")

        engine.runOnce()

        val stored = listById(id)!!
        assertNotNull("the list must remember which Google list it is", stored.googleListId)
        assertEquals("Práce", api.taskLists[stored.googleListId]!!.title)
    }

    /**
     * The Inbox takes Google's own default list, so Olda's undated tasks land where Gmail's panel
     * opens — and it stores the **real id**, not the `@default` alias, or the next run would see
     * that id as an unknown list and make a duplicate.
     */
    @Test
    fun theInboxAdoptsGooglesDefaultListAndStoresItsRealIdNotTheAlias() = runBlocking {
        api.seedTaskList("L-default", "My Tasks")

        engine.runOnce()

        val stored = listById(inbox)!!
        assertEquals("L-default", stored.googleListId)
        assertEquals("the alias must never be stored", true, stored.googleListId != "@default")
    }

    /** And the phone's name for it wins, so Gmail shows "Inbox" rather than "My Tasks". */
    @Test
    fun theInboxKeepsItsOwnNameInGoogle() = runBlocking {
        api.seedTaskList("L-default", "My Tasks")

        engine.runOnce()

        val inboxName = listById(inbox)!!.name
        assertEquals(inboxName, api.taskLists["L-default"]!!.title)
    }

    @Test
    fun aGoogleListWeHaveNeverSeenBecomesALocalList() = runBlocking {
        api.seedTaskList("L-default", "My Tasks")
        api.seedTaskList("L9", "Nákupy")

        val outcome = engine.runOnce()

        val created = listNamed("Nákupy")
        assertNotNull("a list from Google must arrive here", created)
        assertEquals("L9", created!!.googleListId)
        assertNull("and joins no group", created.groupId)
        assertEquals(1, outcome.listsCreated)
    }

    @Test
    fun aListRenamedHereIsRenamedInGoogle() = runBlocking {
        val id = lists.createList("Práce")
        engine.runOnce()
        val googleId = listById(id)!!.googleListId!!

        lists.renameList(id, "Práce a projekty")
        engine.runOnce()

        assertEquals("Práce a projekty", api.taskLists[googleId]!!.title)
    }

    @Test
    fun aListRenamedInGoogleIsRenamedHere() = runBlocking {
        val id = lists.createList("Práce")
        engine.runOnce()
        val googleId = listById(id)!!.googleListId!!

        api.patchTaskList(googleId, "Work")
        engine.runOnce()

        assertEquals("Work", listById(id)!!.name)
    }

    @Test
    fun aListDeletedHereIsDeletedInGoogle() = runBlocking {
        val id = lists.createList("Práce")
        engine.runOnce()
        val googleId = listById(id)!!.googleListId!!

        lists.deleteList(id)
        engine.runOnce()

        assertNull("Google must not keep a list Olda deleted", api.taskLists[googleId])
        assertNull("and the row must forget it, so the delete is not retried", listById(id)!!.googleListId)
    }

    /**
     * The one deliberate asymmetry in the phase. A list vanishing on Google's side must not be able
     * to delete a group of Olda's tasks.
     */
    @Test
    fun aGoogleListThatVanishesLeavesTheLocalListAndItsTasksAlone() = runBlocking {
        val id = lists.createList("Práce")
        val repo = TaskRepository(db.taskDao(), clock)
        repo.add("Zavolat zubaři", id, null, null, 4)
        engine.runOnce()
        val googleId = listById(id)!!.googleListId!!

        api.taskLists.remove(googleId)
        engine.runOnce()

        val stillHere = listById(id)
        assertNotNull("the local list must survive", stillHere)
        assertEquals("Práce", stillHere!!.name)
        assertNull(stillHere.deletedAt)
        assertEquals("and keep its tasks", 1, repo.observeInList(id).first().size)
    }

    @Test
    fun theVanishedListIsCreatedAgainOnTheNextRun() = runBlocking {
        val id = lists.createList("Práce")
        engine.runOnce()
        api.taskLists.remove(listById(id)!!.googleListId!!)
        engine.runOnce()

        engine.runOnce()

        val recreated = listById(id)!!.googleListId
        assertNotNull("the next run must put it back", recreated)
        assertEquals("Práce", api.taskLists[recreated]!!.title)
    }

    /**
     * Critical. A vanished Google list takes its tasks with it, so the tasks' stored ids and the
     * list named in their shadows are both dead. Left in place, the next run recreates the list and
     * then tries to move each task **out of the list that no longer exists** — a 404 that aborts
     * every run from then on. Their tasks must come back with the recreated list instead.
     */
    @Test
    fun theTasksOfAVanishedListAreSentUpAgainWithIt() = runBlocking {
        val id = lists.createList("Práce")
        val repo = TaskRepository(db.taskDao(), clock)
        repo.add("Zavolat zubaři", id, null, null, 4)
        engine.runOnce()
        val oldGoogleId = listById(id)!!.googleListId!!

        // A deleted Google list takes its tasks with it, which is what deleteTaskList does.
        api.taskLists.remove(oldGoogleId)
        api.tasks.remove(oldGoogleId)
        engine.runOnce()

        val second = engine.runOnce()

        assertFalse("a vanished list must not brick sync: ${second.error}", second.failed)
        val newGoogleId = listById(id)!!.googleListId!!
        assertEquals("the task must come back with its list", 1, api.tasksIn(newGoogleId).size)
        assertEquals("Zavolat zubaři", api.tasksIn(newGoogleId).single().title)
        assertEquals("and still be one task here", 1, repo.observeInList(id).first().size)
    }

    @Test
    fun theInboxIsNeverDeletedOnEitherSide() = runBlocking {
        engine.runOnce()
        val googleId = listById(inbox)!!.googleListId!!

        lists.deleteList(inbox)
        engine.runOnce()

        assertNull("Phase 1 forbids deleting the Inbox", listById(inbox)!!.deletedAt)
        assertNotNull("so Google keeps its default list too", api.taskLists[googleId])
    }

    /**
     * The quiet guard that the shadow is right: if a run with nothing changed writes anything, some
     * value does not round-trip, and the real sync would rewrite every list on every run.
     */
    @Test
    fun aSecondRunWithNothingChangedSendsNoWrites() = runBlocking {
        lists.createList("Práce")
        lists.createList("Nákupy")
        engine.runOnce()

        api.log.clear()
        engine.runOnce()

        assertEquals("a no-op run must send no writes", emptyList<String>(), api.writes)
    }

    @Test
    fun aRunWithNobodySignedInDoesNothingAndIsNotAFailure() = runBlocking {
        lists.createList("Práce")
        api.failNextWith = NotSignedInException()

        val outcome = engine.runOnce()

        assertEquals(SyncOutcome.NOTHING, outcome)
        assertTrue("being signed out is not an error", !outcome.failed)
    }

    @Test
    fun aRunThatFailsReportsItsError() = runBlocking {
        api.failNextWith = SyncHttpException(503, "Google is having a moment")

        val outcome = engine.runOnce()

        assertTrue(outcome.failed)
        assertTrue(outcome.error!!.contains("503"))
    }
}
