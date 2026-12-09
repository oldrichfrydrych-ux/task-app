# Focus timer and time tracking — implementation plan (Phase 5)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development
> (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use
> checkbox (`- [ ]`) syntax for tracking.

**Goal:** Olda can start a timer on one task, the phone goes quiet, and the time he actually works
is recorded against that task and visible against what he planned.

**Architecture:** The running timer is a row in a new `focus_session` table with no end time —
nothing is held in a service, so a killed process loses nothing. All arithmetic over a session is
pure Kotlin in `data/focus/`; the foreground service, the notification, the Do Not Disturb switch and
the alarms are thin Android-only files in `platform/` that read and write through one repository. A
Pomodoro round's length is a bell, not a cut: the alarm rings and the session keeps running until
Olda acknowledges.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, Room, one `app` module, `java.time`. No new
library.

**Spec:** `docs/superpowers/specs/2026-12-09-focus-timer-design.md` (approved by Olda on
9 December 2026). The project spec it serves is `docs/design.md`, Phase 5.

## Global Constraints

- Package `cz.olda.tasks`, minSdk 29, Gradle Kotlin DSL, one `app` module.
- **No `android.*` imports and no `Context` in `data/`.** `DataLayerIsPlatformFreeTest` enforces it;
  a failure there is the plan being violated, not a test to relax.
- Code identifiers in English. Every user-facing string in `res/values/strings.xml` — nothing
  user-visible written inline in Kotlin.
- No new library and no new permission beyond the two the design names: a foreground-service
  permission and `ACCESS_NOTIFICATION_POLICY`.
- No dynamic colour. Colours come from the app's theme; the overrun shade is the palette's "now
  line" (`#C63F22` light, `#FF8E70` dark).
- Touch targets at least 44 dp.
- Unit tests: `gradlew.bat testDebugUnitTest`.
- **Device tests: `adb shell am instrument -w -e class <FullClassName>
  cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner`, after
  `gradlew.bat assembleDebug assembleDebugAndroidTest` and `adb install -r` of both APKs.**
  Never `gradlew connectedDebugAndroidTest`: it uninstalls the app and takes Olda's real tasks with
  it. `am instrument` exits 0 even when tests fail, so read the run's own tail (`OK (N tests)` or
  `FAILURES!!!`), never the exit code. Wake the phone first (`adb shell input keyevent
  KEYCODE_WAKEUP`).
- One phone: never two device runs at once.
- Commit at the end of each task with a clear message, then push.

## Review Focus

Five things the design implies that no task's own tests would otherwise exercise. Each has its test
placed in the task that owns the code.

1. **The phone's clock jumps backwards mid-session** (an NTP correction, or Olda changing the time).
   `now - startedAt` goes negative and a negative elapsed time would render as nonsense and could
   drive the ring below zero. Expected: elapsed never goes below zero. *Test in Task 1.*
2. **A session that crosses midnight.** The statistics group focus time by day; a session from 23:40
   to 00:20 has to land somewhere stated rather than somewhere accidental. Expected: it counts on the
   day it **started**, and `dayOf` from the statistics package does the deciding, not millisecond
   division. *Test in Task 8.*
3. **Do Not Disturb changes underneath the app** — his own schedule turns it on or off while a
   session runs. Expected: the app never fights it and never claims the quiet is on when it is not;
   on stop it restores only what it set itself. *Test in Task 6.*
4. **The task's planned length changes while a session runs**, or it never had one. Expected: no
   divide by zero, no crash, and a ring with no denominator draws the bare track. *Test in Task 3.*
5. **Two taps on Start in quick succession.** Expected: one row, not two; the second attempt is
   refused rather than opening a second session. *Test in Task 2.*

---

## File Structure

**New, pure (no Android imports):**

- `data/entity/FocusSessionEntity.kt` — the Room entity and the `FocusMode` values.
- `data/dao/FocusSessionDao.kt` — every query over `focus_session`.
- `data/focus/FocusClock.kt` — elapsed, remaining, ring fraction, forgotten. The tested heart.
- `data/focus/FocusRun.kt` — the run's state between sessions (rounds done, break end) and what comes
  next after a bell.
- `data/focus/BellBooking.kt` — the interface the repository books a bell through, mirroring
  `platform/AlarmBooking.kt`.
