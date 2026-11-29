package cz.olda.tasks.platform

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.backup.BACKUP_HEADER_BYTES
import cz.olda.tasks.data.backup.BackupCheck
import cz.olda.tasks.data.backup.checkBackup
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a backup or a restore did. */
sealed interface BackupOutcome {
    /** A copy was written, and re-read to confirm it is a database. */
    data class Written(val bytes: Long) : BackupOutcome

    /** A file was staged; the swap happens on the next start. */
    data class Staged(val bytes: Long) : BackupOutcome

    /** The file was not one this app can open. Nothing was touched. */
    data class Refused(val reason: BackupCheck) : BackupOutcome

    data class Failed(val message: String) : BackupOutcome
}

/** `tasks-2026-11-29.db` — the name the file picker suggests. */
fun suggestedBackupName(today: LocalDate): String = "tasks-$today.db"

/** What `PRAGMA wal_checkpoint` reported. */
sealed interface CheckpointResult

/** It folded the side file into the database, which is what makes a one-file copy complete. */
data object CheckpointDone : CheckpointResult

/** It could not take the lock, so the side file is still holding writes. */
data object BusyCheckpoint : CheckpointResult

/**
 * Runs the checkpoint and reads what it says.
 *
 * `PRAGMA wal_checkpoint(TRUNCATE)` answers with three columns, and the first is `busy`: 1 means
 * it gave up. A copy taken after a busy checkpoint is missing whatever is still in the side file.
 */
fun checkpointOf(database: AppDatabase): CheckpointResult =
    database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { row ->
        if (row.moveToFirst() && row.getInt(0) == 0) CheckpointDone else BusyCheckpoint
    }

/**
 * Copying the database out to a file Olda chose, and putting one back.
 *
 * The one genuinely dangerous thing in this app is replacing a live database, so **it never
 * does that**. A restore copies the file beside the database as `tasks.db.restore` and stops;
 * [applyPendingRestore] does the swap on the next start, from `AppContainer`, before Room has
 * opened anything. The dangerous moment therefore happens when nothing holds the file.
 */
class DatabaseBackup(context: Context, private val dbName: String = "tasks.db") {
    private val appContext = context.applicationContext

    private val databaseFile: File get() = appContext.getDatabasePath(dbName)

    private val stagedFile: File get() = File(databaseFile.path + ".restore")

    /**
     * Copies the database to [target], and confirms what landed there is a database.
     *
     * **The checkpoint is the whole point.** SQLite holds recent writes in a `-wal` file beside
     * the database; on Olda's phone that was 24 kB against 102 kB. `TRUNCATE` folds every pending
     * write into the main file and empties the side one, which is what makes a one-file copy
     * complete. Without it the copy would look perfectly fine and quietly lack his recent work.
     */
    suspend fun writeTo(
        target: Uri,
        database: AppDatabase,
        checkpoint: (AppDatabase) -> CheckpointResult = ::checkpointOf,
        afterWrite: () -> Unit = {},
    ): BackupOutcome = withContext(Dispatchers.IO) {
        runCatching {
            // The pragma's **answer** is acted on, not merely the pragma run. `busy = 1` means
            // SQLite could not take the lock and the side file was not folded in — so a copy taken
            // anyway would be the "quietly incomplete" backup the spec names as an anti-goal, and
            // it would be reported to him as a success. Phase 4's sync runs in this same process
            // and reads the database, so busy is an ordinary Tuesday, not a freak event.
            if (checkpoint(database) == BusyCheckpoint) {
                return@runCatching BackupOutcome.Failed("the database was busy; try again in a moment")
            }

            val sizeBefore = databaseFile.length()
            val stampBefore = databaseFile.lastModified()

            // Mode "w", not "wt": every provider supports it, Drive has historically not supported
            // truncation, and CreateDocument always hands back a new empty file so there is
            // nothing to truncate.
            val written = appContext.contentResolver.openOutputStream(target, "w")?.use { out ->
                databaseFile.inputStream().use { it.copyTo(out) }
            } ?: return@runCatching BackupOutcome.Failed("could not open the file for writing")
            afterWrite()

            // Something wrote to the database while it was being copied, so the copy may be torn:
            // SQLite rewrites pages in the main file when it auto-checkpoints.
            if (databaseFile.length() != sizeBefore || databaseFile.lastModified() != stampBefore) {
                return@runCatching BackupOutcome.Failed("the database changed while it was being copied")
            }

            // Verified, not assumed — this session has already watched a backup turn into 46 bytes
            // of error text that nobody looked at. The size matters as much as the header: a cloud
            // provider can take the bytes and store fewer.
            val head = readHead(target) ?: return@runCatching BackupOutcome.Failed("could not read the file back")
            val landed = sizeOf(target)
            if (landed != null && landed != written) {
                return@runCatching BackupOutcome.Failed("only $landed of $written bytes arrived")
            }
            when (val check = checkBackup(head, AppDatabase.SCHEMA_VERSION)) {
                BackupCheck.Usable -> BackupOutcome.Written(written)
                else -> BackupOutcome.Refused(check)
            }
        }.getOrElse { BackupOutcome.Failed(it.message ?: it.javaClass.simpleName) }
    }

