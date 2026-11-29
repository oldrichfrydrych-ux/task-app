# Phase 4 · Google Tasks sync — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Olda's tasks appear in Google Calendar and Gmail's Tasks panel, a tick or an edit in either place reaches the other, and a week passes with nothing lost and nothing duplicated.

**Architecture:** Everything that could lose or duplicate a task is pure Kotlin in `data/sync/`, tested on the PC against an in-memory `FakeGoogleTasksApi`. Each task row carries a **shadow** — the last version the phone and Google agreed on, as JSON — so "changed here" and "changed there" are answered by comparing values rather than two clocks, and a conflict resolves field by field. Android-only work (the access token, the Ktor engine, WorkManager) sits in `platform/` behind one-function seams.

**Tech Stack:** Kotlin, Ktor client 3.6.x (via `ktor-bom`), kotlinx.serialization, `play-services-auth` (`AuthorizationClient` only), WorkManager, Room with KSP, `java.time`, Jetpack Compose, Material 3, JUnit 4, Ktor `MockEngine`, Compose UI tests, `room-testing`.

**Spec:** `docs/superpowers/specs/2026-11-29-phase-4-google-tasks-sync-design.md` (which argues from `docs/design.md`, the Phase 4 roadmap row and the sections "Constraints" and "Google Tasks sync")

## Global Constraints

- Package `cz.olda.tasks`, minimum SDK 29, target SDK 37, one `app` module, Gradle Kotlin DSL.
- **One new permission and only one: `android.permission.INTERNET`.** Normal, granted at install, no dialog and no refusal path. No `GET_ACCOUNTS`, no `ACCESS_NETWORK_STATE`.
- **New libraries, and only these:** `io.ktor:ktor-bom` with `ktor-client-core`, `ktor-client-okhttp`, `ktor-client-content-negotiation`, `ktor-serialization-kotlinx-json` and (test only) `ktor-client-mock`; `org.jetbrains.kotlinx:kotlinx-serialization-json`; `com.google.android.gms:play-services-auth`; `androidx.work:work-runtime-ktx`; and the `org.jetbrains.kotlin.plugin.serialization` Gradle plugin. All versions pinned in `gradle/libs.versions.toml`. Anything beyond this list needs Olda's yes first.
- **Ready for Windows (Phase 8):** everything in `data/` — the new `data/sync/` included — uses no `android.*` imports and no `Context`. `DataLayerIsPlatformFreeTest` enforces it on every unit-test run. `java.time`, `androidx.room`, Ktor's client core and kotlinx.serialization are all fine. The Ktor **engine** is built in `platform/` and injected, so `data/` never names it. Every Android-only file of this phase lives in `cz.olda.tasks.platform`.
- **New DAOs are `abstract class`, never `interface`**, and **`FakeTaskDao` in `app/src/test/` must grow with `TaskDao`.** Phase 3 lost seven tasks' worth of JVM compilation because nobody ran `testDebugUnitTest` beside the device command. Run both, always.
- Code identifiers in English. Every user-facing string in `res/values/strings.xml` (131 today). There is no `values-cs`; the interface is English.
- **`due` from Google is read as a plain `LocalDate` from its first ten characters, never as an `Instant`.** Prague is always ahead of UTC, so reading `2026-12-24T00:00:00.000Z` as an instant lands on the 23rd.
- **Every write to Google is `PATCH`, never `PUT`.** `tasks.update` is a PUT and drops fields omitted from the body.
- **Every read passes `showCompleted=true&showHidden=true&showDeleted=true`.** `hidden` means *completed and tidied away*; `deleted` means *gone*. Confusing them deletes his completed history.
- **The database holds Olda's 31 real tasks and there is no destructive-migration fallback, ever.** Version 3 is what is on his phone. Before every device-test run: back up with `adb exec-out "run-as cz.olda.tasks cat /data/data/cz.olda.tasks/databases/tasks.db"` (and `-shm`, `-wal`) into the gitignored `.superpowers/sdd/db-backup/`, **never `adb shell cat`** (it converts LF to CRLF and corrupts the file); restore afterwards and check the sizes are tens of kilobytes, not tens of bytes. `run-as` only works on a debuggable build.
- **The phone must be awake and not in his hands**, or every Compose test fails at once with "No compose hierarchies found in the app": `adb shell input keyevent KEYCODE_WAKEUP` before each run. **A failure count that changes between two identical runs means he is using the phone** — `adb exec-out screencap -p` before blaming the code.
- Export `MSYS_NO_PATHCONV=1` in Git Bash before any adb command carrying an absolute device path, or `adb push` silently rewrites it and still prints "1 file pushed".
- Commands (Windows: `gradlew.bat`):
  - unit tests: `gradlew.bat testDebugUnitTest`, one class with `--tests "cz.olda.tasks.X"`
  - device tests: `gradlew.bat connectedDebugAndroidTest`; **one class** with `-Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.X` (15 seconds instead of four minutes — `--tests` is not a valid option here). One full run at the end of the phase. The results file is overwritten by each run, so check the test count matches the class just run.
  - install: `gradlew.bat installDebug`
- Commit at the end of every task with a clear message, then push. **Never commit `local.properties`, keystores or API keys.**

## Review Focus

Five things the spec implies, that a reasonable person would expect to work, and that no task's own tests would otherwise reach. Each has its test in the task that owns the code.

1. **The same change arriving twice.** Every run re-reads the last minute on purpose. `TaskDao.markDone` is a no-op when the task is already done, but `completeAndCreateNext` inserts the successor unconditionally — so a repeat's completion applied twice inserts a second occurrence. This is the most likely way this phase breaks the top anti-goal, because the overlap exists on every single run. → Task 10.
2. **A local-only edit colliding with a remote synced change.** Priority, tag, heading, snooze and `followParent` all bump `updatedAt`, and Google has heard of none of them. Raising a priority on the phone must not un-tick a task he ticked in Gmail. → Tasks 5 and 9.
3. **A run that dies partway through.** No task half-pushed, no shadow claiming an agreement that never happened, and the next run resumes rather than starting over. The phone's network will do this regularly. → Task 11.
4. **A `⏰` line he has edited by hand.** Unparseable (`⏰ 25:99`), moved below the first line, duplicated, or a legitimate `⏰ 00:00`, which is midnight and not a missing time. A typo in his notes must never silently move a reminder. → Task 3.
5. **Signing in as a different account with ids already in the database.** One wrong tap in the account picker, and without a guard his 31 tasks go into the wrong account and then into the right one again. → Task 13.

---

### Task 1: Prove we can reach Google

Before eleven tasks of engine work rest on it, establish that the Cloud project, the consent screen and the token actually work on his phone — and settle the one open question in the spec: whether a client ID string has to reach the code at all.

This is the only task in the plan whose verification is manual. It has a real deliverable (`GoogleAuth`, kept and used by every later task) and a throwaway button that Task 13 removes.

**Olda does steps 1 to 7 of "What he has to do himself, in order" in the spec before this task can finish.** Do not start the code until he confirms the Cloud project exists, the Tasks API is enabled, publishing status reads **In production**, and an **Android** OAuth client exists for package `cz.olda.tasks` with the SHA-1 from `gradlew.bat signingReport` (the `Variant: debug` one).

**Files:**
- Modify: `gradle/libs.versions.toml`
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/cz/olda/tasks/data/sync/TokenSource.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/GoogleAuth.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsScreen.kt` (a temporary button)
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `fun interface TokenSource { suspend fun bearer(): String? }` in `data/sync/` — null when nobody is signed in or consent is needed. This is the only thing the engine ever knows about authentication.
  - `sealed interface AuthResult` in `platform/` with `data class Token(val token: String, val address: String?)`, `data class NeedsConsent(val intent: android.app.PendingIntent)`, `data class Failed(val message: String)`.
  - `class GoogleAuth(context: Context) : TokenSource` in `platform/` with `suspend fun authorize(): AuthResult`, `override suspend fun bearer(): String?` (returns a token only when one is available without consent), `fun signOut()`.
  - `AppContainer.googleAuth: GoogleAuth` and `AppContainer.tokenSource: TokenSource`.

- [ ] **Step 1: Add the dependencies and the permission.**

In `libs.versions.toml`: a `playServicesAuth` version and `play-services-auth = { group = "com.google.android.gms", name = "play-services-auth", version.ref = "playServicesAuth" }`. In `app/build.gradle.kts`: `implementation(libs.play.services.auth)`. In `AndroidManifest.xml`, above the existing permissions, `<uses-permission android:name="android.permission.INTERNET" />` with a comment saying Phase 4 is where `CLAUDE.md` allows it.

- [ ] **Step 2: Write `GoogleAuth`.**

`authorize()` builds an `AuthorizationRequest` with the single scope `https://www.googleapis.com/auth/tasks` and calls `Identity.getAuthorizationClient(context).authorize(request)`. If the result `hasResolution()`, return `NeedsConsent(result.pendingIntent!!)`; otherwise return `Token(result.accessToken!!, address)`. Bridge the `Task<AuthorizationResult>` to a suspend function with `kotlinx.coroutines.tasks.await` if it resolves, or `suspendCancellableCoroutine` with the success and failure listeners if it does not — do not add a dependency for this.

