package cz.olda.tasks.platform

import android.content.Context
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
    suspend fun writeTo(target: Uri, database: AppDatabase): BackupOutcome = withContext(Dispatchers.IO) {
        runCatching {
            // Read, not merely executed: the pragma reports what it did in the row it returns, and
            // a query that is never read is not guaranteed to have run.
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }

            val written = appContext.contentResolver.openOutputStream(target, "wt")?.use { out ->
                databaseFile.inputStream().use { it.copyTo(out) }
            } ?: return@runCatching BackupOutcome.Failed("could not open the file for writing")

            // Verified, not assumed - this session has already watched a backup turn into 46 bytes
            // of error text that nobody looked at.
            val head = readHead(target) ?: return@runCatching BackupOutcome.Failed("could not read the file back")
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
        val head = runCatching { stagedFile.readBytes().take(BACKUP_HEADER_BYTES).toByteArray() }.getOrNull()
        if (head == null || checkBackup(head, AppDatabase.SCHEMA_VERSION) != BackupCheck.Usable) {
            // Left where it is on purpose: it is evidence, and deleting it would hide why the
            // restore did nothing.
            return false
        }
        return runCatching {
            stagedFile.copyTo(databaseFile, overwrite = true)
            File(databaseFile.path + "-wal").delete()
            File(databaseFile.path + "-shm").delete()
            stagedFile.delete()
            true
        }.getOrDefault(false)
    }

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
