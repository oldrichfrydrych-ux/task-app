package cz.olda.tasks.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Whether a file Olda picked is a backup this app can open — decided before anything of his is
 * touched, and decided here, where it costs milliseconds on the PC rather than a device run.
 */
class BackupFileTest {

    private val header = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)

    /** A plausible first 64 bytes: the magic header, then [version] big-endian at offset 60. */
    private fun head(version: Int, headerBytes: ByteArray = header): ByteArray =
        ByteArray(BACKUP_HEADER_BYTES).also { out ->
            headerBytes.copyInto(out, 0, 0, minOf(headerBytes.size, out.size))
            out[60] = (version ushr 24).toByte()
            out[61] = (version ushr 16).toByte()
            out[62] = (version ushr 8).toByte()
            out[63] = version.toByte()
        }

    @Test
    fun aBackupFromThisVersionIsUsable() =
        assertEquals(BackupCheck.Usable, checkBackup(head(4), supportedSchemaVersion = 4))

    /** Older is fine: Room's migrations run on open, and they are tested against his real data. */
    @Test
    fun aBackupFromAnOlderVersionIsUsable() =
        assertEquals(BackupCheck.Usable, checkBackup(head(1), supportedSchemaVersion = 4))

    /** Refused by name rather than left to fail at launch, where it would look like a crash. */
    @Test
    fun aBackupFromALaterVersionIsRefused() =
        assertEquals(BackupCheck.FromALaterVersion(5, 4), checkBackup(head(5), supportedSchemaVersion = 4))

    @Test
    fun aFileThatIsNotADatabaseIsRefused() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(ByteArray(BACKUP_HEADER_BYTES) { 0x7F }, 4))

    @Test
    fun aJpegIsRefused() =
        assertEquals(
            BackupCheck.NotADatabase,
            checkBackup(head(4, byteArrayOf(-1, -40, -1, -32)), supportedSchemaVersion = 4),
        )

    @Test
    fun anEmptyFileIsRefused() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(ByteArray(0), supportedSchemaVersion = 4))

    /** The header alone is not enough to read a version from, so it cannot be judged. */
    @Test
    fun aFileTooShortToJudgeIsRefused() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(header, supportedSchemaVersion = 4))

    @Test
    fun theSchemaVersionIsReadFromOffsetSixty() {
        assertEquals(4, schemaVersionOf(head(4)))
        assertEquals(258, schemaVersionOf(head(258)))
        assertNull(schemaVersionOf(ByteArray(10)))
    }

    /**
     * **Version 0 is not one of ours.** Room always stamps its schema version, so a SQLite file
     * reading 0 is some other app's — and accepting it was how any database on the phone could be
     * restored over his tasks. Room would then run `CREATE TABLE IF NOT EXISTS` over it and he
     * would be looking at what seems to be a fresh install, with no error anywhere.
     *
     * This test previously asserted the opposite, which is how the hole got in.
     */
    @Test
    fun aVersionOfZeroIsNotOneOfOurs() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(head(0), supportedSchemaVersion = 4))

    @Test
    fun theFirstRealVersionIsStillUsable() =
        assertEquals(BackupCheck.Usable, checkBackup(head(1), supportedSchemaVersion = 4))
}