`bearer()` calls `authorize()` and returns the token from a `Token`, or null for the other two.

Cache the token in memory with its expiry and reuse it; drop it on a 401, which Task 7 wires up.

- [ ] **Step 3: Add the temporary proof button to Settings.**

A single `OutlinedButton` labelled from a new string, which calls a ViewModel function that runs `authorize()`, and on `NeedsConsent` launches the intent with `rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult())`. On `Token`, log the first six characters of the token and the address. Nothing is persisted.

- [ ] **Step 4: Install on the phone and sign in by hand.**

Run: `gradlew.bat installDebug`
Then, on the phone: Settings → the new button → pick his account → on the warning screen **Advanced → Go to Tasks (unsafe)** → **Allow**.
Expected: logcat shows a token prefix and his address. `adb logcat -s GoogleAuth:D` to watch it.

- [ ] **Step 5: Settle the client-ID question and record the answer.**

If Step 4 produced a token with nothing but the package name and SHA-1 registered, the spec's assumption holds: **no client ID reaches the code**, and nothing more is needed. Write that one-line finding into the spec's "What he has to do himself" section, replacing the paragraph that says it is verified here.

If instead it failed for want of a client ID, add `googleClientId` to `local.properties` (already gitignored), surface it through `buildConfigField` in `app/build.gradle.kts` with `buildFeatures { buildConfig = true }`, pass `BuildConfig.GOOGLE_CLIENT_ID` into `GoogleAuth`, and record *that* in the spec instead. **Never commit the value.**

- [ ] **Step 6: Run the whole unit suite.**

Run: `gradlew.bat testDebugUnitTest`
Expected: PASS, `DataLayerIsPlatformFreeTest` included — `data/sync/TokenSource.kt` must contain no `android.*` import and no `Context`.

- [ ] **Step 7: Commit.**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts app/src/main/AndroidManifest.xml app/src/main/java/cz/olda/tasks app/src/main/res/values/strings.xml docs/superpowers/specs
git commit -m "feat: sign in to Google and get a Tasks token"
```

---

### Task 2: Database version 4, and strings in settings

Three additive columns and the string half of `SettingsRepository`. Everything later in this phase needs one or the other.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/entity/TaskEntity.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/entity/ListEntity.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/AppDatabase.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/Migrations.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/SettingsRepository.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/SettingDao.kt` (only if `get` is missing)
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Create: `app/schemas/cz.olda.tasks.data.AppDatabase/4.json` (written by KSP; committed)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/MigrationTest.kt` (one new case)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/SettingsRepositoryTest.kt` (new cases)

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `TaskEntity.syncShadow: String? = null` — the last state the phone and Google agreed on, as JSON. KDoc: written only by the sync engine; a null means never synced.
  - `TaskEntity.rolledFromTaskId: Long? = null` — the id of the completion that created this occurrence. KDoc: how a repeat avoids being created twice and how an untick finds its successor from any process.
  - `ListEntity.syncShadow: String? = null`
  - `val MIGRATION_3_4: Migration` in `Migrations.kt`
  - `SettingsRepository.observeString(key: String, default: String?): Flow<String?>`, `suspend fun getString(key: String): String?`, `suspend fun setString(key: String, value: String?)` (a null value deletes the row), and in the companion object: `const val SYNC_ACCOUNT = "sync.account"`, `const val SYNC_LAST_RUN_AT = "sync.lastRunAt"`, `const val SYNC_LAST_ERROR = "sync.lastError"`, and `fun syncMarkKey(googleListId: String) = "sync.mark.$googleListId"`.
  - `AppDatabase` at `version = 4`.

- [ ] **Step 1: Write the failing migration test.**

In `MigrationTest.kt`, beside the existing cases, following their shape:

```kotlin
@Test fun aTaskWrittenAtVersionThreeSurvivesWithNoShadow() {
    helper.createDatabase(DB, 3).use { db ->
        db.execSQL("INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) VALUES ('🌊Práce', '#3D6BE0', 0, 1, 0)")
        db.execSQL(
            "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, priority, " +
                "done, position, dueDate, dueMinute, recurrence, snoozedUntil, updatedAt) " +
                "VALUES ('Číst při Týdenním resetu (pondělí).', '', 'cist pri tydennim resetu (pondeli).', '', 1, 2, 0, 0, 20785, 900, 'FREQ=WEEKLY;BYDAY=MO', NULL, 7)",
        )
    }
    helper.runMigrationsAndValidate(DB, 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).use { db ->
        db.query("SELECT title, dueDate, dueMinute, recurrence, syncShadow, rolledFromTaskId FROM tasks").use { row ->
            assertTrue("the task is gone", row.moveToFirst())
            assertEquals("Číst při Týdenním resetu (pondělí).", row.getString(0))
            assertEquals(20785L, row.getLong(1))
            assertEquals(900, row.getInt(2))
            assertEquals("FREQ=WEEKLY;BYDAY=MO", row.getString(3))
            assertTrue("a migrated task must have no shadow", row.isNull(4))
            assertTrue("a migrated task was rolled from nothing", row.isNull(5))
            assertEquals("exactly one task", 1, row.count)
        }
        db.query("SELECT name, syncShadow, googleListId FROM lists").use { row ->
            assertTrue(row.moveToFirst())
            assertEquals("🌊Práce", row.getString(0))
            assertTrue("a migrated list must have no shadow", row.isNull(1))
            assertTrue("and no Google list id", row.isNull(2))
        }
    }
}
```

- [ ] **Step 2: Run it and watch it fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.MigrationTest`
Expected: FAIL — `MIGRATION_3_4` does not exist (a compile error until Step 3).
**Back up the database before this run and restore it afterwards** (Global Constraints).

- [ ] **Step 3: Add the columns and bump the version.**

The three fields as in Interfaces, each with its KDoc. `AppDatabase`: `version = 4`.

- [ ] **Step 4: Build once so KSP exports the schema, then write the migration from it.**

Run: `gradlew.bat assembleDebug`, which writes `app/schemas/cz.olda.tasks.data.AppDatabase/4.json`.
Then write `MIGRATION_3_4` with three `ALTER TABLE` statements: `tasks` gains `syncShadow TEXT DEFAULT NULL` and `rolledFromTaskId INTEGER DEFAULT NULL`, `lists` gains `syncShadow TEXT DEFAULT NULL`. Register it in `AppContainer`: `.addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)`. Follow `MIGRATION_2_3`'s KDoc convention — say it is additive and why there is no destructive fallback.

- [ ] **Step 5: Run the migration test and watch it pass.**

Run: as Step 2. Expected: PASS.

- [ ] **Step 6: Write the failing settings-string tests.**

In `SettingsRepositoryTest.kt`:

```kotlin
@Test fun anAbsentStringReadsAsItsDefault() = runBlocking {
    assertNull(repo.observeString(SettingsRepository.SYNC_ACCOUNT, default = null).first())
    assertEquals("x", repo.observeString("whatever", default = "x").first())
}
@Test fun aStringIsRememberedAndCanBeReplaced() = runBlocking {
    repo.setString(SettingsRepository.SYNC_ACCOUNT, "a@example.com")
    assertEquals("a@example.com", repo.getString(SettingsRepository.SYNC_ACCOUNT))
    repo.setString(SettingsRepository.SYNC_ACCOUNT, "b@example.com")
    assertEquals("b@example.com", repo.getString(SettingsRepository.SYNC_ACCOUNT))
}
@Test fun aNullValueRemovesTheSetting() = runBlocking {
    repo.setString(SettingsRepository.SYNC_ACCOUNT, "a@example.com")
    repo.setString(SettingsRepository.SYNC_ACCOUNT, null)
    assertNull(repo.getString(SettingsRepository.SYNC_ACCOUNT))
}
@Test fun stringsAndBooleansDoNotCollide() = runBlocking {
    repo.setBoolean(SettingsRepository.HIDE_REPEATS, true)
    assertNull(repo.getString(SettingsRepository.HIDE_REPEATS))
    assertTrue(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false).first())
}
@Test fun aMarkKeyIsPerList() {
    assertNotEquals(SettingsRepository.syncMarkKey("a"), SettingsRepository.syncMarkKey("b"))
}
```

- [ ] **Step 7: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.SettingsRepositoryTest`
Expected: FAIL — the string functions do not exist.

- [ ] **Step 8: Implement the string trio.**

