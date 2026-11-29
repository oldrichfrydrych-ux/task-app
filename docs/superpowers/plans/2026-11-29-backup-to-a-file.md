# Backup to a file — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Olda can write a copy of his whole database to a file he chooses, and put it back.

**Architecture:** Three layers, smallest first. Whether a file is acceptable is a pure function over its first 64 bytes, tested on the PC. The copying, staging and swapping is one Android-only class. The two Settings rows drive it. A restore never touches the live database: it stages the file and the swap happens on the next start, before Room opens anything.

**Tech Stack:** Kotlin, Room, Android's Storage Access Framework (`ActivityResultContracts.CreateDocument` / `OpenDocument`), Jetpack Compose, JUnit 4, Compose UI tests. **No new libraries, no new permissions.**

**Spec:** `docs/superpowers/specs/2026-11-29-backup-to-a-file-design.md`

## Global Constraints

- Package `cz.olda.tasks`, minimum SDK 29, one `app` module. **No new libraries and no new permissions** — the Storage Access Framework needs none.
- **`data/` stays free of `android.*` imports and of the word `Context`.** `DataLayerIsPlatformFreeTest` enforces it. `data/backup/` is pure Kotlin over `ByteArray`; everything that knows what a `Uri` is lives in `cz.olda.tasks.platform`.
- Code identifiers in English. Every user-facing string in `res/values/strings.xml`. There is no `values-cs`.
- **Minimum SDK 29 means no `VACUUM INTO`** (SQLite 3.27+; API 29 ships 3.22). The copy is a file copy, which is why the checkpoint in Task 2 matters.
- **The database holds Olda's 31 real tasks and there is no destructive-migration fallback.** Back up with `adb exec-out` before every device-test run, restore afterwards, and check the sizes — see `CLAUDE.md` and the Phase 4 plan's Global Constraints, which apply here unchanged.
- **The phone must be awake and not in his hands**, or every Compose test fails at once with "No compose hierarchies found in the app". It is not charging, so `svc power stayon true` does nothing: raise `screen_off_timeout` for a long run and **put his 600000 back afterwards**.
- Commands (Windows: `gradlew.bat`): `testDebugUnitTest`; `connectedDebugAndroidTest`, one class with `-Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.X`; `installDebug`.
- Commit at the end of every task with a clear message, then push.

## Review Focus

Five things the spec implies that no task's own tests would otherwise reach.

1. **A backup taken with writes still pending.** SQLite holds recent writes in the `-wal` file — 24 kB against a 102 kB database on his phone. A copy that misses them looks perfectly fine, which is the spec's "quietly incomplete" anti-goal. → Task 2.
2. **He picks a file that is not a database.** A photo, a text file, an empty file. It must be refused before anything is touched. → Tasks 1 and 2.
3. **A backup from a later version of the app.** Room cannot open it, so it is refused by name rather than attempted and left to fail at launch. → Task 1.
4. **A restore that does not complete.** A staged file that is truncated, or a swap that fails: the live database must still be there, unharmed, and the app must still start. → Task 2.
5. **He cancels the file picker.** Both pickers hand back a null result, and neither may be treated as a file. → Task 3.

---

### Task 1: Is this file one we can open?

The whole decision, as a pure function over the first 64 bytes of a file. No Android, no Room, no file system — so it runs on the PC in milliseconds and the dangerous code in Task 2 has nothing left to decide.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/backup/BackupFile.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/backup/BackupFileTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `const val SQLITE_HEADER_LENGTH = 16` and `const val BACKUP_HEADER_BYTES = 64` — how much of a file has to be read before it can be judged.
  - `sealed interface BackupCheck` with `data object Usable : BackupCheck`, `data object NotADatabase : BackupCheck`, and `data class FromALaterVersion(val found: Int, val supported: Int) : BackupCheck`.
  - `fun checkBackup(head: ByteArray, supportedSchemaVersion: Int): BackupCheck` — [head] is the file's first [BACKUP_HEADER_BYTES] bytes, or fewer if the file is shorter.
  - `fun schemaVersionOf(head: ByteArray): Int?` — SQLite keeps `user_version` as four big-endian bytes at offset 60, which is where Room writes its schema version. Null when [head] is too short.

