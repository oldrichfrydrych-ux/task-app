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
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Review Focus 5. The account picker is a row of similar-looking rows the first time through, and
 * one wrong tap would push Olda's 31 tasks into a stranger's account — then into his own as well,
 * once he noticed and signed in again. Both sides would end up with duplicates, quietly.
 */
@RunWith(AndroidJUnit4::class)
class SyncResetTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var settings: SettingsRepository
    private lateinit var reset: SyncReset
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
        settings = SettingsRepository(db.settingDao())
        reset = SyncReset(db.taskDao(), db.listDao(), settings)
        inbox = lists.inboxId()
    }

    @After
    fun close() = db.close()

    /** A database that has been syncing: ids and shadows on a task and a list, and a mark. */
    private suspend fun asIfSynced(): Long {
        val id = repo.add("Zavolat zubaři", inbox, null, null, 4)
        db.taskDao().setSyncState(id, "g1", "{}")
        db.listDao().setSyncState(inbox, "L1", "{}")
        settings.setString(SettingsRepository.syncMarkKey("L1"), "2026-11-29T08:00:00Z")
        return id
    }

    @Test
    fun signingInAsADifferentAccountForgetsEveryGoogleId() = runBlocking {
        val id = asIfSynced()
        settings.setString(SettingsRepository.SYNC_ACCOUNT, "olda@example.com")

        reset.forAccount("someone.else@example.com")

        assertNull("a stranger's account must not inherit his ids", repo.getTask(id)!!.googleId)
        assertNull(repo.getTask(id)!!.syncShadow)
        assertNull(db.listDao().getList(inbox)!!.googleListId)
        assertNull(db.listDao().getList(inbox)!!.syncShadow)
    }

    @Test
    fun aResetDropsTheHighWaterMarksToo() = runBlocking {
        asIfSynced()
        settings.setString(SettingsRepository.SYNC_ACCOUNT, "olda@example.com")

        reset.forAccount("someone.else@example.com")

        assertNull(
            "an absent mark is what makes the next run read the whole list",
            settings.getString(SettingsRepository.syncMarkKey("L1")),
        )
    }

    @Test
    fun aResetRemembersTheNewAccount() = runBlocking {
        settings.setString(SettingsRepository.SYNC_ACCOUNT, "olda@example.com")

        reset.forAccount("someone.else@example.com")

        assertEquals("someone.else@example.com", settings.getString(SettingsRepository.SYNC_ACCOUNT))
    }

    @Test
    fun signingInAsTheSameAccountKeepsEverything() = runBlocking {
        val id = asIfSynced()
        settings.setString(SettingsRepository.SYNC_ACCOUNT, "olda@example.com")

        reset.forAccount("olda@example.com")

        assertEquals("g1", repo.getTask(id)!!.googleId)
        assertEquals("L1", db.listDao().getList(inbox)!!.googleListId)
        assertNotNull(settings.getString(SettingsRepository.syncMarkKey("L1")))
    }

    @Test
    fun theFirstSignInAdoptsWhateverAccountHeChose() = runBlocking {
        val id = asIfSynced()

        reset.forAccount("olda@example.com")

        assertEquals("nothing to reset the first time", "g1", repo.getTask(id)!!.googleId)
        assertEquals("olda@example.com", settings.getString(SettingsRepository.SYNC_ACCOUNT))
    }

    /**
     * Play services does not always name the account — the accessor is deprecated. So the real
     * guard is Google's own default task list, whose id is stable per account: if it is not the one
     * the Inbox is pointing at, these are somebody else's tasks.
     */
    @Test
    fun aDifferentDefaultListMeansADifferentAccountEvenWithNoAddress() = runBlocking {
        val id = asIfSynced()
        settings.setString(SettingsRepository.SYNC_DEFAULT_LIST, "L1")

        reset.forDefaultList("L-someone-else")

        assertNull("the id is the account fingerprint when the address is missing", repo.getTask(id)!!.googleId)
        assertEquals("L-someone-else", settings.getString(SettingsRepository.SYNC_DEFAULT_LIST))
    }

    @Test
    fun theSameDefaultListChangesNothing() = runBlocking {
        val id = asIfSynced()
        settings.setString(SettingsRepository.SYNC_DEFAULT_LIST, "L1")

        reset.forDefaultList("L1")

        assertEquals("g1", repo.getTask(id)!!.googleId)
    }

    @Test
    fun theFirstRunAdoptsTheDefaultListWithoutResetting() = runBlocking {
        val id = asIfSynced()

        reset.forDefaultList("L1")

        assertEquals("g1", repo.getTask(id)!!.googleId)
        assertEquals("L1", settings.getString(SettingsRepository.SYNC_DEFAULT_LIST))
    }

    @Test
    fun anUnknownDefaultListChangesNothing() = runBlocking {
        val id = asIfSynced()
        settings.setString(SettingsRepository.SYNC_DEFAULT_LIST, "L1")

        reset.forDefaultList(null)

        assertEquals("no answer is not an answer", "g1", repo.getTask(id)!!.googleId)
        assertEquals("L1", settings.getString(SettingsRepository.SYNC_DEFAULT_LIST))
    }

    /** Signing out keeps everything, so signing back in does not re-upload 31 tasks. */
    @Test
    fun signingOutKeepsTheStateSoSigningBackInResumes() = runBlocking {
        val id = asIfSynced()
        settings.setString(SettingsRepository.SYNC_ACCOUNT, "olda@example.com")

        reset.forAccount("olda@example.com")

        assertEquals("g1", repo.getTask(id)!!.googleId)
        assertNotNull(settings.getString(SettingsRepository.syncMarkKey("L1")))
    }
}