`observeString` maps the stored value straight through, substituting `default` when the row is absent. `setString` with a null value calls a new `@Query("DELETE FROM settings WHERE `key` = :key")` on `SettingDao`; a non-null one reuses `put`. Add `suspend fun get(key: String): String?` to `SettingDao` if it is not already there.

- [ ] **Step 9: Run both device classes and the whole unit suite.**

Run: the two commands above, then `gradlew.bat testDebugUnitTest`.
Expected: PASS, and `DataLayerIsPlatformFreeTest` still green. **`FakeTaskDao` may need the new columns** — fix it here rather than discovering it seven tasks later.

- [ ] **Step 10: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/main/java/cz/olda/tasks/AppContainer.kt app/schemas app/src/androidTest app/src/test
git commit -m "feat: database 4 adds the sync shadow and the rolled-from link"
```

---

### Task 3: The ⏰ line

The one place a due time crosses into Google and back. Pure Kotlin, no Android, no database, no clock — and the single most important round-trip property in this phase: if composing and parsing are not exact inverses, every sync sees a difference, rewrites every task, and moves his reminders each time.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/sync/NotesWithTime.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/sync/NotesWithTimeTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `data class NotesAndTime(val notes: String, val dueMinute: Int?)`
  - `fun composeNotes(notes: String, dueMinute: Int?, limit: Int = GOOGLE_NOTES_LIMIT): String` — the time line first, a blank line, then his text. Returns `notes` unchanged when `dueMinute` is null, and just the line when `notes` is blank.
  - `fun parseNotes(googleNotes: String?): NotesAndTime` — strips a leading time line and the one blank line after it. Never throws.
  - `const val GOOGLE_NOTES_LIMIT = 8192`
  - `const val TIME_MARK = "⏰"`

- [ ] **Step 1: Write the failing tests.**

```kotlin
class NotesWithTimeTest {
    @Test fun aTimeBecomesTheFirstLine() =
        assertEquals("⏰ 15:30\n\nPtát se na tu fakturu.", composeNotes("Ptát se na tu fakturu.", 930))
    @Test fun noTimeLeavesTheNotesAlone() =
        assertEquals("Ptát se na tu fakturu.", composeNotes("Ptát se na tu fakturu.", null))
    @Test fun aTimeWithNoNotesIsJustTheLine() = assertEquals("⏰ 15:30", composeNotes("", 930))
    @Test fun noTimeAndNoNotesIsEmpty() = assertEquals("", composeNotes("", null))
    @Test fun theHourIsAlwaysTwoDigits() = assertEquals("⏰ 08:05", composeNotes("", 485))

    @Test fun theLineIsReadBackOut() =
        assertEquals(NotesAndTime("Ptát se na tu fakturu.", 930), parseNotes("⏰ 15:30\n\nPtát se na tu fakturu."))
    @Test fun midnightIsATimeAndNotAMissingOne() =
        assertEquals(NotesAndTime("", 0), parseNotes("⏰ 00:00"))
    @Test fun aSingleDigitHourTypedByHandIsAccepted() =
        assertEquals(NotesAndTime("", 570), parseNotes("⏰ 9:30"))
    @Test fun anUnparseableLineStaysInTheNotes() =
        assertEquals(NotesAndTime("⏰ 25:99\n\nabc", null), parseNotes("⏰ 25:99\n\nabc"))
    @Test fun wordsAfterTheMarkStayInTheNotes() =
        assertEquals(NotesAndTime("⏰ tomorrow", null), parseNotes("⏰ tomorrow"))
    @Test fun onlyTheFirstLineCounts() =
        assertEquals(NotesAndTime("abc\n\n⏰ 15:30", null), parseNotes("abc\n\n⏰ 15:30"))
    @Test fun aSecondLineFurtherDownIsLeftWhereItIs() =
        assertEquals(NotesAndTime("abc\n⏰ 09:00", 930), parseNotes("⏰ 15:30\n\nabc\n⏰ 09:00"))
    @Test fun nullNotesAreEmptyNotes() = assertEquals(NotesAndTime("", null), parseNotes(null))

    // The property that matters more than any other in this phase.
    @Test fun composingThenParsingIsTheIdentity() {
        val notes = listOf("", "abc", "a\nb", "\n\nabc", "abc\n", "⏰ 09:00", "abc\n\n⏰ 09:00", "  ")
        val minutes = listOf(null, 0, 1, 485, 930, 1439)
        for (n in notes) for (m in minutes) {
            assertEquals("notes=${n.replace("\n", "\\n")} minute=$m", NotesAndTime(n, m), parseNotes(composeNotes(n, m)))
        }
    }

    @Test fun theLineSurvivesAndTheNotesAreCutAtTheLimit() {
        val composed = composeNotes("x".repeat(GOOGLE_NOTES_LIMIT), 930)
        assertEquals(GOOGLE_NOTES_LIMIT, composed.length)
        assertTrue(composed.startsWith("⏰ 15:30\n\n"))
        assertEquals(930, parseNotes(composed).dueMinute)
    }
    @Test fun notesAloneAreCutAtTheLimit() =
        assertEquals(GOOGLE_NOTES_LIMIT, composeNotes("x".repeat(GOOGLE_NOTES_LIMIT + 10), null).length)
}
```

Note the deliberate asymmetry in `composingThenParsingIsTheIdentity`: `"⏰ 09:00"` as his own notes text round-trips only because `composeNotes` with a null minute returns it unchanged and `parseNotes` then reads it as a time — so **that one pair is excluded from the property**, or `composeNotes` must escape it. Choose the second: when `dueMinute` is null and `notes` begins with a parseable time line, `composeNotes` prefixes a single newline so the line is no longer first. Add `@Test fun hisOwnTimeLineIsNotMistakenForOurs()` asserting `parseNotes(composeNotes("⏰ 09:00", null)) == NotesAndTime("⏰ 09:00", null)`.

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.sync.NotesWithTimeTest"`
Expected: FAIL — `NotesWithTime.kt` does not exist.

- [ ] **Step 3: Implement `composeNotes` and `parseNotes`.**

The line is `"$TIME_MARK %02d:%02d"`. `parseNotes` matches the first line against `Regex("^⏰\\s*(\\d{1,2}):(\\d{2})$")` and accepts it only when the hour is 0–23 and the minute 0–59. Truncation cuts his text, never the line.

- [ ] **Step 4: Run them and watch them pass.**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data/sync app/src/test/java/cz/olda/tasks/data/sync
git commit -m "feat: the due time travels as a line in Google's notes"
```

---

### Task 4: Google's shapes, and the mapping to ours

The DTOs and the five-field translation. Still pure. This is where the date trap lives.

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (the serialization plugin and artifact)
- Create: `app/src/main/java/cz/olda/tasks/data/sync/GoogleDtos.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/sync/TaskMapper.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/sync/TaskMapperTest.kt`

**Interfaces:**
- Consumes: `NotesAndTime`, `composeNotes`, `parseNotes` (Task 3).
- Produces:
  - In `GoogleDtos.kt`, `@Serializable` data classes with every field nullable and defaulted to null: `GoogleTask(id, title, notes, status, due, completed, deleted, hidden, parent, position, updated)`, `GoogleTaskList(id, title, updated)`, `GoogleTaskPage(items: List<GoogleTask> = emptyList(), nextPageToken: String? = null)`, `GoogleTaskListPage(items: List<GoogleTaskList> = emptyList(), nextPageToken: String? = null)`. Plus `const val STATUS_DONE = "completed"` and `const val STATUS_OPEN = "needsAction"`, and `const val GOOGLE_TITLE_LIMIT = 1024`.
  - In `TaskMapper.kt`:
    - `data class SyncedFields(val title: String, val notes: String, val due: LocalDate?, val done: Boolean, val parentGoogleId: String?)` — the five fields, and the **only** five this phase ever writes on either side.
    - `fun syncedFieldsOf(task: TaskEntity, parentGoogleId: String?): SyncedFields`
    - `fun syncedFieldsOf(remote: GoogleTask): SyncedFields`
    - `fun toGoogleTask(fields: SyncedFields): GoogleTask` — for an insert or a patch body; sets no `parent` or `position`, which are output-only.
    - `fun applyTo(task: TaskEntity, fields: SyncedFields, parentTaskId: Long?, now: Long): TaskEntity` — returns a copy with only the synced columns changed, plus `titleNormalised`/`notesNormalised` recomputed and `updatedAt = now`. Everything Google has never heard of is carried through untouched.

- [ ] **Step 1: Add the serialization plugin and artifact.**

`libs.versions.toml`: `kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }` under `[plugins]`, and `kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json" }` under `[libraries]` (the version comes from the BOM already on the classpath). `app/build.gradle.kts`: the plugin alias and `implementation(libs.kotlinx.serialization.json)`.

- [ ] **Step 2: Write the failing tests.**