- `data/focus/QuietRestore.kt` — the pure rule for when the previous Do Not Disturb filter goes back.
- `data/FocusRepository.kt` — the only file that touches the DAO and the settings table.

**New, Android-only:**

- `platform/FocusService.kt` — the foreground service. Holds nothing.
- `platform/FocusNotifications.kt` — the three channels, the ongoing notification, the bell.
- `platform/FocusAlarms.kt` — `BellBooking` with `AlarmManager`.
- `platform/FocusBellReceiver.kt` — what the alarm wakes.
- `platform/FocusBootReceiver.kt` — books the bell again after a restart, since a reboot takes both
  the service and the alarm with it.
- `platform/QuietMode.kt` — reads his Do Not Disturb policy, sets and restores the filter level.

**New UI:**

- `ui/focus/FocusScreen.kt` — the screen, with a `FocusContent` that takes state and draws it, so it
  is testable without a database (the pattern `StatsContent` already uses).
- `ui/focus/FocusRing.kt` — the ring and its four faces.
- `ui/focus/FocusViewModel.kt`
- `ui/focus/RunningChip.kt` — the chip Today shows.
- `ui/focus/PastSessions.kt` — the list and the by-hand editor.

**Modified:**

- `data/AppDatabase.kt` (entity, DAO, `SCHEMA_VERSION` 7), `data/Migrations.kt` (`MIGRATION_6_7`).
- `AndroidManifest.xml` (two permissions, the service, the receiver).
- `ui/Destination.kt`, `ui/AppShell.kt`, `ui/nav/AppNavHost.kt` (the fifth tab and its route).
- `ui/sound/Cue.kt`, `platform/SoundPoolCues.kt`, `res/raw/` (the start sound).
- Today's screen (the chip), task detail (the button and the total), Settings (lengths, quiet row).
- `data/stats/` and `ui/stats/StatsPanels.kt` (the Focus panel).
- `AppContainer.kt` (wiring), `res/values/strings.xml`.

---

## Task 1: The table and the arithmetic

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/entity/FocusSessionEntity.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/dao/FocusSessionDao.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/focus/FocusClock.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/AppDatabase.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/Migrations.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/focus/FocusClockTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/FocusMigrationTest.kt`

**Interfaces:**
- Produces: `FocusSessionEntity(id: Long = 0, taskId: Long?, startedAt: Long, endedAt: Long?,
  pausedAt: Long?, pausedMillis: Long = 0, mode: String, plannedMillis: Long?)`, table
  `focus_session`, FK to `tasks(id)` `ON DELETE SET NULL`, indices on `startedAt`, `taskId`,
  `endedAt`. `object FocusMode { const val POMODORO = "POMODORO"; const val STOPWATCH =
  "STOPWATCH" }` — strings, not an enum, the way `GoalEntity.period` is, so one spelling travels.
- Produces: `FocusSessionDao` with `observeRunning(): Flow<FocusSessionEntity?>`,
  `insert(session): Long`, `update(session)`, `delete(session)`,
  `observeBetween(fromMillis: Long, toMillis: Long): Flow<List<FocusSessionEntity>>`,
  `observeForTask(taskId: Long): Flow<List<FocusSessionEntity>>`,
  `closedMillisForTask(taskId: Long): Long`, `countRunning(): Int`.
- Produces: `elapsedMillis(session: FocusSessionEntity, now: Long): Long`,
  `remainingMillis(session, now): Long?`,
  `ringFraction(session, priorMillis: Long, plannedMillis: Long?, now: Long): RingState`,
  `isForgotten(session, now): Boolean`, and
  `data class RingState(val fraction: Float, val overPlan: Boolean, val overMillis: Long)`.
  `fraction` is 0f..1f; `overPlan` is what turns the ring to the overrun colour. `plannedMillis`
  **is a parameter and not read off the session**, because the two modes get it from different
  places: a Pomodoro's is the round length on its own row, a stopwatch's is the task's
  `durationMinutes`. Null means there is no plan to draw against: `fraction` 0f, `overPlan` false,
  the bare track.
- Produces: `AppDatabase.SCHEMA_VERSION = 7`.

- [ ] **Step 1: Write the failing tests for the arithmetic**

In `FocusClockTest.kt`, with a fixed `now` and sessions built by a local helper:

```kotlin
@Test fun elapsedIsTheWholeSittingWhenNothingWasPaused()
@Test fun elapsedLeavesOutTimeAlreadyPaused()
@Test fun elapsedLeavesOutAPauseThatIsStillOpen()
@Test fun elapsedNeverGoesBelowZeroWhenTheClockJumpsBackwards()   // Review Focus 1
@Test fun remainingIsNullForAStopwatch()
@Test fun remainingReachesZeroAndDoesNotGoNegative()
@Test fun theRingCountsTheTasksEarlierSittingsAndThisOne()
@Test fun theRingIsFullAndOverPlanPastThePlannedLength()
@Test fun theRingIsABareTrackForATaskWithNoPlannedLength()
@Test fun aSessionIsForgottenPastEightHoursOfElapsedTime()
@Test fun aLongPauseDoesNotMakeASessionForgotten()
```

The last two are the whole point of counting elapsed rather than wall clock: a session paused for a
day has barely any elapsed time and is not forgotten.

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat testDebugUnitTest --tests 'cz.olda.tasks.data.focus.FocusClockTest'`
Expected: FAIL — unresolved reference to `elapsedMillis`, `RingState` and the rest.