- [ ] **Step 1: Write the failing tests.**

```kotlin
class BackupFileTest {
    private val header = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)

    /** A plausible first 64 bytes: the magic header, then [version] at offset 60. */
    private fun head(version: Int, headerBytes: ByteArray = header): ByteArray =
        ByteArray(BACKUP_HEADER_BYTES).also { out ->
            headerBytes.copyInto(out, 0, 0, minOf(headerBytes.size, out.size))
            out[60] = (version ushr 24).toByte()
            out[61] = (version ushr 16).toByte()
            out[62] = (version ushr 8).toByte()
            out[63] = version.toByte()
        }

    @Test fun aBackupFromThisVersionIsUsable() =
        assertEquals(BackupCheck.Usable, checkBackup(head(4), supportedSchemaVersion = 4))

    /** Older is fine: Room's migrations run on open, and they are tested. */
    @Test fun aBackupFromAnOlderVersionIsUsable() =
        assertEquals(BackupCheck.Usable, checkBackup(head(1), supportedSchemaVersion = 4))

    /** Review Focus 3. Refused by name rather than left to fail at launch. */
    @Test fun aBackupFromALaterVersionIsRefused() =
        assertEquals(BackupCheck.FromALaterVersion(5, 4), checkBackup(head(5), supportedSchemaVersion = 4))

    // Review Focus 2.
    @Test fun aFileThatIsNotADatabaseIsRefused() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(ByteArray(BACKUP_HEADER_BYTES) { 0x7F }, 4))

    @Test fun aJpegIsRefused() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(head(4, byteArrayOf(-1, -40, -1, -32)), 4))

    @Test fun anEmptyFileIsRefused() = assertEquals(BackupCheck.NotADatabase, checkBackup(ByteArray(0), 4))

    @Test fun aFileTooShortToJudgeIsRefused() =
        assertEquals(BackupCheck.NotADatabase, checkBackup(header, supportedSchemaVersion = 4))

    @Test fun theSchemaVersionIsReadFromOffsetSixty() {
        assertEquals(4, schemaVersionOf(head(4)))
        assertEquals(258, schemaVersionOf(head(258)))
        assertNull(schemaVersionOf(ByteArray(10)))
    }
}
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.backup.BackupFileTest"`
Expected: FAIL — `BackupFile.kt` does not exist.

- [ ] **Step 3: Implement it.**

The header is the ASCII bytes of `SQLite format 3` followed by a zero byte. `checkBackup` returns `NotADatabase` when [head] is shorter than `BACKUP_HEADER_BYTES` or does not start with it, then compares the version.

- [ ] **Step 4: Run them and watch them pass, then the whole unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS, `DataLayerIsPlatformFreeTest` included — `data/backup/` must contain no `android.*` import and no `Context`.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data/backup app/src/test/java/cz/olda/tasks/data/backup
git commit -m "feat: decide whether a file is a backup this app can open"
```

---

### Task 2: Writing the copy, and staging one to put back

The part that touches files. It is deliberately dull: every judgement was made in Task 1.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/platform/DatabaseBackup.kt`
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/platform/DatabaseBackupTest.kt`

**Interfaces:**
- Consumes: `checkBackup`, `BackupCheck`, `BACKUP_HEADER_BYTES` (Task 1).
- Produces:
  - `sealed interface BackupOutcome` with `data class Written(val bytes: Long)`, `data class Staged(val bytes: Long)`, `data class Refused(val reason: BackupCheck)`, and `data class Failed(val message: String)`.
  - `class DatabaseBackup(context: Context, private val dbName: String = "tasks.db")` with:
    - `suspend fun writeTo(target: Uri, database: AppDatabase): BackupOutcome` — checkpoints, copies, verifies.
    - `suspend fun stageRestore(source: Uri): BackupOutcome` — judges the file, then copies it beside the database as `tasks.db.restore`. **Never touches the live database.**
    - `fun hasPendingRestore(): Boolean`
    - `fun applyPendingRestore(): Boolean` — called **before Room opens anything**; returns whether a swap happened.
  - `fun suggestedBackupName(today: LocalDate): String` — `tasks-2026-11-29.db`.

- [ ] **Step 1: Write the failing tests.**

In `DatabaseBackupTest.kt`, against a real database in the app's own files directory (not in-memory: this is about files).

```kotlin
@Test fun aBackupCanBeWrittenAndReadBackAsADatabase()
@Test fun theWrittenFileIsVerifiedAndItsSizeReported()