```kotlin
class TaskMapperTest {
    private val base = TaskEntity(id = 1, title = "t", titleNormalised = "t", notesNormalised = "", listId = 1)

    @Test fun googlesDueDateIsALocalDateAndNeverAnInstant() =
        assertEquals(LocalDate.of(2026, 12, 24), syncedFieldsOf(GoogleTask(due = "2026-12-24T00:00:00.000Z")).due)
    @Test fun ourDueDateGoesUpAsMidnightUtc() =
        assertEquals("2026-12-24T00:00:00.000Z", toGoogleTask(fields(due = LocalDate.of(2026, 12, 24))).due)
    @Test fun noDateIsNoDate() = assertNull(syncedFieldsOf(GoogleTask(due = null)).due)
    @Test fun aMalformedDueDateIsNoDateRatherThanACrash() = assertNull(syncedFieldsOf(GoogleTask(due = "soon")).due)

    @Test fun theTimeOfDayRidesInTheNotes() {
        val f = syncedFieldsOf(base.copy(notes = "abc", dueMinute = 930), parentGoogleId = null)
        assertEquals("⏰ 15:30\n\nabc", f.notes)
    }
    @Test fun theTimeOfDayComesBackOutOfTheNotes() {
        val applied = applyTo(base, syncedFieldsOf(GoogleTask(title = "t", notes = "⏰ 15:30\n\nabc")), null, now = 5)
        assertEquals(930, applied.dueMinute)
        assertEquals("abc", applied.notes)
    }

    @Test fun doneMapsBothWays() {
        assertTrue(syncedFieldsOf(GoogleTask(status = STATUS_DONE)).done)
        assertFalse(syncedFieldsOf(GoogleTask(status = STATUS_OPEN)).done)
        assertEquals(STATUS_DONE, toGoogleTask(fields(done = true)).status)
    }
    @Test fun anAbsentStatusIsOpen() = assertFalse(syncedFieldsOf(GoogleTask(status = null)).done)

    @Test fun aLongTitleIsCutForGoogle() =
        assertEquals(GOOGLE_TITLE_LIMIT, toGoogleTask(fields(title = "x".repeat(GOOGLE_TITLE_LIMIT + 10))).title!!.length)

    @Test fun applyingTouchesOnlyTheFiveSyncedColumns() {
        val rich = base.copy(
            notes = "old", priority = 1, headingId = 7, recurrence = "FREQ=DAILY", snoozedUntil = 99,
            durationMinutes = 30, goalId = 3, dueMinute = 600, position = 4,
        )
        val applied = applyTo(rich, syncedFieldsOf(GoogleTask(title = "new", notes = "fresh")), null, now = 5)
        assertEquals("new", applied.title)
        assertEquals("fresh", applied.notes)
        assertEquals(1, applied.priority)
        assertEquals(7L, applied.headingId)
        assertEquals("FREQ=DAILY", applied.recurrence)
        assertEquals(99L, applied.snoozedUntil)
        assertEquals(30, applied.durationMinutes)
        assertEquals(3L, applied.goalId)
        assertEquals(4, applied.position)
    }
    @Test fun applyingRewritesTheNormalisedColumnsSoSearchKeepsWorking() {
        val applied = applyTo(base, syncedFieldsOf(GoogleTask(title = "Zavolat Zubaři", notes = "Příští týden")), null, now = 5)
        assertEquals("zavolat zubari", applied.titleNormalised)
        assertEquals("pristi tyden", applied.notesNormalised)
    }
    @Test fun applyingAClearedNotesLineClearsTheTime() {
        val applied = applyTo(base.copy(dueMinute = 930), syncedFieldsOf(GoogleTask(title = "t", notes = "")), null, now = 5)
        assertNull(applied.dueMinute)
    }
    @Test fun aTaskAndItsGoogleFormRoundTrip() {
        val task = base.copy(title = "Zavolat zubaři", notes = "abc", dueDate = 20785, dueMinute = 930, done = false)
        val up = syncedFieldsOf(task, parentGoogleId = "p1")
        assertEquals(up, syncedFieldsOf(toGoogleTask(up).copy(parent = "p1")))
    }
}
```
(`fields(...)` is a local helper with defaults; `private fun fields(title: String = "t", notes: String = "", due: LocalDate? = null, done: Boolean = false, parentGoogleId: String? = null) = SyncedFields(...)`.)

- [ ] **Step 3: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.sync.TaskMapperTest"`
Expected: FAIL — `TaskMapper.kt` does not exist.

- [ ] **Step 4: Implement the DTOs and the mapper.**

`due` is read with `runCatching { LocalDate.parse(it.take(10)) }.getOrNull()` and written as `"${date}T00:00:00.000Z"`. Normalised columns use the existing `normalise` from `data/TextNormaliser.kt`.

- [ ] **Step 5: Run them and watch them pass, then the whole unit suite.**

Run: as Step 3, then `gradlew.bat testDebugUnitTest`.
Expected: PASS, `DataLayerIsPlatformFreeTest` included.

- [ ] **Step 6: Commit.**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts app/src/main/java/cz/olda/tasks/data/sync app/src/test/java/cz/olda/tasks/data/sync
git commit -m "feat: translate between a task row and a Google task"
```

---

### Task 5: The shadow, and resolving a conflict field by field

The mechanism the whole phase rests on, and the fix for the bug the design review found: a priority change must not undo a tick made in Gmail. Pure, and a plain test matrix.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/sync/SyncShadow.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/sync/SyncShadowTest.kt`

**Interfaces:**
- Consumes: `SyncedFields` (Task 4).
- Produces:
  - `fun encodeShadow(fields: SyncedFields): String` and `fun decodeShadow(shadow: String?): SyncedFields?` — null in, null out; unreadable JSON also gives null, which reads as "never agreed".
  - `data class FieldDiff(val title: Boolean, val notes: Boolean, val due: Boolean, val done: Boolean, val parent: Boolean) { val any: Boolean get() = title || notes || due || done || parent }`
  - `fun diff(a: SyncedFields, b: SyncedFields): FieldDiff`
  - `fun merge(local: SyncedFields, remote: SyncedFields, shadow: SyncedFields?, localIsNewer: Boolean): SyncedFields` — per field: changed here only → local; changed there only → remote; changed on both → `localIsNewer`; no shadow → `localIsNewer`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
class SyncShadowTest {
    private fun f(title: String = "t", notes: String = "", due: LocalDate? = null, done: Boolean = false, parent: String? = null) =
        SyncedFields(title, notes, due, done, parent)

    @Test fun aShadowSurvivesEncoding() { val x = f("t", "n", LocalDate.of(2026, 12, 24), true, "p"); assertEquals(x, decodeShadow(encodeShadow(x))) }
    @Test fun noShadowDecodesToNothing() = assertNull(decodeShadow(null))
    @Test fun junkDecodesToNothingRatherThanThrowing() = assertNull(decodeShadow("{not json"))

    @Test fun diffNamesOnlyWhatMoved() {
        val d = diff(f(title = "a", done = false), f(title = "b", done = true))
        assertTrue(d.title); assertTrue(d.done); assertFalse(d.notes); assertFalse(d.due); assertFalse(d.parent); assertTrue(d.any)
    }
    @Test fun identicalFieldsDifferInNothing() = assertFalse(diff(f(), f()).any)

    @Test fun aChangeOnlyHereWins() =
        assertEquals("mine", merge(f(title = "mine"), f(title = "shadow"), f(title = "shadow"), localIsNewer = false).title)
    @Test fun aChangeOnlyThereWins() =
        assertEquals("theirs", merge(f(title = "shadow"), f(title = "theirs"), f(title = "shadow"), localIsNewer = true).title)
    @Test fun aChangeOnBothSidesGoesToTheNewer() {
        assertEquals("mine", merge(f(title = "mine"), f(title = "theirs"), f(title = "shadow"), localIsNewer = true).title)
        assertEquals("theirs", merge(f(title = "mine"), f(title = "theirs"), f(title = "shadow"), localIsNewer = false).title)
    }
    @Test fun withNoShadowTheNewerSideWinsOutright() =
        assertEquals("theirs", merge(f(title = "mine"), f(title = "theirs"), null, localIsNewer = false).title)

    /**
     * Review Focus 2. He retitles a task on the phone and ticks it off in Gmail. Whole-task
     * resolution would throw one of those away; per field keeps both.
     */
    @Test fun aRetitleHereAndATickThereBothSurvive() {
        val shadow = f(title = "old", done = false)
        val merged = merge(f(title = "new", done = false), f(title = "old", done = true), shadow, localIsNewer = true)
        assertEquals("new", merged.title)
        assertTrue("the tick from Gmail must survive a local retitle", merged.done)
    }
}
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.sync.SyncShadowTest"`
Expected: FAIL — `SyncShadow.kt` does not exist.

- [ ] **Step 3: Implement it.**