    /**
     * Judges [source] and, if it is usable, copies it beside the database to wait for the next
     * start. **The live database is not touched**, whatever the answer.
     */
    suspend fun stageRestore(source: Uri): BackupOutcome = withContext(Dispatchers.IO) {
        // Whatever happens next, anything staged earlier is disarmed first. Without this, picking
        // a photo by mistake would be refused on screen while a backup staged a minute ago sat
        // there waiting to be applied at the next start, unmentioned and unconfirmed.
        stagedFile.delete()
        runCatching {
            val head = readHead(source) ?: return@runCatching BackupOutcome.Failed("could not read the file")
            when (val check = checkBackup(head, AppDatabase.SCHEMA_VERSION)) {
                BackupCheck.Usable -> Unit
                else -> return@runCatching BackupOutcome.Refused(check)
            }
            stagedFile.parentFile?.mkdirs()
            val bytes = appContext.contentResolver.openInputStream(source)?.use { input ->
                stagedFile.outputStream().use { input.copyTo(it) }
            } ?: return@runCatching BackupOutcome.Failed("could not read the file")
            // Sixty-four bytes said it looked like a database; this opens it and makes sure it is
            // one of ours and not half of one.
            if (!looksRestorable(stagedFile)) {
                stagedFile.delete()
                return@runCatching BackupOutcome.Refused(BackupCheck.NotADatabase)
            }
            BackupOutcome.Staged(bytes)
        }.getOrElse {
            stagedFile.delete()
            BackupOutcome.Failed(it.message ?: it.javaClass.simpleName)
        }
    }

    fun hasPendingRestore(): Boolean = stagedFile.exists()

    /**
     * Swaps a staged file into place, and says whether it did.
     *
     * Called from `AppContainer` **before Room opens anything**. The staged file is judged again
     * here rather than trusted: it may have been written by a run that died part-way, and a
     * truncated file swapped in would destroy the data this feature exists to protect. The side
     * files go with it, because a `-wal` belonging to the old database would be read against the
     * new one. The staged file is deleted last, so a crash in the middle leaves something to
     * retry rather than no database at all.
     */
    fun applyPendingRestore(): Boolean {
        if (!stagedFile.exists()) return false
        // Judged again, and this time by opening it. A file truncated by a crash is a multiple of
        // the 8 kB copy buffer, so it always carries a verbatim header and a valid version and
        // sails through a check that only reads 64 bytes — and what replaces his tasks would be
        // rubble that SQLite calls malformed and Room cannot open at all.
        if (!looksRestorable(stagedFile)) return false
        return runCatching {
            // The old database is moved aside rather than deleted, and the staged file is
            // **renamed** into place rather than copied. A rename on one filesystem is atomic, so
            // there is no moment with no database on the phone — File.copyTo deletes the target
            // first and then streams, and a failure in that window left him with nothing.
            val previous = File(databaseFile.path + ".previous")
            previous.delete()
            if (databaseFile.exists() && !databaseFile.renameTo(previous)) return@runCatching false
            if (!stagedFile.renameTo(databaseFile)) {
                previous.renameTo(databaseFile)
                return@runCatching false
            }
            // A side file belonging to the database that has just been replaced would be read
            // against the new one.
            File(databaseFile.path + "-wal").delete()
            File(databaseFile.path + "-shm").delete()
            previous.delete()
            true
        }.getOrDefault(false)
    }

    /**
     * Whether [file] is a database this app could actually open: not merely SQLite-shaped, but
     * readable, internally consistent, and carrying Room's own table.
     *
     * The cheap 64-byte check cannot answer any of that, and the two inputs that matter both pass
     * it — a stage truncated by a crash, and a SQLite file belonging to some other app entirely.
     */
    private fun looksRestorable(file: File): Boolean = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { candidate ->
            val intact = candidate.rawQuery("PRAGMA quick_check(1)", null).use { row ->
                row.moveToFirst() && row.getString(0).equals("ok", ignoreCase = true)
            }
            if (!intact) return@runCatching false
            // Room writes this table into every database it creates; nothing else does.
            candidate.rawQuery(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN " +
                    "('room_master_table', 'tasks', 'lists')",
                null,
            ).use { row -> row.moveToFirst() && row.getInt(0) == 3 }
        }
    }.getOrDefault(false)

    /** The size of [uri] as the provider reports it, or null when it will not say. */
    private fun sizeOf(uri: Uri): Long? = runCatching {
        appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it >= 0 }
    }.getOrNull()

    /** The first [BACKUP_HEADER_BYTES] of [uri], or fewer if it is shorter; null if unreadable. */
    private fun readHead(uri: Uri): ByteArray? =
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(BACKUP_HEADER_BYTES)
            var filled = 0
            while (filled < buffer.size) {
                val read = input.read(buffer, filled, buffer.size - filled)
                if (read <= 0) break
                filled += read
            }
            buffer.copyOf(filled)
        }
}