/** Review Focus 1. The one that makes a single-file backup honest. */
@Test fun aBackupContainsWritesThatWereStillPendingInTheSideFile() {
    // add a task, do NOT close the database, write the backup, open the copy:
    // the task must be in it.
}

// Review Focus 2.
@Test fun aFileThatIsNotADatabaseIsRefusedAndNothingIsStaged()
@Test fun anEmptyFileIsRefusedAndNothingIsStaged()
// Review Focus 3.
@Test fun aBackupFromALaterVersionIsRefusedAndNothingIsStaged()

@Test fun stagingDoesNotTouchTheLiveDatabase()
@Test fun aStagedRestoreIsSwappedInOnTheNextStart()
@Test fun thereIsNothingToApplyWhenNothingWasStaged()

/** Review Focus 4. The live database must survive a restore that does not complete. */
@Test fun aTruncatedStagedFileIsNotSwappedInAndTheLiveDatabaseSurvives()

@Test fun theSuggestedNameCarriesTodaysDate() =
    assertEquals("tasks-2026-11-29.db", suggestedBackupName(LocalDate.of(2026, 11, 29)))
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.DatabaseBackupTest`
Expected: FAIL — `DatabaseBackup` does not exist.
**Back up his database before this run and restore it afterwards** (Global Constraints).

- [ ] **Step 3: Implement `writeTo`.**

`database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)")` first — **this is the step the whole design rests on**, and it must be read, not merely executed, because the pragma reports its result in the row it returns. Then copy the database file to the stream from `contentResolver.openOutputStream(target)`, flush, and re-read the first `BACKUP_HEADER_BYTES` of what was written to confirm it is a database.

- [ ] **Step 4: Implement `stageRestore`, `hasPendingRestore` and `applyPendingRestore`.**

`stageRestore` reads the first `BACKUP_HEADER_BYTES` from the source, calls `checkBackup(head, supportedSchemaVersion = AppDatabase.SCHEMA_VERSION)`, and on `Usable` copies the whole file to `<databases>/tasks.db.restore`. Anything else returns `Refused` and writes nothing.

`applyPendingRestore` re-judges the staged file before trusting it — it may have been written by an earlier run that died — and only then replaces `tasks.db`, deleting `tasks.db-wal` and `tasks.db-shm` so no stale side file is read against the new database. The staged file is removed last, so a crash part-way leaves it to be retried rather than leaving no database at all.

Add `const val SCHEMA_VERSION = 4` to `AppDatabase`'s companion object, so the number lives once beside the `@Database` annotation.

- [ ] **Step 5: Apply a pending restore before Room opens anything.**

In `AppContainer`, inside the `database` lazy, call `DatabaseBackup(appContext).applyPendingRestore()` **before** `Room.databaseBuilder(...)`. That is the whole reason staging exists: the swap happens when nothing has the file open.

- [ ] **Step 6: Run the tests and the neighbouring device classes.**

Run: the command from Step 2, then `cz.olda.tasks.AppContainerTest` and `cz.olda.tasks.data.AppDatabaseTest`, then `gradlew.bat testDebugUnitTest`.
Expected: PASS. **`FakeTaskDao` and `FakeSettingDao` live inside `TodayViewModelTest.kt`** and must grow with any DAO change; there is none here, but run the unit suite anyway.