- [ ] **Step 3: Write the entity, the DAO and `FocusClock.kt`**

KDoc on the entity says what `endedAt == null` means and why `plannedMillis` is stored per row. The
arithmetic is the formulas from the design; `elapsedMillis` ends in `.coerceAtLeast(0)`.

- [ ] **Step 4: Run the unit tests**

Run: `gradlew.bat testDebugUnitTest`
Expected: PASS, and `DataLayerIsPlatformFreeTest` still green — it is what catches an `android.*`
import slipping into `data/focus/`.

- [ ] **Step 5: Write the failing migration test**

In `FocusMigrationTest.kt`, using `MigrationTestHelper` the way the project's existing migration
tests do: create the database at 6, insert a list and a task, run `MIGRATION_6_7`, then assert the
task is still there, `focus_session` exists and accepts a row, and a row survives a round trip.

```kotlin
@Test fun theTasksSurviveTheMigrationToSeven()
@Test fun aFocusSessionCanBeWrittenAfterTheMigration()
```

- [ ] **Step 6: Run it to verify it fails**

Run the device command from Global Constraints with
`-e class cz.olda.tasks.data.FocusMigrationTest`.
Expected: FAILURES!!! — no migration to 7 exists.

- [ ] **Step 7: Add `MIGRATION_6_7` and bump the schema**

One `CREATE TABLE` plus three `CREATE INDEX`, written as SQL in the style of `MIGRATION_5_6`. Add the
entity to `@Database`, the DAO accessor, the migration to the builder, and set `SCHEMA_VERSION = 7`.
The backup's version gate reads that constant, so backups need no change — state that in the commit
rather than in code.

- [ ] **Step 8: Run both suites**

Run the unit suite and `FocusMigrationTest` on the phone.
Expected: unit PASS; device `OK (2 tests)`.

- [ ] **Step 9: Commit**

```bash
git add -A && git commit -m "feat: the focus_session table and the arithmetic over it"
```

---