A `@Serializable` mirror of `SyncedFields` with the date as an ISO string, so the shadow never depends on a `LocalDate` serializer. `merge` is five independent choices, one per field.

- [ ] **Step 4: Run them and watch them pass.**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data/sync/SyncShadow.kt app/src/test/java/cz/olda/tasks/data/sync/SyncShadowTest.kt
git commit -m "feat: a shadow per task, and conflicts resolved field by field"
```

---

### Task 6: A repeat that cannot be created twice, and a restore that cannot be patched

Three correctness fixes in the repository and DAO, all independent of the network, all needed before the engine can touch a completion. One of them fixes a bug that is live on his phone today.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt`
- Modify: `app/src/test/java/cz/olda/tasks/ui/today/TodayViewModelTest.kt` — **`FakeTaskDao` is declared inside this file**, not in one of its own, and `UpcomingViewModelTest` uses it too. The three new `TaskDao` functions have to be added to it or the JVM suite stops compiling.
- Test: `app/src/androidTest/java/cz/olda/tasks/data/RecurringCompletionTest.kt` (the two repeat cases — this is where Phase 3 put the roll tests)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/TaskRepositoryTest.kt` (the restore case)

**Interfaces:**
- Consumes: `TaskEntity.rolledFromTaskId` (Task 2).
- Produces:
  - `TaskDao.occurrenceRolledFrom(completedTaskId: Long): Long?` — `@Query("SELECT id FROM tasks WHERE rolledFromTaskId = :completedTaskId AND done = 0 AND deletedAt IS NULL LIMIT 1")`.
  - `TaskDao.completeAndCreateNext` sets `rolledFromTaskId = id` on the successor and **returns 0 without inserting when `occurrenceRolledFrom(id)` already finds one**.
  - `TaskRepository.setDone` and `undoCompletion` find the successor through `occurrenceRolledFrom` instead of the in-memory `lastRoll`, which is deleted.
  - `TaskRepository.restore(id)` clears `googleId` and `syncShadow` as it clears `deletedAt`, via a new `TaskDao.clearSyncIdentity(id: Long)`.

- [ ] **Step 1: Write the failing tests.**

The first two go in `RecurringCompletionTest.kt` beside Phase 3's roll cases, the third in
`TaskRepositoryTest.kt`:

```kotlin
/** Review Focus 1. The pull overlap replays a completion; it must not create a second occurrence. */
@Test fun tickingARepeatTwiceCreatesOneOccurrence() = runBlocking {
    val id = repo.add("Běh", listId, LocalDate.of(2026, 11, 30), null, 3, recurrence = "FREQ=DAILY")
    val first = repo.setDone(id, true)
    val second = repo.setDone(id, true)
    assertNotNull(first)
    assertNull("a replayed completion must create nothing", second)
    assertEquals(1, repo.observeInList(listId).first().count { it.task.title == "Běh" })
}

/** The successor is found from any process, so the in-memory link is gone. */
@Test fun untickingARepeatTakesBackItsOccurrenceWithoutTheInMemoryLink() = runBlocking {
    val id = repo.add("Běh", listId, LocalDate.of(2026, 11, 30), null, 3, recurrence = "FREQ=DAILY")
    repo.setDone(id, true)
    val fresh = TaskRepository(db.taskDao(), clock)   // a new instance: no lastRoll anywhere
    fresh.setDone(id, false)
    assertEquals(1, fresh.observeInList(listId).first().count { it.task.title == "Běh" })
}

@Test fun restoringATaskGooglesAlreadyDeletedForgetsItsGoogleIdentity() = runBlocking {
    val id = repo.add("Zavolat zubaři", listId, null, null, 3)
    db.taskDao().setSyncState(id, googleId = "g1", shadow = "{}")
    repo.softDelete(id)
    repo.restore(id)
    val task = repo.getTask(id)!!
    assertNull("a restored task must not patch a task Google has deleted", task.googleId)
    assertNull(task.syncShadow)
    assertNull(task.deletedAt)
}
```

- [ ] **Step 2: Run them and watch them fail.**

Run both classes:
`gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.RecurringCompletionTest`
`gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.TaskRepositoryTest`
Expected: FAIL — the first two on a duplicate occurrence, the third on a missing `setSyncState`.
**Back up the database first**, and check each run's test count matches the class just run: the
results file is overwritten, so a stale pass from the other class reads as this one's result.

- [ ] **Step 3: Add the DAO queries.**

`occurrenceRolledFrom` as in Interfaces. `clearSyncIdentity(id: Long)` — `@Query("UPDATE tasks SET googleId = NULL, syncShadow = NULL WHERE id = :id")`. `setSyncState(id: Long, googleId: String?, shadow: String?)` — the engine's write, also what the test above uses. All on `TaskDao`, which is already an `abstract class`.

- [ ] **Step 4: Make the completion idempotent and the untick process-independent.**

In `completeAndCreateNext`, return 0 early when `occurrenceRolledFrom(id) != null`, and set `rolledFromTaskId = id` on the inserted copy. In `TaskRepository`, delete the `lastRoll` field and rewrite `dropRolledOccurrence` to call `taskDao.occurrenceRolledFrom(id)` and hard-delete what it finds. Keep the KDoc honest about what changed and why — the old comment says the link is held in memory because only the on-screen snackbar needs it, and that is no longer true.

- [ ] **Step 5: Clear the Google identity on restore.**

`TaskRepository.restore` calls `taskDao.clearSyncIdentity(id)` in the same transaction as the existing `restore`. Add a `@Transaction` wrapper on the DAO rather than two repository calls, so a crash between them is impossible.

- [ ] **Step 6: Run the tests, the neighbouring device classes, and the whole unit suite.**

Run: both commands from Step 2, then `AppDatabaseTest` and `NextReminderTest` (they share `TaskDao`), then `gradlew.bat testDebugUnitTest`.
Expected: PASS. **`FakeTaskDao` inside `TodayViewModelTest.kt` needs the three new functions** or the JVM suite will not compile — Phase 3 lost seven tasks to exactly this.

- [ ] **Step 7: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/test app/src/androidTest
git commit -m "fix: a repeat cannot roll twice, and a restored task forgets its Google id"
```

---

### Task 7: The nine calls, over Ktor

The HTTP layer. Tested on the PC with Ktor's `MockEngine`, so every URL, query parameter and request body is pinned without a network or a phone.

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`
- Create: `app/src/main/java/cz/olda/tasks/data/sync/GoogleTasksApi.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/sync/KtorGoogleTasksApi.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/HttpClientFactory.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/sync/KtorGoogleTasksApiTest.kt`

**Interfaces:**
- Consumes: `TokenSource` (Task 1), the DTOs (Task 4).
- Produces:
  - `interface GoogleTasksApi` with:
    - `suspend fun listTaskLists(): List<GoogleTaskList>`
    - `suspend fun createTaskList(title: String): GoogleTaskList`
    - `suspend fun patchTaskList(id: String, title: String): GoogleTaskList`
    - `suspend fun deleteTaskList(id: String)`
    - `suspend fun listTasks(taskListId: String, updatedMin: String?): List<GoogleTask>`
    - `suspend fun insertTask(taskListId: String, task: GoogleTask): GoogleTask`
    - `suspend fun patchTask(taskListId: String, taskId: String, task: GoogleTask): GoogleTask`
    - `suspend fun moveTask(taskListId: String, taskId: String, parent: String?, destinationTaskListId: String?): GoogleTask`
    - `suspend fun deleteTask(taskListId: String, taskId: String)`
  - `class NotSignedInException : Exception()` and `class SyncHttpException(val status: Int, message: String) : Exception(message)` in `GoogleTasksApi.kt`.
  - `class KtorGoogleTasksApi(private val client: HttpClient, private val tokenSource: TokenSource) : GoogleTasksApi` — paginates `listTaskLists` and `listTasks` to exhaustion with `maxResults=100`.
  - `fun googleTasksHttpClient(): HttpClient` in `platform/HttpClientFactory.kt` — the OkHttp engine, `ContentNegotiation` with `Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }`, and a request timeout.

- [ ] **Step 1: Add the Ktor dependencies.**

`libs.versions.toml`: a `ktor` version (3.6.x; pin what Gradle resolves) and `ktor-bom = { group = "io.ktor", name = "ktor-bom", version.ref = "ktor" }`, plus unversioned entries for `ktor-client-core`, `ktor-client-okhttp`, `ktor-client-content-negotiation`, `ktor-serialization-kotlinx-json` and `ktor-client-mock`. `app/build.gradle.kts`: `implementation(platform(libs.ktor.bom))` beside the existing BOM lines, the four `implementation`s, and `testImplementation(libs.ktor.client.mock)`.

- [ ] **Step 2: Write the failing tests.**

A `MockEngine` that records requests and replies with canned JSON, and a `TokenSource` of `{ "tok" }`.

```kotlin
class KtorGoogleTasksApiTest {
    @Test fun everyRequestCarriesTheBearerToken()
    @Test fun aMissingTokenIsNotSignedInRatherThanAnUnauthorizedCall()   // tokenSource returns null -> NotSignedInException, no request made
    @Test fun listingTasksAsksForCompletedHiddenAndDeleted()             // the three flags are all "true" in the query
    @Test fun listingTasksPassesUpdatedMinWhenGivenAndOmitsItWhenNull()
    @Test fun listingTasksFollowsEveryPage()                             // two pages, 3 items, one call per page, pageToken sent
    @Test fun listingTasksAsksForAHundredAtATime()                       // maxResults=100
    @Test fun aPatchIsAPatchAndNotAPut()                                 // method == HttpMethod.Patch
    @Test fun aPatchBodyOmitsTheFieldsItIsNotChanging()                  // no "parent", no "position", no nulls
    @Test fun movingToAnotherListSendsDestinationTasklist()
    @Test fun movingToTheTopLevelOmitsParent()
    @Test fun aFailureBecomesASyncHttpExceptionCarryingItsStatus()       // 403 -> SyncHttpException(403, ...)
    @Test fun anUnknownFieldInGooglesReplyIsIgnored()                    // {"items":[{"id":"1","somethingNew":true}]}
}
```

- [ ] **Step 3: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.sync.KtorGoogleTasksApiTest"`
Expected: FAIL — the api does not exist.