- [ ] **Step 7: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks app/src/androidTest/java/cz/olda/tasks/platform
git commit -m "feat: write the database to a file, and stage one to put back"
```

---

### Task 3: The two rows in Settings

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/AppViewModelProvider.kt`
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/settings/SettingsScreenTest.kt`

**Interfaces:**
- Consumes: `DatabaseBackup`, `BackupOutcome`, `suggestedBackupName` (Task 2).
- Produces:
  - `SettingsState` gains `backupMessage: String?` — what the last backup or restore said, or null.
  - `SettingsViewModel.backUpTo(target: Uri)`, `stageRestoreFrom(source: Uri)`, and `restartForRestore: StateFlow<Boolean>` — true once a file is staged and the app should restart.
  - `AppContainer.databaseBackup: DatabaseBackup`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun thereIsABackUpRowAndARestoreRow()
@Test fun theRestoreRowAsksBeforeReplacingAnything()
@Test fun confirmingTheRestoreReportsTheChoice()
@Test fun dismissingTheConfirmationChangesNothing()
@Test fun whatTheLastBackupSaidIsShown()
@Test fun nothingIsShownBeforeAnyBackupHasBeenTaken()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.settings.SettingsScreenTest`
Expected: FAIL — the rows do not exist. **Back up his database first.**

- [ ] **Step 3: Add the rows, the confirmation and the pickers.**

A **Backup** section under the Google one. "Back up now" launches `ActivityResultContracts.CreateDocument("application/octet-stream")` with `suggestedBackupName(LocalDate.now())`; "Restore from a file" launches `ActivityResultContracts.OpenDocument()` and, on a file, shows `ConfirmDeleteDialog`-style confirmation saying everything on the phone will be replaced. **Review Focus 5: both launchers hand back null when he cancels, and a null is not a file** — it must leave no message and change nothing.

After a successful stage, restart so the swap runs: finish the activity and start it again, which is a builder call (restarting the activity against exiting the process).

- [ ] **Step 4: Run them and watch them pass.**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Run the whole thing.**

Run: `gradlew.bat testDebugUnitTest`, then a full `gradlew.bat connectedDebugAndroidTest`.
Expected: PASS. A failure count that moves between two identical runs is the phone, not the code.

- [ ] **Step 6: On the phone.**

`gradlew.bat installDebug`, restore his database, then by hand: back up to Drive, check the file is about 100 kB, add a task, restore the backup, and check the task is gone and the other 31 are there.

- [ ] **Step 7: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks app/src/main/res/values/strings.xml app/src/androidTest
git commit -m "feat: back up and restore from Settings"
```

---

## Self-review notes

**Spec coverage.** Flushing the side file → Task 2 Step 3. The file picker and the suggested name → Tasks 2 and 3. Verifying the copy → Task 2. Judging a file before touching anything → Task 1, used by Task 2. The confirmation → Task 3. Staging and the swap-on-next-start → Task 2, wired in Step 5. Refusing a newer backup by name → Task 1. Nothing in the spec is unclaimed.

**Where the Review Focus items live.** 1 → Task 2's `aBackupContainsWritesThatWereStillPendingInTheSideFile`. 2 → Task 1's `aFileThatIsNotADatabaseIsRefused` and Task 2's staging tests. 3 → Task 1's `aBackupFromALaterVersionIsRefused`. 4 → Task 2's `aTruncatedStagedFileIsNotSwappedInAndTheLiveDatabaseSurvives`. 5 → Task 3's cancellation, which Step 3 names.

**One thing the spec leaves open that this plan pins.** The schema version becomes `AppDatabase.SCHEMA_VERSION`, so the number sits once beside the `@Database` annotation rather than being repeated wherever a backup is judged.

**Proportion.** Spec about 110 lines, plan about 210. Code blocks are test names and assertions; the only prescribed body is the header-bytes helper the tests need to be unambiguous.