## Task 2: The repository

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/focus/FocusRun.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/focus/BellBooking.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/FocusRepository.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt` (completing stops the session)
- Modify: `app/src/main/java/cz/olda/tasks/data/SettingsRepository.kt` (the run's keys)
- Test: `app/src/test/java/cz/olda/tasks/data/focus/FocusRunTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/FocusRepositoryTest.kt`

**Interfaces:**
- Consumes: everything Task 1 produced.
- Produces: `FocusRepository(dao: FocusSessionDao, settings: SettingsRepository, bells: BellBooking,
  clock: Clock)` with `observeState(): Flow<FocusState>`,
  `suspend fun start(taskId: Long?, mode: String, plannedMillis: Long?): Long`,
  `suspend fun pause()`, `suspend fun resume()`, `suspend fun acknowledge()`,
  `suspend fun stop()`, `suspend fun stopFor(taskId: Long)`,
  `suspend fun correct(id: Long, startedAt: Long, endedAt: Long, taskId: Long?)`,
  `suspend fun discard(id: Long)`.
- Produces: `data class FocusState(val session: FocusSessionEntity?, val breakEndsAt: Long?,
  val roundsDone: Int, val forgotten: Boolean)` — one value the screen and the chip both read.
- Produces: `interface BellBooking { fun book(atMillis: Long); fun cancel() }` in `data/focus/`, so
  the repository can book the bell without naming `AlarmManager`.
- Produces: settings keys `focusBreakEndsAt`, `focusRoundsDone`, `focusPreviousDndFilter`,
  `focusPomodoroMillis`, `focusShortBreakMillis`, `focusLongBreakMillis`, `focusRoundsPerSet`.
- Produces: `FocusRun.next(roundsDone: Int, roundsPerSet: Int): NextStep`, with
  `data class NextStep(val breakMillis: Long, val longBreak: Boolean, val roundsDoneAfter: Int)` —
  whether the next break is the short or the long one.

- [ ] **Step 1: Write the failing pure test**

`FocusRunTest.kt`: `next` gives the short break after rounds 1 to 3 and the long one after the
fourth, and the count starts again after a set.

- [ ] **Step 2: Run it to verify it fails**

Run: `gradlew.bat testDebugUnitTest --tests 'cz.olda.tasks.data.focus.FocusRunTest'`
Expected: FAIL — unresolved reference to `FocusRun`.

- [ ] **Step 3: Implement `FocusRun.next` in `data/focus/FocusRun.kt`**

- [ ] **Step 4: Run it to verify it passes**

Run: `gradlew.bat testDebugUnitTest --tests 'cz.olda.tasks.data.focus.FocusRunTest'`
Expected: PASS.

- [ ] **Step 5: Write the failing repository tests**

`FocusRepositoryTest.kt`, an in-memory Room database, the fake `BellBooking` recording what was
booked, and a `Clock` the test moves:

```kotlin
@Test fun startingWritesARunningSessionAndBooksTheBell()
@Test fun aSecondStartIsRefusedAndLeavesOneRow()            // Review Focus 5
@Test fun pausingCancelsTheBellAndResumingBooksItAgain()
@Test fun acknowledgingClosesTheSessionAtThatMomentAndStartsTheBreak()
@Test fun aSessionRunsPastItsPlannedLengthUntilAcknowledged()
@Test fun stoppingClosesTheSessionAndClearsTheRunsKeys()
@Test fun completingTheTaskStopsItsRunningSession()
@Test fun hardDeletingTheTaskKeepsTheSessionAndItsMinutes()
@Test fun aForgottenSessionIsReportedAndCountedNowhere()
@Test fun correctingASessionWritesTheTimesItWasGiven()
```

`aSessionRunsPastItsPlannedLengthUntilAcknowledged` is the bell-not-cut rule, and the one a reviewer
should look at first: nothing in the repository may close a row when the bell rings.

- [ ] **Step 6: Run them to verify they fail**

Device command with `-e class cz.olda.tasks.data.FocusRepositoryTest`.
Expected: FAILURES!!! — no `FocusRepository`.

- [ ] **Step 7: Implement `BellBooking`, `FocusRepository`, the settings keys and the completion hook**

`start` refuses when `countRunning() > 0`. `acknowledge` closes at `clock.millis()`, writes
`focusBreakEndsAt` and increments `focusRoundsDone`. The completion hook is one call to
`stopFor(taskId)` from wherever `TaskRepository` marks a task done, so every path — swipe, sheet,
detail, the reminder notification's button — goes through it.

- [ ] **Step 8: Run both suites**

Expected: unit PASS; `OK (10 tests)` for the repository class.

- [ ] **Step 9: Commit**

---

## Task 3: The screen and the ring

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/focus/FocusScreen.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/focus/FocusRing.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/focus/FocusViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/focus/FocusScreenTest.kt`

**Interfaces:**
- Consumes: `FocusState` and `RingState` from Tasks 1 and 2.
- Produces: `FocusContent(state: FocusState, ring: RingState, taskTitle: String?, listName: String?,
  listColor: Color?, quietOn: Boolean, onPause: () -> Unit, onResume: () -> Unit,
  onAcknowledge: () -> Unit, onStop: () -> Unit, onFix: (FocusFix) -> Unit, modifier: Modifier)` —
  state in, callbacks out, no ViewModel, so a test can draw any state.
- Produces: `enum class FocusFix { StopNow, TypeTheEnd, Discard }` — the three ways out of a
  forgotten session.
- Produces: `FocusStart(modes: List<String>, task: StartTask?, onStart: (String) -> Unit)`, the face
  the screen wears with nothing running: pick Pomodoro or the stopwatch, and start. The task comes
  from wherever the screen was opened; opened from the tab with no task it starts a session with
  none, which the table allows.
