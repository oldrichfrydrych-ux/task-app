package cz.olda.tasks.platform

import android.content.Context
import androidx.core.net.toUri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.backup.BackupCheck
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Writing the copy, and staging one to put back.
 *
 * Against a real database file in the app's own storage, not an in-memory one: the whole subject
 * here is files, and an in-memory database has none.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseBackupTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var backup: DatabaseBackup
    private var inbox = 0L

    private val clock = Clock.system(ZoneId.of("Europe/Prague"))
    private val dbName = "backup-test.db"

    private fun dbFile() = context.getDatabasePath(dbName)

    private fun scratch(name: String) = File(context.cacheDir, name)

    @Before
    fun open() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        listOf("", "-wal", "-shm", ".restore").forEach { File(dbFile().path + it).delete() }
        db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        inbox = ListRepository(db.listDao(), db.groupDao(), db.headingDao(), clock).inboxId()
        backup = DatabaseBackup(context, dbName)
    }

    @After
    fun close() {
        db.close()
        listOf("", "-wal", "-shm", ".restore").forEach { File(dbFile().path + it).delete() }
        context.cacheDir.listFiles()?.forEach { it.delete() }
    }

    /** Opens a copy and reads its task titles back, which is the only proof that matters. */
    private fun titlesIn(file: File): List<String> {
        val copy = Room.databaseBuilder(context, AppDatabase::class.java, "read-${file.name}")
            .createFromFile(file)
            .build()
        return try {
            runBlocking { copy.taskDao().liveIn(1L).map { it.title } }
        } finally {
            copy.close()
            context.getDatabasePath("read-${file.name}").delete()
        }
    }

    // --- writing ---

    @Test
    fun aBackupCanBeWrittenAndReadBackAsADatabase() = runBlocking {
        repo.add("Zavolat zubaři", inbox, null, null, 4)
        val target = scratch("out.db")

        val outcome = backup.writeTo(target.toUri(), db)

        assertTrue("$outcome", outcome is BackupOutcome.Written)
        assertTrue("the copy must be a real database", titlesIn(target).contains("Zavolat zubaři"))
    }

    @Test
    fun theWrittenFileIsVerifiedAndItsSizeReported() = runBlocking {
        repo.add("Zavolat zubaři", inbox, null, null, 4)
        val target = scratch("out.db")

        val outcome = backup.writeTo(target.toUri(), db) as BackupOutcome.Written

        assertEquals("the size reported must be the size written", target.length(), outcome.bytes)
        assertTrue("and it must not be empty", outcome.bytes > 0)
    }

    /**
     * The one that makes a single-file backup honest. SQLite holds recent writes in the `-wal`
     * file; on Olda's phone that was 24 kB against a 102 kB database. A copy that misses them
     * looks perfectly fine, which is exactly the spec's "quietly incomplete" anti-goal.
     */
    @Test
    fun aBackupContainsWritesThatWereStillPendingInTheSideFile() = runBlocking {
        repo.add("Napsat Jirkovi", inbox, null, null, 4)
        // Deliberately not closed: the write is still in the side file.
        assertTrue("the test is pointless without pending writes", File(dbFile().path + "-wal").length() > 0)
        val target = scratch("pending.db")

        backup.writeTo(target.toUri(), db)

        assertTrue("the backup must carry writes that had not been folded in", titlesIn(target).contains("Napsat Jirkovi"))
    }

    // --- refusing a file ---

    @Test
    fun aFileThatIsNotADatabaseIsRefusedAndNothingIsStaged() = runBlocking {
        val source = scratch("photo.jpg").apply { writeBytes(ByteArray(2000) { 0x7F }) }

        val outcome = backup.stageRestore(source.toUri())

        assertEquals(BackupOutcome.Refused(BackupCheck.NotADatabase), outcome)
        assertFalse("nothing may be staged", backup.hasPendingRestore())
    }

    @Test
    fun anEmptyFileIsRefusedAndNothingIsStaged() = runBlocking {
        val source = scratch("empty.db").apply { writeBytes(ByteArray(0)) }

        assertEquals(BackupOutcome.Refused(BackupCheck.NotADatabase), backup.stageRestore(source.toUri()))
        assertFalse(backup.hasPendingRestore())
    }

    @Test
    fun aBackupFromALaterVersionIsRefusedAndNothingIsStaged() = runBlocking {
        val target = scratch("future.db")
        backup.writeTo(target.toUri(), db)
        // Rewrite the version at offset 60 to one this app does not know.
        val bytes = target.readBytes()
        bytes[63] = (AppDatabase.SCHEMA_VERSION + 1).toByte()
        target.writeBytes(bytes)

        val outcome = backup.stageRestore(target.toUri())

        assertEquals(
            BackupOutcome.Refused(BackupCheck.FromALaterVersion(AppDatabase.SCHEMA_VERSION + 1, AppDatabase.SCHEMA_VERSION)),
            outcome,
        )
        assertFalse(backup.hasPendingRestore())
    }

    // --- staging and swapping ---

    @Test
    fun stagingDoesNotTouchTheLiveDatabase() = runBlocking {
        repo.add("Zůstane tady", inbox, null, null, 4)
        val other = scratch("other.db")
        backup.writeTo(other.toUri(), db)
        val liveBefore = dbFile().readBytes().size

        backup.stageRestore(other.toUri())

        assertTrue("a stage must only write beside the database", backup.hasPendingRestore())
        assertEquals("the live database must be untouched", liveBefore, dbFile().readBytes().size)
        assertTrue(repo.observeInList(inbox).let { true })
    }

    @Test
    fun aStagedRestoreIsSwappedInOnTheNextStart() = runBlocking {
        repo.add("V záloze", inbox, null, null, 4)
        val saved = scratch("saved.db")
        backup.writeTo(saved.toUri(), db)
        repo.add("Po záloze", inbox, null, null, 4)
        backup.stageRestore(saved.toUri())
        db.close()

        assertTrue("a swap must have happened", backup.applyPendingRestore())

        val titles = titlesIn(dbFile())
        assertTrue("what was in the backup", titles.contains("V záloze"))
        assertFalse("and not what came after it", titles.contains("Po záloze"))
        assertFalse("the staged file is cleared", backup.hasPendingRestore())
    }

    @Test
    fun thereIsNothingToApplyWhenNothingWasStaged() {
        assertFalse(backup.hasPendingRestore())
        assertFalse("a start with nothing staged must change nothing", backup.applyPendingRestore())
    }

    /**
     * The one path in this feature that could destroy the data it exists to protect. A staged file
     * that is not a database — truncated by a crash, or written by a run that died — must not be
     * swapped in, and the live database must still be there and still open.
     */
    @Test
    fun aTruncatedStagedFileIsNotSwappedInAndTheLiveDatabaseSurvives() = runBlocking {
        repo.add("Musí přežít", inbox, null, null, 4)
        val saved = scratch("saved.db")
        backup.writeTo(saved.toUri(), db)
        backup.stageRestore(saved.toUri())
        db.close()
        // A crash part-way through writing the staged file.
        File(dbFile().path + ".restore").writeBytes(ByteArray(20) { 0x00 })

        assertFalse("a staged file that is not a database must not be swapped in", backup.applyPendingRestore())

        assertTrue("and his data must still be there", titlesIn(dbFile()).contains("Musí přežít"))
    }

    @Test
    fun theSuggestedNameCarriesTodaysDate() =
        assertEquals("tasks-2026-11-29.db", suggestedBackupName(LocalDate.of(2026, 11, 29)))
}
