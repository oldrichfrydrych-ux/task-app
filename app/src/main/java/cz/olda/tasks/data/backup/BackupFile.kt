package cz.olda.tasks.data.backup

/** Every SQLite database begins with these sixteen bytes. */
private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)

/** How much of a file has to be read before it can be judged: enough to reach the version. */
const val BACKUP_HEADER_BYTES = 64

/** Where SQLite keeps `user_version`, which is where Room writes its schema version. */
private const val VERSION_OFFSET = 60

/** What a file Olda picked turned out to be. */
sealed interface BackupCheck {
    /** A database this app can open — this version's, or an older one Room will migrate. */
    data object Usable : BackupCheck

    /** Not a SQLite database at all: a photo, a text file, an empty file. */
    data object NotADatabase : BackupCheck

    /** A database from a later version of this app, which Room cannot open. */
    data class FromALaterVersion(val found: Int, val supported: Int) : BackupCheck
}

/**
 * Whether [head] — a file's first [BACKUP_HEADER_BYTES] bytes, or fewer if it is shorter — is a
 * backup this app can restore.
 *
 * Pure, and **the cheap first gate, not the whole judgement**. Sixty-four bytes can say "this is
 * not a database at all"; they cannot say "this is a database that can actually be opened and is
 * one of ours". A file truncated by a crash carries a verbatim header and a valid version, so
 * anything about to replace his tasks must also open the file — see
 * `cz.olda.tasks.platform.DatabaseBackup.looksRestorable`.
 *
 * An **older** version is usable because Room runs its migrations when it opens the database, and
 * those migrations are tested against his real data. A **later** one is refused by name rather
 * than attempted, because Room would refuse it at launch and that would look like a crash.
 */
fun checkBackup(head: ByteArray, supportedSchemaVersion: Int): BackupCheck {
    if (head.size < BACKUP_HEADER_BYTES) return BackupCheck.NotADatabase
    if (!head.startsWith(SQLITE_MAGIC)) return BackupCheck.NotADatabase
    val found = schemaVersionOf(head) ?: return BackupCheck.NotADatabase
    // Zero is not one of ours. Room always stamps its schema version, so a SQLite file reading 0
    // belongs to some other app — and accepting one meant any database on the phone could be
    // restored over his tasks, after which Room's `CREATE TABLE IF NOT EXISTS` would leave him
    // looking at what seems to be a fresh install, with no error anywhere.
    if (found == 0) return BackupCheck.NotADatabase
    if (found > supportedSchemaVersion) return BackupCheck.FromALaterVersion(found, supportedSchemaVersion)
    return BackupCheck.Usable
}

/** The schema version [head] carries, or null when there is not enough of it to say. */
fun schemaVersionOf(head: ByteArray): Int? {
    if (head.size < VERSION_OFFSET + 4) return null
    // Big-endian, as everything in a SQLite header is.
    return (head[VERSION_OFFSET].toInt() and 0xFF shl 24) or
        (head[VERSION_OFFSET + 1].toInt() and 0xFF shl 16) or
        (head[VERSION_OFFSET + 2].toInt() and 0xFF shl 8) or
        (head[VERSION_OFFSET + 3].toInt() and 0xFF)
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