- Produces: test tags `focus-ring`, `focus-time`, `focus-task`, `focus-over-plan`, `focus-break`,
  `focus-quiet`, `focus-pause`, `focus-stop`, `focus-forgotten`, `focus-start-POMODORO`,
  `focus-start-STOPWATCH`.
- Produces: `FocusViewModel(repository: FocusRepository, tasks: TaskRepository)` exposing one
  `StateFlow` and a one-second tick that only the UI sees.

- [ ] **Step 1: Write the failing screen tests**

Mirroring `StatsScreenTest`'s shape — a `screen(...)` helper that calls `FocusContent` inside
`AppTheme`:

```kotlin
@Test fun aRunningPomodoroShowsItsTaskTheRemainingTimeAndTheRound()
@Test fun pastThePlannedLengthTheScreenSaysHowFarOverItIs()
@Test fun aStopwatchUnderThePlanSaysWhatThePlanWas()
@Test fun aTaskWithNoPlannedLengthDrawsTheBareTrack()        // Review Focus 4
@Test fun aBreakSaysWhatComesAfterIt()
@Test fun aForgottenSessionOffersTheThreeWaysOut()
@Test fun theScreenSaysWhenTheQuietIsOff()
@Test fun aSessionWithNoTaskDrawsNoListColour()
@Test fun withNothingRunningBothModesAreOfferedAndStartIsReported()
@Test fun openedFromTheTabWithNoTaskTheStartScreenStillWorks()
```

- [ ] **Step 2: Run them to verify they fail**

Device command with `-e class cz.olda.tasks.ui.focus.FocusScreenTest`.
Expected: FAILURES!!!

- [ ] **Step 3: Build the ring, the screen and the start face**

The ring is a `Canvas` drawing a track and a sweep; the overrun face is the full ring in the "now
line" colour with the over-plan label under the time. The layout is the chosen mockup
(https://claude.ai/artifact/RYcSZ9yKrfL6oeDvSzHsGB, artboards *B — Kruh*, *Stopky — v plánu*,
*Stopky — nad plánem*, *Pauza*): header, ring, task and list, round dots, two pill buttons.

- [ ] **Step 4: Run the screen tests**

Device command with `-e class cz.olda.tasks.ui.focus.FocusScreenTest`.
Expected: `OK (10 tests)`.

- [ ] **Step 5: Run the unit suite**

Run: `gradlew.bat testDebugUnitTest`
Expected: PASS — the ViewModel's tick must not have broken anything below the UI.

- [ ] **Step 6: Commit**

---

## Task 4: The tab, the route and the running chip

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/Destination.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/AppShell.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/nav/AppNavHost.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/focus/RunningChip.kt`
- Modify: Today's screen, where the week strip sits
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/focus/FocusTabTest.kt`

**Interfaces:**
- Consumes: `FocusViewModel` from Task 3.
- Produces: `Destination.Focus`, its route, and a tab in the strip with a timer icon.
- Produces: `RunningChip(elapsedText: String, taskTitle: String?, onClick: () -> Unit)`, test tag
  `focus-chip`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun theBottomBarHasFiveTabsAndTheFifthIsFocus()
@Test fun everyTabIsStillAtLeastFortyFourDpWideOnThisPhone()
@Test fun theChipOnTodayShowsTheRunningSessionAndOpensTheScreen()
@Test fun noChipIsDrawnWithNothingRunning()
```

The second is the width worry the design flags: it measures the real bar on the real phone with
`getUnclippedBoundsInRoot()` rather than trusting arithmetic.

- [ ] **Step 2: Run them to verify they fail**

Device command with `-e class cz.olda.tasks.ui.focus.FocusTabTest`.
Expected: FAILURES!!! — `Destination.Focus` does not exist.

- [ ] **Step 3: Add `Destination.Focus`, its route, the tab, the chip and the wiring in `AppContainer`**

- [ ] **Step 4: Run them to verify they pass**

Expected: `OK (4 tests)`.

- [ ] **Step 5: If the labels no longer fit, drop them at this width and say so in the commit**

A measured decision, not a guess: the bar already slims labels while scrolling, so the mechanism is
there. The fifth tab's own drawn gesture, which the motion spec asks for, is part of this task.

- [ ] **Step 6: Run the whole device suite once**

Adding a tab touches every screen's shell, so this is the task that can break tests far from itself.
Expected: no new failures against the run recorded for release 0.19 (930 tests, with the known
`ListsScreenTest.aNewListIsCreatedFromTheSheet` flake that passes on its own).

- [ ] **Step 7: Commit**

---

## Task 5: The service, the notification and the bell

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/platform/FocusService.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/FocusNotifications.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/FocusAlarms.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/FocusBellReceiver.kt`
- Create: `app/src/main/java/cz/olda/tasks/platform/FocusBootReceiver.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/platform/FocusServiceTest.kt`