- [ ] **Step 4: Implement the interface and the Ktor client.**

Base URL `https://tasks.googleapis.com/tasks/v1`. `bearer()` is read per request; a null one throws `NotSignedInException` before any call. A non-2xx response becomes `SyncHttpException`. `HttpClientFactory` lives in `platform/` so `data/` never names an engine.

- [ ] **Step 5: Run them and watch them pass, then the whole unit suite.**

Run: as Step 3, then `gradlew.bat testDebugUnitTest`.
Expected: PASS. `DataLayerIsPlatformFreeTest` must stay green — if `KtorGoogleTasksApi` has pulled in anything `android.*`, the engine has leaked into `data/`.

- [ ] **Step 6: Commit.**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts app/src/main/java/cz/olda/tasks app/src/test/java/cz/olda/tasks/data/sync
git commit -m "feat: the Google Tasks calls we need, over Ktor"
```

---

### Task 8: The engine, part one: lists

Lists line up before any task can be placed. This task introduces `SyncEngine` and the fake api every later task tests against.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/sync/SyncOutcome.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/sync/SyncEngine.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/ListDao.kt`
- Create: `app/src/test/java/cz/olda/tasks/data/sync/FakeGoogleTasksApi.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/sync/SyncEngineListsTest.kt`

**Interfaces:**
- Consumes: `GoogleTasksApi` (Task 7), `SettingsRepository` strings (Task 2).
- Produces:
  - `data class SyncOutcome(val pushed: Int = 0, val pulled: Int = 0, val deletedHere: Int = 0, val deletedThere: Int = 0, val listsCreated: Int = 0, val error: String? = null)` with `companion object { val NOTHING = SyncOutcome() }`.
  - `class SyncEngine(api: GoogleTasksApi, taskDao: TaskDao, listDao: ListDao, taskRepository: TaskRepository, settings: SettingsRepository, clock: Clock)` with `suspend fun runOnce(): SyncOutcome`. It takes both the DAOs and the repository on purpose: the DAOs for the bulk sync columns, and `TaskRepository.setDone` because that is the one door a completion may come through (Task 10).
  - `ListDao.setSyncState(id: Long, googleListId: String?, shadow: String?)`, `ListDao.clearAllSyncState()` (`UPDATE lists SET googleListId = NULL, syncShadow = NULL`), and `ListDao.withGoogleListId(googleListId: String): ListEntity?`.
  - `class FakeGoogleTasksApi : GoogleTasksApi` in `app/src/test/` — in-memory lists and tasks, a settable clock-ish `updated` stamp, a request log, and a `failNextWith: Exception?` hook that Task 11 uses.

- [ ] **Step 1: Write `FakeGoogleTasksApi`.**

Backed by two `MutableMap`s. `insertTask` mints an id, stamps `updated`, and records the call; `moveTask` changes `parent` and, with `destinationTaskListId`, moves the task between lists **keeping its id**; `listTasks` honours `updatedMin` and always returns deleted and hidden tasks, because the real one is always asked to.

- [ ] **Step 2: Write the failing tests.**

In `SyncEngineListsTest.kt`, against an in-memory Room database as `TaskRepositoryTest` opens one:

```kotlin
@Test fun aLocalListWithNoGoogleIdIsCreatedInGoogle()
@Test fun theInboxAdoptsGooglesDefaultListAndStoresItsRealIdNotTheAlias()  // not "@default"
@Test fun aGoogleListWeHaveNeverSeenBecomesALocalList()                    // next preset colour, no group
@Test fun aListRenamedHereIsRenamedInGoogle()
@Test fun aListRenamedInGoogleIsRenamedHere()
@Test fun aListDeletedHereIsDeletedInGoogle()
@Test fun aGoogleListThatVanishesLeavesTheLocalListAndItsTasksAlone()      // googleListId cleared, tasks intact
@Test fun theVanishedListIsCreatedAgainOnTheNextRun()
@Test fun theInboxIsNeverDeletedOnEitherSide()
@Test fun aSecondRunWithNothingChangedSendsNoWrites()                      // the fake's request log holds no writes
```

The last one is the quiet guard against the shadow being wrong: if a no-op run writes anything, something does not round-trip.

- [ ] **Step 3: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.sync.SyncEngineListsTest`
Expected: FAIL — `SyncEngine` does not exist. **Back up the database first.**

- [ ] **Step 4: Implement the list pass.**

`runOnce` starts with it. Resolve `@default` by calling `listTaskLists()` and matching the id the Inbox stores, or on the first run by `tasklists.get("@default")` — store the id that comes back. A list's shadow holds its title, so a rename is told apart from a list never seen.

- [ ] **Step 5: Run them and watch them pass, then the whole unit suite.**

Run: as Step 3, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 6: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/test app/src/androidTest
git commit -m "feat: sync lines up the lists before the tasks"
```

---

### Task 9: The engine, part two: pulling tasks down

New tasks arriving, and changed ones resolved field by field against their shadow.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/sync/SyncEngine.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/sync/SyncEnginePullTest.kt`

**Interfaces:**
- Consumes: `merge`, `diff`, `encodeShadow`, `decodeShadow` (Task 5); `applyTo`, `syncedFieldsOf` (Task 4); `TaskDao.setSyncState` (Task 6).
- Produces:
  - `TaskDao.withGoogleId(googleId: String): TaskEntity?`
  - `TaskDao.dirtyIn(listId: Long): List<TaskEntity>` — live rows of a list whose shadow is null or whose five fields differ from it. The SQL cannot do the comparison, so the query returns the list's live rows and the engine filters; name it `liveIn(listId: Long)` instead and keep the filtering in Kotlin where it is tested.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun anUnknownGoogleTaskArrivesAsANewLocalTask()
@Test fun aNewTaskGetsItsNormalisedColumnsSoSearchFindsIt()
@Test fun aTitleChangedOnlyInGoogleIsWrittenHere()
@Test fun aTitleChangedOnlyHereIsNotOverwritten()
@Test fun aDueDateFromGoogleLandsOnTheRightDayInPrague()        // 2026-12-24 stays the 24th
@Test fun theTimeOfDayComesDownOutOfTheNotesLine()
@Test fun aTaskGooglesDeletedIsSoftDeletedHereSoUndoStillWorks()
@Test fun aHiddenTaskIsNotTreatedAsDeleted()                    // hidden = true, deleted absent -> still here, done
@Test fun aDeleteFromGoogleForATaskHeHasRestoredIsIgnored()
@Test fun theHighWaterMarkMovesToTheLatestUpdatedSeen()
@Test fun theNextRunAsksOnlyForWhatChangedSinceTheMarkLessAMinute()

/** Review Focus 2, end to end through the engine. */
@Test fun raisingAPriorityHereDoesNotUndoATickMadeInGmail() {
    // shadow agrees; Google ticks the task; locally only `priority` changes and bumps updatedAt
    // -> after the run the task is done AND its priority is the new one
}
@Test fun aLocalOnlyFieldChangingSendsNothingToGoogle()          // the fake's log holds no writes
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.sync.SyncEnginePullTest`
Expected: FAIL. **Back up the database first.**

- [ ] **Step 3: Implement the pull pass.**

Per task: look up by `googleId`; absent → insert; present → `merge(local, remote, shadow, localIsNewer)` where `localIsNewer` compares the row's `updatedAt` against the remote `updated` parsed to millis. Write the merged fields with `applyTo`, then `setSyncState` with the new shadow. `deleted` is obeyed only when the local row is still deleted or untouched.