**Interfaces:**
- Consumes: `FocusRepository`, `BellBooking` from Task 2.
- Produces: `FocusAlarms(context)` implementing `BellBooking` with `setExactAndAllowWhileIdle`, the
  way `ReminderScheduler` does.
- Produces: `FocusNotifications` with the ongoing notification carrying Pause and Stop actions, and
  the bell notification.
- Produces: `FocusBootReceiver`, on the `RECEIVE_BOOT_COMPLETED` the app already holds.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun theServiceStartsWithASessionAndStopsWithIt()
@Test fun theNotificationsPauseActionPausesTheSession()
@Test fun theNotificationsStopActionClosesTheSession()
@Test fun theBellLeavesTheSessionRunning()
@Test fun aSessionSurvivesTheServiceBeingStoppedByTheSystem()
@Test fun aSessionOpenAtRebootGetsItsBellBookedAgain()
```

Asserted through what they leave in the database, never through the notification's pixels.
`aSessionSurvivesTheServiceBeingStoppedByTheSystem` is the architecture's whole claim: stop the
service, the row is still open. The reboot one calls the boot receiver's `onReceive` directly with a
`BOOT_COMPLETED` intent.

**Why the reboot test exists.** The design promises a session survives the phone restarting, but a
reboot takes the service *and* the alarm with it: without this, the row would still be there and the
bell would never ring again. This is the one gap the plan's self-review found in its own task list.

- [ ] **Step 2: Run them to verify they fail**

Device command with `-e class cz.olda.tasks.platform.FocusServiceTest`.
Expected: FAILURES!!!

- [ ] **Step 3: Build the service, the notification, the alarm and the bell receiver, and declare the two permissions and the components**

The foreground-service type to declare is the builder's call: pick what this target SDK accepts for a
timer and write the reason in a manifest comment, the way the quick-settings tile's `exported` is
explained there.

- [ ] **Step 4: Build the boot receiver**

On boot: if a session is open, book its bell again from `startedAt + plannedMillis` and start the
service; if a break is open, book that bell; otherwise do nothing at all.

- [ ] **Step 5: Run the tests to verify they pass**

Expected: `OK (6 tests)`.

- [ ] **Step 6: Install on the phone and watch one real round**

Start a session, lock the phone, wait past the planned length, confirm the bell rings and the session
is still running. The one thing no test can tell you.

- [ ] **Step 7: Commit**

---

## Task 6: Quiet mode and the Settings rows

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/platform/QuietMode.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/focus/QuietRestore.kt`
- Modify: Settings' screen, `FocusService.kt`, `ui/focus/FocusScreen.kt`, `strings.xml`
- Test: `app/src/test/java/cz/olda/tasks/data/focus/QuietRestoreTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/settings/FocusSettingsTest.kt`

**Interfaces:**
- Consumes: the settings keys Task 2 produced.
- Produces: `QuietRestore.decide(stored: Int?, current: Int, hasRunning: Boolean,
  hasOpenBreak: Boolean): Int?` — the pure rule for what to put back and when, so the only tested
  part of this has no Android in it. Null means leave the phone alone.
- Produces: `QuietMode(context)` with `fun engage()`, `fun release()`, `fun granted(): Boolean`, and
  `fun allowedThrough(): QuietAllowances`, where
  `data class QuietAllowances(val alarms: Boolean, val starredCalls: Boolean,
  val repeatCallers: Boolean)` is read from his own policy for the screen's line.
- Produces: Settings rows for `focusPomodoroMillis`, `focusShortBreakMillis`,
  `focusLongBreakMillis` and `focusRoundsPerSet` — the adjustable lengths the design promises — in
  the style of the Settings screen's existing rows.

- [ ] **Step 1: Write the failing pure tests**