- [ ] **Step 4: Run them and watch them pass, then the whole unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/androidTest
git commit -m "feat: sync pulls Google's changes down, field by field"
```

---

### Task 10: The engine, part three: completions, repeats and subtasks

The pull cases that can duplicate a task. Review Focus 1 lives here.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/sync/SyncEngine.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/sync/SyncEngineRepeatsTest.kt`

**Interfaces:**
- Consumes: `TaskRepository.setDone` and `occurrenceRolledFrom` (Task 6).
- Produces: no new public names; the pull pass gains a completion branch and a parent-resolution pass.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun aTickInGmailMarksTheTaskDoneHere()
@Test fun aTickInGmailOnARepeatCreatesItsNextOccurrence()
@Test fun theNewOccurrenceIsPushedUpInTheSameRun()                 // it has a googleId afterwards

/** Review Focus 1. The one-minute overlap replays the completion on the very next run. */
@Test fun thatTickArrivingTwiceStillCreatesOneOccurrence() {
    // run once, then run again with the same remote state and an unchanged mark
    // -> exactly one open "Běh" exists
}
@Test fun untickingInGmailTakesTheOccurrenceBackAgain()
@Test fun aCompletionGoesThroughTheRepositoryAndNotStraightToTheDao()  // a non-repeating task is simply done

@Test fun aSubtaskFindsItsParentEvenWhenItArrivesFirst()
@Test fun aSubtaskWhoseParentIsNotInTheBatchStaysTopLevelRatherThanVanishing()
@Test fun aTaskMovedToAnotherListInGmailKeepsItsTagsAndPriority()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.sync.SyncEngineRepeatsTest`
Expected: FAIL. **Back up the database first.**

- [ ] **Step 3: Implement the completion and parent branches.**

A `done` field Google wins is applied by calling `taskRepository.setDone(id, true)` rather than writing the column, so Phase 3's roll happens. Idempotency comes free from Task 6. Parents are resolved after the whole batch is applied, mapping `parent` → local id through `withGoogleId`.

- [ ] **Step 4: Run them and watch them pass, then the whole unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/androidTest
git commit -m "feat: a tick in Gmail rolls a repeat, exactly once"
```

---

### Task 11: The engine, part four: pushing up

Inserts, patches, moves and deletes, in an order that cannot orphan a subtask, and a run that survives dying halfway. Review Focus 3 lives here.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/sync/SyncEngine.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/sync/SyncEnginePushTest.kt`

**Interfaces:**
- Consumes: everything above; `FakeGoogleTasksApi.failNextWith` (Task 8).
- Produces: no new public names.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun aNewLocalTaskIsInsertedAndRemembersItsGoogleId()
@Test fun anEditedTaskIsPatchedAndNotReinserted()
@Test fun aNewSubtaskIsInsertedThenMovedUnderItsParent()
@Test fun aParentIsPushedBeforeItsChildren()
@Test fun aTaskMovedToAnotherListKeepsItsGoogleId()                  // move with destinationTasklist, no delete+insert
@Test fun deletingAListMovesItsTasksToTheDefaultListFirst()
@Test fun aSoftDeletedTaskIsDeletedInGoogle()
@Test fun aTaskWithNoGoogleIdAndADeletedAtIsNeverSentAtAll()
@Test fun theWholeOfHisDatabaseGoesUpOnTheFirstRun()                 // 31-ish rows, 1 insert each, no patches

/** Review Focus 3. The phone's network will do this regularly. */
@Test fun aRunThatDiesPartwayKeepsWhatItFinishedAndResumesNextTime() {
    // fail the fake on the third insert -> the two that succeeded have shadows and ids,
    // the rest have neither, and a second run inserts exactly the remainder
}
@Test fun aRunThatDiesLeavesNoShadowClaimingAnAgreementThatNeverHappened()
@Test fun aFailedRunReportsItsErrorInTheOutcome()
@Test fun beingSignedOutIsNotAnErrorAndWritesNothing()               // NotSignedInException -> SyncOutcome.NOTHING
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.sync.SyncEnginePushTest`
Expected: FAIL. **Back up the database first.**

- [ ] **Step 3: Implement the push pass.**

Order: deletes, then inserts of parents, then inserts of children with their `move`, then patches, then list moves. **The shadow is written only after the call it describes has returned**, which is the whole of Review Focus 3. Each row is its own unit of work; an exception from one does not abandon the rows already done.

- [ ] **Step 4: Run them and watch them pass, then the whole unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/androidTest
git commit -m "feat: sync pushes local changes up, parents before children"
```

---

### Task 12: When it runs

WorkManager, the three background triggers, and the wiring in `AppContainer`. After this task the app syncs by itself.

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`
- Create: `app/src/main/java/cz/olda/tasks/platform/SyncWorker.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/SyncScheduling.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/SyncTrigger.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`, `ListDao.kt` (a change flow each)
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Modify: `app/src/main/java/cz/olda/tasks/MainActivity.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/platform/SyncTriggerTest.kt`

**Interfaces:**
- Consumes: `SyncEngine` (Tasks 8–11).
- Produces:
  - `TaskDao.observeLastChange(): Flow<Long?>` — `@Query("SELECT MAX(updatedAt) FROM tasks")`; re-emits on any write to the table, as Phase 3's `observeReminderInputs` does. The same on `ListDao`.
  - `class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker` — reads `AppContainer` off the `Application`, calls `runOnce()`, writes `SYNC_LAST_RUN_AT` and `SYNC_LAST_ERROR`, returns `success()` or `retry()`.
  - `object SyncScheduling` with `fun enqueueNow(context: Context)`, `fun enqueueAfterEdit(context: Context)` (60-second initial delay, `ExistingWorkPolicy.REPLACE`), `fun ensurePeriodic(context: Context)` (one hour, `ExistingPeriodicWorkPolicy.KEEP`, `NetworkType.CONNECTED`), and `fun cancelAll(context: Context)`.
  - `class SyncTrigger(scope: CoroutineScope, taskDao: TaskDao, listDao: ListDao, onChange: () -> Unit)` with `fun start()` — collects both change flows, drops the first emission, and calls `onChange`.
  - `AppContainer.syncEngine`, `AppContainer.syncTrigger`.

- [ ] **Step 1: Add WorkManager.**

`libs.versions.toml` and `app/build.gradle.kts`: `androidx.work:work-runtime-ktx`.

- [ ] **Step 2: Write the failing trigger test.**

```kotlin
@Test fun writingATaskAsksForASync()
@Test fun writingAListAsksForASync()
@Test fun theFirstEmissionIsNotAChange()       // start() alone must not enqueue; Phase 3's lesson about spending the alarm allowance on keystrokes
@Test fun severalWritesInABurstAskOnceEach()   // the debounce is WorkManager's REPLACE, not the trigger's job
```
Collecting a Room flow needs the wait helper from Phase 3's `ReminderSyncTest` — a Room flow emits on Room's own executor, so `StandardTestDispatcher` plus `runCurrent` sees nothing.

- [ ] **Step 3: Run it and watch it fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.SyncTriggerTest`
Expected: FAIL. **Back up the database first.**

- [ ] **Step 4: Implement the worker, the scheduling and the trigger.**

`MainActivity` calls `SyncScheduling.enqueueNow` and `ensurePeriodic` in `onCreate`; `TasksApplication` starts the `SyncTrigger`, pointing it at `enqueueAfterEdit`, in the same `appScope` Phase 3 uses for `ReminderSync`.

- [ ] **Step 5: Run it and watch it pass, then the whole unit suite.**

Run: as Step 3, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 6: Commit.**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts app/src/main/java/cz/olda/tasks app/src/androidTest
git commit -m "feat: sync runs on open, a minute after an edit, and hourly"
```

---

### Task 13: Settings, and the account guard

The Google section, and the reset that stops one wrong tap in the account picker from duplicating everything. Review Focus 5 lives here. The temporary button from Task 1 goes.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`, `ListDao.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/sync/SyncReset.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/sync/SyncResetTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/settings/SettingsScreenTest.kt` (new cases)

**Interfaces:**
- Consumes: `GoogleAuth` (Task 1), `SettingsRepository` strings (Task 2).
- Produces:
  - `TaskDao.clearAllSyncState()` — `@Query("UPDATE tasks SET googleId = NULL, syncShadow = NULL")`.
  - `class SyncReset(taskDao: TaskDao, listDao: ListDao, settings: SettingsRepository)` with `suspend fun forAccount(address: String?)` — when `address` differs from the stored `SYNC_ACCOUNT`, clears every `googleId`, `googleListId` and shadow and drops every mark, then stores the new address. One `@Transaction` so it cannot half-happen.
  - `SettingsState` gains `googleAccount: String?`, `lastSyncedAt: Long?`, `lastSyncError: String?`, `taskCount: Int`, `listCount: Int`.

- [ ] **Step 1: Write the failing reset test.**

```kotlin
/** Review Focus 5. */
@Test fun signingInAsADifferentAccountForgetsEveryGoogleId()
@Test fun signingInAsTheSameAccountKeepsEverything()
@Test fun theFirstSignInAdoptsWhateverAccountHeChose()
@Test fun aResetDropsTheHighWaterMarksToo()
@Test fun signingOutKeepsTheStateSoSigningBackInResumes()
```

- [ ] **Step 2: Run it and watch it fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.sync.SyncResetTest`
Expected: FAIL. **Back up the database first.**