```kotlin
@Test fun nothingIsRestoredWhileASessionIsRunning()
@Test fun nothingIsRestoredDuringABreak()                    // the bug the design calls out
@Test fun theStoredFilterIsRestoredWhenNeitherIsOpen()
@Test fun nothingIsStoredOrRestoredWhenDoNotDisturbWasAlreadyOn()
@Test fun aFilterChangedByHandUnderTheAppIsLeftAlone()       // Review Focus 3
```

- [ ] **Step 2: Run them to verify they fail**

Run: `gradlew.bat testDebugUnitTest --tests 'cz.olda.tasks.data.focus.QuietRestoreTest'`
Expected: FAIL — no `QuietRestore`.

- [ ] **Step 3: Write `QuietRestore.decide`**

- [ ] **Step 4: Run them to verify they pass**

Expected: PASS.

- [ ] **Step 5: Write the failing Settings and screen tests**

```kotlin
@Test fun theQuietRowOffersTheAndroidSettingWhenThePermissionIsMissing()
@Test fun theFocusScreenSaysWhatStillGetsThrough()
@Test fun thePomodoroLengthsCanBeChangedAndAreRemembered()
@Test fun aRoundLengthOfZeroIsRefused()
```

- [ ] **Step 6: Run them to verify they fail**

Device command with `-e class cz.olda.tasks.ui.settings.FocusSettingsTest`.
Expected: FAILURES!!!

- [ ] **Step 7: Build `QuietMode`, the quiet row, the length rows and the screen's line**

`engage` sets `INTERRUPTION_FILTER_PRIORITY` and nothing else — it **never** writes his policy. The
screen's line is built from `allowedThrough()`, so it states his real configuration rather than a
promise the app cannot keep.

- [ ] **Step 8: Run them to verify they pass, then the unit suite**

Expected: `OK (4 tests)`; unit suite PASS.

- [ ] **Step 9: On the phone, grant the permission, run a session, confirm the quiet goes on and comes off**

Then revoke the permission and confirm the timer still works and the screen says the quiet is off.

- [ ] **Step 10: Commit**

---

## Task 7: The three sounds