- [ ] **Step 3: Implement `SyncReset` and call it from the sign-in path.**

`SettingsViewModel.signIn` runs `authorize()`, and on `Token` calls `syncReset.forAccount(address)` **before** `SyncScheduling.enqueueNow`.

- [ ] **Step 4: Write the failing Settings tests.**

```kotlin
@Test fun signedOutTheSectionOffersSignIn()
@Test fun signedInItNamesTheAccountAndOffersSignOut()
@Test fun itSaysWhenTheLastSyncWas()
@Test fun itCountsHisTasksAndLists()
@Test fun aFailedRunShowsALineAndASuccessfulOneDoesNot()
@Test fun theTemporaryProveItButtonIsGone()
```
These type into nothing, so they avoid the IME flake Phase 2 recorded.

- [ ] **Step 5: Run them and watch them fail, implement the section, run them again.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.settings.SettingsScreenTest`
The section sits above the existing colour section, laid out as the spec sketches. Delete Task 1's button and its string.
Expected: FAIL, then PASS.

- [ ] **Step 6: Run the whole unit suite.**

Run: `gradlew.bat testDebugUnitTest`
Expected: PASS.

- [ ] **Step 7: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks app/src/main/res/values/strings.xml app/src/androidTest
git commit -m "feat: the Google section in Settings, and a guard against the wrong account"
```

---

### Task 14: Pull to refresh

The one trigger he can see.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/upcoming/UpcomingScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/inbox/InboxScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/lists/ListDetailScreen.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/components/SyncRefreshBox.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/SyncRefreshBoxTest.kt`

**Interfaces:**
- Consumes: `SyncScheduling.enqueueNow` (Task 12).
- Produces: `@Composable fun SyncRefreshBox(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit)` — one wrapper, so four screens gain the gesture without four copies of the plumbing.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun pullingDownAsksForASync()
@Test fun itSpinsWhileARunIsInFlight()
@Test fun itStopsSpinningWhenTheRunEnds()
@Test fun itStillShowsItsContentWhileRefreshing()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.components.SyncRefreshBoxTest`
Expected: FAIL. **Back up the database first.**

- [ ] **Step 3: Implement it and wrap the four screens.**

Material 3's `PullToRefreshBox`. `refreshing` comes from WorkManager's `getWorkInfosForUniqueWorkLiveData` for the `sync-now` name, collected as state. Respect Android's "Remove animations" setting as the rest of the app does.

- [ ] **Step 4: Run them and the four screens' existing test classes.**

Run: as Step 2, then each of `TodayScreenTest`, `UpcomingScreenTest`, `InboxScreenTest`, `ListDetailScreenTest`.
Expected: PASS. A wrapper around a scrolling list is exactly the kind of change that breaks a scroll assertion, which is why all four run here.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui app/src/androidTest
git commit -m "feat: pull to refresh syncs, on all four task screens"
```

---

### Task 15: On the phone

The whole suite, then the first real run against his account, then the week. This is the task that decides whether the phase is done.

**Files:**
- Modify: `docs/design.md` (the Phase 4 roadmap row, and a "Built on 29 November" note under Google Tasks sync)
- Modify: `app/build.gradle.kts` (`versionCode = 4`, `versionName = "0.4"`)

- [ ] **Step 1: Run everything.**

Run: `gradlew.bat testDebugUnitTest`, then a full `gradlew.bat connectedDebugAndroidTest`.
**Back up the database first and restore it afterwards.** Wake the phone, and check he is not holding it — a failure count that changes between runs is the phone, not the code.
Expected: PASS, with the counts above Phase 3's 192 and 382.

- [ ] **Step 2: Bump the version and install.**

`versionCode = 4`, `versionName = "0.4"`, following the comment in `app/build.gradle.kts` that explains one per phase reaching the phone. Then `gradlew.bat installDebug`.

- [ ] **Step 3: Back up his database, separately and deliberately.**

Not the test backup — a kept copy, because the next step is irreversible. `adb exec-out` the three files, check the sizes are tens of kilobytes, and keep them outside the repository.

- [ ] **Step 4: The first run.**

He signs in: **Settings → Google → Sign in**, his account, **Advanced → Go to Tasks (unsafe)**, **Allow**. The run starts by itself.
Then check, together:
- Gmail's Tasks panel shows his lists and all 31 tasks.
- Google Calendar shows the dated ones on the right days — **especially one dated 24 December**, which is the day-shift trap.
- A timed task's notes begin with its `⏰ HH:MM` line.
- The one old Google task has arrived in his Inbox.
- Nothing appears twice anywhere.

- [ ] **Step 5: Check the round trip by hand, both ways.**

In Gmail: tick a task → it goes done on the phone. Tick a repeating one → the next occurrence appears on the phone. Untick it → the occurrence goes away again. Edit a `⏰` line to a new time → the phone's reminder moves. Add a task → it arrives on the phone. Delete one → it goes on the phone.
On the phone: add, retitle, re-date, tick and delete a task; each reaches Gmail within about a minute.

- [ ] **Step 6: Measure whether the hourly run fires overnight.**

Leave the app closed overnight. In the morning, `adb shell dumpsys jobscheduler | grep -A5 cz.olda.tasks` and the `sync.lastRunAt` the Settings line shows. Record the answer in `docs/design.md` whatever it is — the spec already says "it mostly does not, and app-open plus pull-to-refresh cover it" is acceptable, and Phase 3's ColorOS findings say to expect it.

- [ ] **Step 7: The week.**

Daily use with sync on. What is being watched for: a task that exists twice, a task that vanished, a tick that did not travel, a reminder that moved on its own, and the task count in Settings drifting away from Google's. Anything found gets a failing test first, in the task that owns the code.

- [ ] **Step 8: Write it down and commit.**

Update the Phase 4 roadmap row's "Done when", and add a "**Built on 29 November (Phase 4).** The decisions Olda made that day:" block under "Google Tasks sync" in `docs/design.md`, in the shape Phase 3 used — his four decisions, what the hourly run actually does on his phone, and anything the week turned up.

```bash
git add docs/design.md app/build.gradle.kts
git commit -m "docs: phase 4 syncs with Google Tasks, version 0.4"
```

---

## Self-review notes

**Spec coverage.** Walked the spec section by section. Signing in → Task 1. The Cloud steps → Task 1's preamble, Olda's own hands. What maps to what → Task 4. The `⏰` line → Task 3. The shadow and per-field resolution → Task 5, exercised through the engine in Task 9. The first run → Tasks 11 and 15. Completions and repeats → Tasks 6 and 10. Moving between lists → Tasks 10 (down) and 11 (up). Restore after a pushed delete → Task 6. Signing out and the wrong account → Task 13. Google's limits → Tasks 3 and 4. Lists and the asymmetric vanish → Task 8. When it runs → Task 12. Settings → Task 13. The database → Task 2. Strings → Tasks 1, 13 and 14. Pull-to-refresh → Task 14. No section is unclaimed.

**Two things the spec leaves open that this plan pins.** `TaskDao.dirtyIn` is named `liveIn` and the five-field comparison stays in Kotlin, because SQL cannot compare a row against its own JSON shadow and an untested SQL expression is the wrong place for the phase's central decision. And `composeNotes` escapes his own `⏰` line when the task has no time, which the spec did not foresee — without it the round-trip property fails on notes that happen to start with a time line.

**Order.** Tasks 3, 4 and 5 are pure and need no phone; 2 and 6 are device-tested but need no network; 7 is tested with `MockEngine` on the PC; only 1 and 15 need his Google account. So the phase can be built almost entirely without the phone, which is what the Phase 2 and 3 notes say to aim for.

**Proportion.** Spec 638 lines, plan about 780. Code blocks are test names and assertions, with signatures in the Interfaces blocks; the only prescribed bodies are the two regexes and the `due` parse, which the tests do not determine.

**Known risk the plan cannot remove.** Task 1 may discover that `AuthorizationClient` needs a client ID in the code after all, which adds `BuildConfig` plumbing to Task 1 and nothing else. The task is written to handle either answer and to record which one was true.