**Files:**
- Modify: `app/build.gradle.kts` (the `generateSounds` task's list)
- Create: `app/src/main/res/raw/snd_focus_start.wav`, `snd_focus_end.wav`, `snd_break_end.wav`
  (generated, committed)
- Modify: `app/src/main/java/cz/olda/tasks/ui/sound/Cue.kt`,
  `app/src/main/java/cz/olda/tasks/platform/SoundPoolCues.kt`,
  `app/src/main/java/cz/olda/tasks/platform/FocusNotifications.kt`
- Test: `app/src/test/java/cz/olda/tasks/ui/sound/FocusCueTest.kt`

**Interfaces:**
- Produces: `Cue.FocusStart`, played through the existing `SoundCue` path so it obeys
  Settings → Sounds and the ringer.
- Produces: channels `focus_end_v1`, `break_end_v1` and `focus_silent_v1`, each created once with
  `setBypassDnd(true)` on the two that sound.

- [ ] **Step 1: Write the failing test for the cue decision**

```kotlin
@Test fun theFocusStartIsSilentWhenSoundsAreOff()
@Test fun theFocusStartIsSilentWhenThePhoneIsOnSilent()
```

- [ ] **Step 2: Run it to verify it fails**

Run: `gradlew.bat testDebugUnitTest --tests 'cz.olda.tasks.ui.sound.FocusCueTest'`
Expected: FAIL — no `Cue.FocusStart`.

- [ ] **Step 3: Add `Cue.FocusStart` and its sample, and run the test again**

Expected: PASS.

- [ ] **Step 4: Generate the three sounds and commit the WAVs**

Run: `gradlew.bat generateSounds`
Expected: three new files in `res/raw`, and `git status` showing exactly those three.

- [ ] **Step 5: Point the bells at their channels, and at the silent one when sounds are off**

Channel ids carry `_v1` and a comment saying a different tone later means `_v2`, because channel
settings are immutable once created — the rule `Notifications.kt` already documents for
`reminders_v3`.

- [ ] **Step 6: Run the unit suite and `FocusServiceTest`**

Expected: unit PASS; the service class still green, since its bells now go through the channels.

- [ ] **Step 7: Hear all three on the phone, including the focus end with the screen off**

- [ ] **Step 8: Commit**

---

## Task 8: Task detail and the statistics panel

**Files:**
- Modify: task detail's screen (a Focus button, the total, the running line)
- Modify: `app/src/main/java/cz/olda/tasks/data/stats/StatsSummary.kt`,
  `StatsRepository.kt`, `app/src/main/java/cz/olda/tasks/ui/stats/StatsPanels.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/FocusSessionDao.kt` (the statistics queries)
- Test: `app/src/test/java/cz/olda/tasks/data/stats/FocusStatsTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/stats/FocusPanelTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/task/TaskDetailFocusTest.kt`

**Interfaces:**
- Consumes: `FocusSessionDao`, `FocusRepository`, and `dayOf` from `data/stats/DayBuckets.kt`.
- Produces: new `StatsSummary` fields for focus time in the window, by list, and the busiest tasks.
  `summarise` keeps reading the clock **once** — the rule the statistics review landed on.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun focusTimeCountsOnlyClosedSessions()
@Test fun aSessionCrossingMidnightCountsOnTheDayItStarted()   // Review Focus 2
@Test fun focusTimeByListReadsTheListThroughTheTask()
@Test fun aSessionWithNoTaskCountsAsTimeWithoutAList()
@Test fun theFocusPanelSaysNothingWithNoSessionsAtAll()
@Test fun taskDetailShowsTheTotalAndTheRunningSessionSeparately()
```

- [ ] **Step 2: Run them to verify they fail**

Run the unit suite for `FocusStatsTest`, then the device command for `FocusPanelTest` and
`TaskDetailFocusTest`.
Expected: FAIL and FAILURES!!!

- [ ] **Step 3: Add the statistics queries, the summary fields, the panel and task detail's lines**

- [ ] **Step 4: Run them to verify they pass**

- [ ] **Step 5: Delete the comment in `StatsPanels.kt` that says there is deliberately no Focus panel**

It has been true since 8 December and stops being true here. A stale comment that confident is worse
than none. The same goes for the sentence in `StatsScreen.kt` that says Focus draws nothing until
Phase 5 writes a session.

- [ ] **Step 6: Run the unit suite and the statistics device classes**

Expected: unit PASS; `StatsScreenTest`, `StatsPanelsTest` and the two new classes green. The
statistics screen is the one place this task could break something that already shipped.

- [ ] **Step 7: Commit**

---

## Task 9: Past sessions, and fixing them by hand

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/focus/PastSessions.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/focus/FocusScreen.kt`, `strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/focus/PastSessionsTest.kt`

**Interfaces:**
- Consumes: `FocusRepository.correct`, `.discard`, and `observeBetween`.
- Produces: `PastSessions(sessions: List<PastSession>, onEdit: (Long) -> Unit,
  onDiscard: (Long) -> Unit, onAdd: () -> Unit)`, test tag `focus-past`, where
  `data class PastSession(val id: Long, val startedAt: Long, val endedAt: Long,
  val taskTitle: String?, val listColorHex: String?)`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun thePastSessionsListGroupsByDayAndShowsEachLength()
@Test fun aSessionsStartAndEndCanBeCorrected()
@Test fun anEndBeforeItsStartIsRefusedWithAReason()
@Test fun aForgottenSessionCanBeAddedByHandForATask()
@Test fun discardingASessionRemovesItFromTheTotals()
```

- [ ] **Step 2: Run them to verify they fail**

Device command with `-e class cz.olda.tasks.ui.focus.PastSessionsTest`.
Expected: FAILURES!!!

- [ ] **Step 3: Build the list and the by-hand editor**

- [ ] **Step 4: Run them to verify they pass**

Expected: `OK (5 tests)`.

- [ ] **Step 5: Run the whole unit suite and the whole device suite**

The last task of the phase, so this is the full run that says the phase is sound. Record both
numbers; they are what the final review is read against.

- [ ] **Step 6: Commit**

---

## After the last task

- A whole-branch review by a fresh reviewer on the most capable model, per
  superpowers:requesting-code-review, with this plan's Review Focus handed over verbatim.
- Then superpowers:finishing-a-development-branch.
- **Do not bump the version or cut a release.** That is Olda's call, every time, and he asks for it
  in words.
- Before his first install of a build with `MIGRATION_6_7` in it, tell him to take a backup from
  Settings → Backup. It is the first migration in this project that could lose data, and his
  database has been empty since 5 December, so there is no second copy to fall back on.
