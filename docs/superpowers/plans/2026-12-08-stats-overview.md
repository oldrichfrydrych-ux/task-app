# Statistics Overview Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A *Statistics* screen reached from Settings that answers "how did it go?" and "where does it drag?" from the completion history the database already holds.

**Architecture:** All counting is pure Kotlin in a new `data/stats/` package — row types, period boundaries, local-day buckets and one `StatsSummary` the screen only draws. Room supplies the rows through new `TaskDao` queries behind `StatsRepository`, which merges them into a single `Flow<StatsSummary>`. The screen is six stacked panels in `ui/stats/`, drawn with the same weighted-`Box` split bar `DayGlance` already uses. One correctness fix comes first: completions pulled from Google currently get the sync time, not the completion time.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, Room, `java.time`. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-08-stats-overview-design.md`

## Global Constraints

- `minSdk 29`, `targetSdk 37`. Nothing here needs an API gate.
- **No new library.** No charting dependency; nothing is added to `app/build.gradle.kts`. Bars are Compose `Box`es and `Canvas`, as `ui/today/DayGlance.kt` already draws them.
- **No new permission.**
- **The core stays Windows-ready:** everything in `data/stats/` is plain Kotlin — no `android.*` import and no mention of `Context`. `app/src/test/java/cz/olda/tasks/data/DataLayerIsPlatformFreeTest.kt` enforces this over the whole `data/` tree and will fail the build otherwise.
- **The clock is passed in, never read from the environment.** `Clock` as a constructor parameter, like `TaskRepository(taskDao, clock)`; `AppContainer.clock` is `liveZoneClock()`, whose zone is re-read per call because Olda's zone can change under a running process.
- **The app's UI is English.** Every user-facing string goes in `app/src/main/res/values/strings.xml`; code identifiers are English.
- **Every read query excludes soft-deleted rows** (`deletedAt IS NULL`) — the rule the whole of `TaskDao` follows.
- **Test first:** write the failing test, run it, implement, run it again.
- **Unit tests:** `gradlew.bat testDebugUnitTest`.
- **Device tests run with `am instrument`**, never `gradlew.bat connectedDebugAndroidTest` — Gradle uninstalls the app and takes Olda's real tasks with it. `am instrument` exits 0 even when tests fail, so read the run's tail, never the exit code.
- Commit at the end of each task with a clear message, then push.

## Review Focus

Five things the spec implies, that a reasonable person will meet, and that no task's main tests would otherwise exercise. Each has its test added to the task that owns the code.

1. **An empty period** — no completions at all. The screen is one sentence, not a row of zeros, and `5.9 a day` must not divide by zero days or by zero tasks. (Task 3)
2. **One day towering over the others** — the 31 tasks imported from TickTick share a single `completedAt` instant, so one column is 31 and the rest are 3. The columns must scale so the small days stay visible rather than collapsing to a hairline. (Task 5)
3. **Completions with no due date** — they count in *Done* and must be absent from *On time*, and the "of N completions that had a day" line must state the real N, not the total. (Task 3)
4. **A list deleted or recoloured since the completion** — *By list* reads the colour as it is now and keeps drawing when the list is gone; a completion whose list row no longer joins must not vanish the panel. (Task 4)
5. **A daylight-saving change and a zone change inside the period** — bucketing millis into local days must neither drop a day nor count one twice. (Task 2)

---

## File Structure

**New package `data/stats/`** — pure Kotlin, moves to the shared module in Phase 8:

| File | Responsibility |
| --- | --- |
| `StatsRows.kt` | The row types Room projects into and the pure functions consume: `CompletionRow`, `OpenRow`. |
| `StatsRange.kt` | `StatsPeriod` (7 / 30 / all) → millis boundaries, from a `Clock`. |
| `DayBuckets.kt` | Millis → local epoch days; completions per day over a span; the streak. |
| `StatsSummary.kt` | `StatsSummary` and the pure `summarise(...)` that builds it from rows. |
| `StatsRepository.kt` | Merges the DAO flows into one `Flow<StatsSummary>`. The only file here that touches Room. |

**New package `ui/stats/`** — Android-only:

| File | Responsibility |
| --- | --- |
| `StatsScreen.kt` | Header, period chips, the panels in order, the empty state. |
| `StatsPanels.kt` | The six panels as stateless composables. |
| `StatsViewModel.kt` | Holds the chosen period, exposes `StatsSummary`. |

**Modified:** `data/dao/TaskDao.kt` (new queries), `data/sync/TaskMapper.kt` and `data/sync/TaskSync.kt` (Task 1), `ui/components/SplitBar.kt` (extracted in Task 5), `ui/today/DayGlance.kt` (uses it), `ui/settings/SettingsScreen.kt` (the row), `ui/nav/AppNavHost.kt` (`Routes.STATS`), `ui/AppViewModelProvider.kt`, `AppContainer.kt`, `res/values/strings.xml`.

---

### Task 1: The completion time Google sent

The stats screen's daily columns are read off `completedAt`, and `data/sync/TaskSync.kt:242` writes `clock.millis()` for anything pulled down done — the moment the phone found out. A task ticked in Gmail on Monday and synced on Wednesday lands on Wednesday. Google sends the real time in `GoogleTask.completed` (`data/sync/GoogleDtos.kt:35`) and the mapper ignores it.

**`completed` must not enter `SyncFields` or the shadow.** The shadow is the five fields the phone and Google agreed on; a sixth would make every done task look changed. This is a value used when writing a row, not a field that is compared.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/sync/TaskMapper.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/sync/TaskSync.kt:242`
- Test: `app/src/test/java/cz/olda/tasks/data/sync/TaskMapperTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/sync/SyncEnginePullTest.kt`

**Interfaces:**
- Produces: `fun completedAtMillis(completed: String?): Long?` in `TaskMapper.kt`.

- [ ] **Step 1: Write the failing unit tests** in `TaskMapperTest.kt`

```kotlin
@Test fun aGoogleCompletionTimeBecomesMillis() {
    assertEquals(1764585263000L, completedAtMillis("2026-12-01T09:14:23.000Z"))
}

@Test fun anOffsetIsHonouredNotIgnored() {
    assertEquals(
        completedAtMillis("2026-12-01T09:14:23Z"),
        completedAtMillis("2026-12-01T10:14:23+01:00"),
    )
}

@Test fun nothingUsableIsNull() {
    assertNull(completedAtMillis(null))
    assertNull(completedAtMillis(""))
    assertNull(completedAtMillis("yesterday"))
}
```

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.sync.TaskMapperTest"`
Expected: FAIL — unresolved reference `completedAtMillis`.

- [ ] **Step 3: Implement `completedAtMillis(completed: String?): Long?` in `TaskMapper.kt`**

Parse with `java.time.OffsetDateTime.parse` and take `toInstant().toEpochMilli()`; `Instant.parse` alone would refuse an offset other than `Z`. Any `DateTimeParseException` or blank input returns null — a sync must never fail over a timestamp.

- [ ] **Step 4: Run them and watch them pass**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.sync.TaskMapperTest"`
Expected: PASS.

- [ ] **Step 5: Use it at the one write site**

In `TaskSync.kt:242`, `completedAt` becomes the remote's parsed time when it has one and `clock.millis()` when it does not — the current behaviour stays as the fallback. Leave the open case (`!fields.done`) writing null.

- [ ] **Step 6: Write the failing device test** in `SyncEnginePullTest.kt`

```kotlin
@Test fun aTaskGoogleSaysWasCompletedOnMondayKeepsMondaysStamp()
```
A remote task with `status = "completed"` and `completed = "2026-12-01T09:14:23.000Z"`, pulled with the fake clock set to 3 December; assert the stored `completedAt` is Monday's millis, not the clock's.

- [ ] **Step 7: Run the sync device tests**

```bash
gradlew.bat assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e package cz.olda.tasks.data.sync cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: read the tail — `OK` with the pull, push, lists, repeats and reset classes all run. Check the test count matches this package, not a stale full run.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data/sync app/src/test/java/cz/olda/tasks/data/sync app/src/androidTest/java/cz/olda/tasks/data/sync
git commit -m "fix: a completion from Google keeps the time Google gave it"
git push
```

---

### Task 2: Periods and local-day buckets

The date maths, alone and pure, because this is where a stats screen quietly lies: an off-by-one at midnight, a day eaten by daylight saving, a streak that counts a hole.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/stats/StatsRows.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/stats/StatsRange.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/stats/DayBuckets.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/stats/StatsRangeTest.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/stats/DayBucketsTest.kt`

**Interfaces:**
- Produces:
  - `enum class StatsPeriod { Week, Month, All }` with `val days: Int?` (7, 30, null).
  - `data class StatsWindow(val fromMillis: Long, val toMillis: Long, val fromDay: Long, val toDay: Long)`.
  - `fun windowFor(period: StatsPeriod, clock: Clock, earliestMillis: Long?): StatsWindow`.
  - `fun dayOf(millis: Long, clock: Clock): Long`.
  - `fun completionsPerDay(completedAt: List<Long>, window: StatsWindow, clock: Clock): List<Int>` — one entry per day from `fromDay` to `toDay` inclusive.
  - `fun streakEndingToday(completedAt: List<Long>, clock: Clock): Int`.
  - `data class CompletionRow(val completedAt: Long, val dueDate: Long?, val listName: String, val listColorHex: String, val durationMinutes: Int?)`.
  - `data class OpenRow(val dueDate: Long?, val listId: Long, val durationMinutes: Int?)`.

- [ ] **Step 1: Write the failing tests**

`StatsRangeTest.kt`:
```kotlin
@Test fun aWeekIsSevenDaysEndingTodayInclusive()
@Test fun theWindowStartsAtLocalMidnightNotAtNowMinusSevenDays()
@Test fun theWindowEndsAtTheEndOfTodayNotAtNow()
@Test fun allRunsFromTheEarliestCompletionToToday()
@Test fun allWithNoCompletionsIsTodayAlone()
```

`DayBucketsTest.kt`:
```kotlin
@Test fun aCompletionJustBeforeMidnightBelongsToTheDayEnding()
@Test fun aCompletionJustAfterMidnightBelongsToTheDayStarting()
@Test fun daysWithNoCompletionAreZeroNotAbsent()
@Test fun thirtyOneCompletionsAtOneInstantAreOneDay()
// Review Focus 5
@Test fun aSpringForwardDayIsStillOneDay()        // Europe/Prague, 29 March 2026, 23 h long
@Test fun anAutumnDayIsStillOneDay()              // 25 October 2026, 25 h long
@Test fun aZoneChangeMidPeriodDoesNotDoubleADay() // clock's zone differs between two calls
@Test fun theStreakStopsAtTheFirstEmptyDay()
@Test fun todayWithNothingYetDoesNotBreakYesterdaysStreak()
@Test fun noCompletionsAtAllIsAStreakOfZero()
```

The zone-change test builds a `Clock` whose `getZone()` returns a different zone on later calls, the way `LiveZoneClock` does; `LiveZoneClockTest.kt` has the pattern.

For the streak, note the spec's rule: today counts only once something is completed today, so the number does not drop to zero every morning.

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.stats.*"`
Expected: FAIL — the package does not exist.

- [ ] **Step 3: Implement the three files**

`dayOf` is `Instant.ofEpochMilli(millis).atZone(clock.zone).toLocalDate().toEpochDay()` — never arithmetic on millis, which is exactly what the DST tests catch. `windowFor` builds boundaries from `LocalDate.atStartOfDay(clock.zone)`, with the `to` boundary the start of tomorrow so a completion at 23:59 is inside. Read `clock.zone` once per public call and pass it down, so one call cannot straddle a zone change.

- [ ] **Step 4: Run them and watch them pass**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.stats.*"`
Expected: PASS.

- [ ] **Step 5: Run the platform-free guard**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.DataLayerIsPlatformFreeTest"`
Expected: PASS — no `android.*` import, no `Context` in the new files.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data/stats app/src/test/java/cz/olda/tasks/data/stats
git commit -m "feat: periods and local-day buckets for the statistics screen"
git push
```

---

### Task 3: The summary

Every number on the screen, computed from rows, with no Room and no Compose in sight. This is where the spec's honesty rules live: a panel that cannot say anything says nothing.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/stats/StatsSummary.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/stats/StatsSummaryTest.kt`

**Interfaces:**
- Consumes: Task 2's `CompletionRow`, `OpenRow`, `StatsWindow`, `completionsPerDay`, `streakEndingToday`.
- Produces:
```kotlin
data class ListShare(val name: String, val colorHex: String, val count: Int)

data class StatsSummary(
    val period: StatsPeriod,
    val doneTotal: Int,
    val perDay: List<Int>,
    val averagePerDay: Double,
    val streakDays: Int,
    val onTime: Int,
    val late: Int,
    val medianDaysLate: Int?,
    val withADay: Int,
    val shares: List<ListShare>,
    val overdueOpen: Int,
    val oldestOverdueDays: Int?,
    val inboxWithoutADay: Int,
    val plannedMinutes: Int?,
    val completedPlannedMinutes: Int?,
)

fun summarise(
    completions: List<CompletionRow>,
    open: List<OpenRow>,
    inboxListId: Long,
    window: StatsWindow,
    clock: Clock,
): StatsSummary

val StatsSummary.isEmpty: Boolean
```
`plannedMinutes` is null when fewer than `PLANNED_TIME_MINIMUM = 5` completions in the period carry a length — the panel then does not draw. `medianDaysLate` is null when nothing was late.

- [ ] **Step 1: Write the failing tests** in `StatsSummaryTest.kt`

```kotlin
@Test fun doneTotalCountsEveryCompletionInTheWindow()
@Test fun aCompletionOnTheDueDayIsOnTime()
@Test fun aCompletionBeforeTheDueDayIsOnTime()
@Test fun aCompletionTheDayAfterIsLateByOne()
@Test fun theMedianIsNotTheMean()            // 1, 1, 2, 2, 21 -> 2, not 5
@Test fun nothingLateLeavesTheMedianNull()
// Review Focus 3
@Test fun completionsWithNoDueDateCountAsDoneAndNotInOnTime()
@Test fun withADayReportsOnlyTheCompletionsThatHadOne()
// Review Focus 1
@Test fun anEmptyPeriodIsEmptyAndAveragesZero()      // no NaN, no divide by zero
@Test fun anEmptyPeriodLeavesEveryPanelsNumbersAtZeroOrNull()
@Test fun sharesAreOrderedByCountDescending()
@Test fun twoListsWithTheSameNameStayTwoShares()      // grouped by list, not by name
@Test fun overdueCountsOpenTasksBeforeTodayOnly()
@Test fun oldestOverdueIsInDaysFromToday()
@Test fun inboxWithoutADayCountsOnlyTheInboxList()
@Test fun plannedTimeIsNullUnderFiveLengths()
@Test fun plannedTimeAppearsAtFiveLengths()
@Test fun plannedTimeOfZeroMinutesDoesNotDivideByZero()
```

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.stats.StatsSummaryTest"`
Expected: FAIL — unresolved reference `summarise`.

- [ ] **Step 3: Implement `StatsSummary.kt`**

On time is a comparison of *days*, not instants: `dayOf(completedAt, clock) <= dueDate`. Median of an even-sized list takes the lower middle — one convention, stated in a comment, so the test and the code cannot drift. `averagePerDay` divides by the window's day count, never by the number of completions.

- [ ] **Step 4: Run them and watch them pass**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.stats.StatsSummaryTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data/stats/StatsSummary.kt app/src/test/java/cz/olda/tasks/data/stats/StatsSummaryTest.kt
git commit -m "feat: the statistics summary, counted from rows"
git push
```

---

### Task 4: The queries and the repository

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/stats/StatsRepository.kt`
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/StatsRepositoryTest.kt`

**Interfaces:**
- Consumes: Tasks 2 and 3.
- Produces:
  - `TaskDao.observeCompletions(fromMillis: Long, toMillis: Long): Flow<List<CompletionRow>>`
  - `TaskDao.observeOpenForStats(): Flow<List<OpenRow>>`
  - `TaskDao.earliestCompletion(): Flow<Long?>`
  - `class StatsRepository(taskDao: TaskDao, listRepository: ListRepository, clock: Clock)` with `fun observe(period: StatsPeriod): Flow<StatsSummary>`
  - `AppContainer.statsRepository`

- [ ] **Step 1: Write the failing device tests** in `StatsRepositoryTest.kt`

An in-memory database, as `TaskRepositoryTest.kt` builds one, and a fixed `Clock`.

```kotlin
@Test fun aCompletionInTheWindowIsReturnedWithItsListsNameAndColour()
@Test fun aCompletionOutsideTheWindowIsNot()
@Test fun aSoftDeletedCompletionIsNotCounted()
@Test fun aTaskStillDoneButWithNoStampIsNotCounted()   // completedAt null, done 1
@Test fun earliestCompletionDrivesTheAllPeriod()
@Test fun theSummaryChangesWhenATaskIsTicked()         // the flow re-emits
// Review Focus 4
@Test fun aCompletionWhoseListWasRecolouredShowsTheColourItHasNow()
@Test fun aCompletionWhoseListWasSoftDeletedStillCountsInDone()
@Test fun inboxWithoutADayFindsTheSeededInboxList()
```

- [ ] **Step 2: Run them and watch them fail**

```bash
gradlew.bat assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e class cz.olda.tasks.data.StatsRepositoryTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: the class does not compile — the queries do not exist.

- [ ] **Step 3: Add the queries to `TaskDao.kt`**

`observeCompletions` selects `completedAt`, `dueDate`, `durationMinutes` and the joined `lists.name` / `lists.colorHex` where `deletedAt IS NULL AND done = 1 AND completedAt BETWEEN :fromMillis AND :toMillis`, ordered by `completedAt`. Note in a KDoc line that this is the second query in the file to look for done tasks, and that it counts by **when it was completed**, unlike `observeDoneCount`, which counts by **the day it was due** — the two numbers differ on purpose and the screen says so.

Use `LEFT JOIN` on `lists`, not `JOIN`: a completion whose list row went away must still count in *Done* (Review Focus 4). Give `CompletionRow` non-null `listName`/`listColorHex` defaults in the SQL with `COALESCE`, or make them nullable and let `summarise` fall back — decide once and state it in the row type's KDoc.

- [ ] **Step 4: Implement `StatsRepository.kt`**

`observe(period)` combines the three flows and the earliest completion, builds the window with `windowFor`, and calls `summarise`. The Inbox's list id comes from `ListRepository`; nothing hard-codes `1`. No caching — the screen is opened rarely.

Wire `val statsRepository: StatsRepository by lazy { ... }` into `AppContainer`, beside `taskRepository`.

- [ ] **Step 5: Run them and watch them pass**

Run the `am instrument` line from Step 2. Expected: `OK (…)` in the tail, with the count matching this class.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/main/java/cz/olda/tasks/AppContainer.kt app/src/androidTest/java/cz/olda/tasks/data/StatsRepositoryTest.kt
git commit -m "feat: statistics read their rows from the database"
git push
```

---

### Task 5: The panels

Six stateless panels and the split bar they share with Today's glance. Nothing here knows about Room or a ViewModel, so a Compose test can hand each one a `StatsSummary` and read it.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/SplitBar.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/DayGlance.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/stats/StatsPanels.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/stats/StatsPanelsTest.kt`

**Interfaces:**
- Consumes: Task 3's `StatsSummary`, `ListShare`.
- Produces:
  - `@Composable fun SplitBar(shares: List<ListShare>, modifier: Modifier = Modifier)`
  - `@Composable fun DonePanel(summary: StatsSummary, modifier: Modifier = Modifier)`
  - `OnTimePanel`, `ByListPanel`, `WaitingPanel`, `PlannedTimePanel`, each with the same shape.

- [ ] **Step 1: Write the failing Compose tests** in `StatsPanelsTest.kt`

```kotlin
@Test fun theDonePanelShowsTheTotalAndTheAverage()
@Test fun theDonePanelShowsTheStreakOnlyAboveZero()
// Review Focus 2
@Test fun oneHugeDayLeavesTheSmallDaysVisible()   // 31 vs 3: the short column keeps a minimum height
@Test fun theOnTimeBarCarriesACountOfCompletionsThatHadADay()
@Test fun theByListPanelNamesEveryShareWithItsCount()
@Test fun theByListBarDescribesItselfForAScreenReader()  // like glance-bar's contentDescription
@Test fun theWaitingPanelHidesTheOldestLineWithNothingOverdue()
@Test fun thePlannedTimePanelDoesNotDrawWhenPlannedMinutesIsNull()
@Test fun theFocusPanelIsNotThere()               // Phase 5 owns it; no "0 h 0 m" placeholder
```

Test tags: `stats-done`, `stats-streak`, `stats-ontime`, `stats-bylist`, `stats-waiting`, `stats-planned`.

- [ ] **Step 2: Run them and watch them fail**

```bash
adb shell am instrument -w -r -e class cz.olda.tasks.ui.stats.StatsPanelsTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: does not compile.

- [ ] **Step 3: Extract `SplitBar` and make `DayGlance` use it**

The bar in `DayGlance.kt:77-94` is already the shape this screen needs: a `Row` of `Box`es weighted by count, each `clip`ped to `RoundedCornerShape(BarHeight / 2)` and filled with `parseHex(hex)` over an `onSurfaceVariant` fallback, carrying a `contentDescription` that lists the shares. Move it to `ui/components/SplitBar.kt` taking `List<ListShare>`, and have `DayGlance` call it. `BarHeight = 8.dp` stays the one height.

Run the glance's existing tests afterwards and watch them still pass — this is a refactor, and `glance-bar`'s tag and description must survive:
```bash
adb shell am instrument -w -r -e package cz.olda.tasks.ui.today cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```

- [ ] **Step 4: Implement the panels in `StatsPanels.kt`**

Each panel is a label in `labelMedium` / `onSurfaceVariant`, its number or bar, and at most one explaining line — the design doc's sketches fix the wording. The *Done* columns are `Box`es in a `Row` with `weight`, each at least 2.dp tall so a one-task day is still a mark beside a 31-task day (Review Focus 2). No axes, no gridlines, no legend.

New strings, with `<plurals>` where a count is spoken: `stats_title`, `stats_done`, `stats_done_average`, `stats_streak`, `stats_on_time`, `stats_on_time_of`, `stats_typically_late`, `stats_by_list`, `stats_waiting_overdue`, `stats_waiting_oldest`, `stats_waiting_inbox`, `stats_planned_time`, `stats_empty`, `stats_period_week`, `stats_period_month`, `stats_period_all`.

- [ ] **Step 5: Run them and watch them pass**

Run the Step 2 line, then the `ui.today` package line from Step 3. Expected: both `OK`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui app/src/main/res/values/strings.xml app/src/androidTest/java/cz/olda/tasks/ui/stats
git commit -m "feat: the statistics panels, and one split bar for them and the glance"
git push
```

---

### Task 6: The screen and the door from Settings

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/stats/StatsScreen.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/stats/StatsViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/AppViewModelProvider.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/nav/AppNavHost.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsScreen.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/stats/StatsScreenTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/settings/` (the existing settings screen test)

**Interfaces:**
- Consumes: Tasks 4 and 5.
- Produces: `Routes.STATS = "stats"`, `StatsViewModel(statsRepository)` with `val state: StateFlow<StatsSummary?>` and `fun setPeriod(period: StatsPeriod)`, `SettingsScreen(onOpenStats: () -> Unit, …)`.

- [ ] **Step 1: Write the failing tests**

`StatsScreenTest.kt`:
```kotlin
@Test fun theScreenHasAHeaderAndAWayBack()
@Test fun theWeekChipIsSelectedFirst()
@Test fun pickingThirtyDaysAsksTheViewModelForThatPeriod()
@Test fun anEmptyPeriodIsOneSentenceAndNoPanels()
@Test fun aSummaryWithDataDrawsThePanelsInOrder()
```

In the settings test:
```kotlin
@Test fun aLabelledRowOpensStatistics()   // reads "Statistics", tag open-stats, fires the callback
```

Test tag for the screen: `screen-Stats`, matching `screen-Settings`.

- [ ] **Step 2: Run them and watch them fail**

```bash
adb shell am instrument -w -r -e class cz.olda.tasks.ui.stats.StatsScreenTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: does not compile.

- [ ] **Step 3: Implement the ViewModel and the screen**

`StatsViewModel` holds a `MutableStateFlow<StatsPeriod>` starting at `Week` and `flatMapLatest`es it through `StatsRepository.observe`, `stateIn` with `SharingStarted.WhileSubscribed(5_000)` and a null initial value — the pattern `SearchViewModel` uses. Null means "not loaded yet" and draws nothing; it is not the empty state.

`StatsScreen` is a `verticalScroll` `Column` with `ScreenHeader(title = …, onBack = …)`, then the three period chips, then the panels in the design's order, then the empty sentence instead of the panels when `summary.isEmpty`.

- [ ] **Step 4: Add the row, the route and the factory**

In `SettingsScreen`, a row shaped like `ListsScreen.kt`'s `SettingsRow` — the same `Surface`, `RoundedCornerShape(18.dp)`, 56.dp minimum, bold label and `AppIcons.Chevron` — with the tag `open-stats`, placed after `BackupSection`. **`onOpenStats` is a required parameter, not one defaulted to `{}`**: a navigation callback with a do-nothing default is how the settings screen itself stayed unreachable for a month (`ui/lists/ListsScreen.kt:57`).

Add `Routes.STATS`, a `composable(Routes.STATS)` beside `Routes.THEME_EDITOR`, `onOpenStats = { navController.navigate(Routes.STATS) }` on `SettingsScreen`, and an `initializer { StatsViewModel(container().statsRepository) }` in `AppViewModelProvider`.

- [ ] **Step 5: Run them and watch them pass**

```bash
adb shell am instrument -w -r -e package cz.olda.tasks.ui.stats cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e package cz.olda.tasks.ui.settings cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: both `OK`.

- [ ] **Step 6: Run the whole suite once**

```bash
gradlew.bat testDebugUnitTest
adb shell am instrument -w -r cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: unit tests green; the device tail `OK` with the full count. Nothing else in the app changed behaviour, and `DayGlance`'s refactor is the one thing that could have.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui app/src/androidTest/java/cz/olda/tasks/ui
git commit -m "feat: a Statistics screen, behind a row in Settings"
git push
```

---

### Task 7: `createdAt` — optional, and the one task to drop

**DROPPED — Olda said no on 8 Dec 2026.** Not built. The screen shipped without it; the migration stays untaken.

Nothing on the screen uses it. The only reason to do it now is that **every day without the column is a day that can never be counted**, and "how much did I capture a day" is a fair question of an app built around fast capture.

**The cost is a one-way door.** Schema 6 → 7 means the moment a build with it reaches the phone, no earlier build can open the database again — Room refuses a downgrade — and restoring an older backup needs the migration. Check `user_version` (bytes 60–63 of `tasks.db`) against anything else about to be installed before running this.

**If Olda says no, stop here.** Tasks 1–6 are the whole screen and lose nothing.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/entity/TaskEntity.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/Migrations.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/AppDatabase.kt` (`SCHEMA_VERSION = 7`, `addMigrations`)
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt` (stamp it on insert)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/MigrationTest.kt`

- [ ] **Step 1: Write the failing migration test**

```kotlin
@Test fun aTaskWrittenAtVersionSixSurvivesWithNoCreatedAt()
```
Following the five tests already in the file: write a task at version 6, run `helper.runMigrationsAndValidate(DB, 7, true, MIGRATION_1_2 … MIGRATION_6_7)`, and assert the task is intact with `createdAt` null.

- [ ] **Step 2: Run it and watch it fail**

```bash
adb shell am instrument -w -r -e class cz.olda.tasks.data.MigrationTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: `MIGRATION_6_7` unresolved.

- [ ] **Step 3: Add the column and the migration**

`val createdAt: Long? = null` on `TaskEntity`, nullable because every existing row has no honest answer — a default of "now" would claim 8 December for 31 imported tasks. `MIGRATION_6_7` is one `ALTER TABLE tasks ADD COLUMN createdAt INTEGER DEFAULT NULL`, and `SCHEMA_VERSION` becomes 7 with the migration added to the builder's list. `TaskRepository`'s insert path stamps `clock.millis()`; the sync's insert leaves it null, because Google's `updated` is not a creation time.

- [ ] **Step 4: Run the migration and repository tests**

```bash
adb shell am instrument -w -r -e class cz.olda.tasks.data.MigrationTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class cz.olda.tasks.data.TaskRepositoryTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: both `OK`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/androidTest/java/cz/olda/tasks/data/MigrationTest.kt
git commit -m "feat: tasks remember when they were created"
git push
```

- [ ] **Step 6: What Olda does by hand**

Back up first — Settings → *Back up now* — because this is the migration that makes older builds refuse his database. Then install and check the screen: Settings → *Statistics*, and that the panels say what the last fortnight actually was.

---

## Self-Review

**Spec coverage.** Intent and the two questions: Tasks 5–6. *Done*, *On time*, *By list*, *Waiting*, *Planned time*: Task 3 counts them, Task 5 draws them. *Focus* as a place and not a panel: Task 5 Step 1's last test. Empty state: Tasks 3 and 6. Kde to žije (row in Settings, not a tab, not a section): Task 6. Jak se to počítá (pure `data/stats/`, clock passed in, `Canvas`/`Box` drawing, tests first): Tasks 2–5 and the Global Constraints. Dvě opravy dat: Task 1 and Task 7. Co čeká na jinou fázi: nothing built. Co nechávám staviteli: left open on purpose — column metrics in Task 5, the `SplitBar` extraction decided in Task 5 Step 3, string wording in Task 5 Step 4, the five-length threshold in Task 3's `PLANNED_TIME_MINIMUM`, the `combine` shape in Task 4 Step 4.

**Review Focus.** 1 → Task 3 Step 1. 2 → Task 5 Step 1. 3 → Task 3 Step 1. 4 → Task 4 Step 1. 5 → Task 2 Step 1. All five have a named test in the task that owns the code.

**Type consistency.** `CompletionRow` and `OpenRow` are declared in Task 2 and consumed unchanged by Tasks 3 and 4; `ListShare` is declared in Task 3 and consumed by Task 5's `SplitBar`, which is also what `DayGlance` is refactored onto, so the glance's `Triple(name, hex, count)` becomes `ListShare` in the same step. `StatsPeriod` spans Tasks 2, 3, 4 and 6. `StatsSummary` is built in Task 3 and only read afterwards.

**Proportion.** Six tasks of code and one optional; the signatures and test names are the decisions, and no step carries a function body except where the algorithm is not implied (`dayOf`, the median convention, the minimum column height).

---

## Left after the branch review (8 December 2026)

The whole-branch review found no Critical. Four findings were graded Important and fixed in
`c09bca3`, each with a test that failed first. These were graded Minor and deliberately left; they
are the list to work from if any of them turns out to matter in use.

1. `summarise` reads `clock.zone` three times instead of once, against this plan's Task 2 Step 3.
   A zone change between two statements could drop a completion from `perDay` while it still
   counts in `doneTotal`. Microseconds wide. `DayBucketsTest.aZoneChangeMidPeriodDoesNotDoubleADay`
   cannot catch it — both its groups stay on the same local day under either zone.
2. `summarise` reads `today` per emission while the window was built at subscription, so a screen
   left open across midnight mixes the two. Self-corrects on the next write.
3. The planned-time threshold counts completions only, while `plannedMinutes` counts completions
   plus open tasks due in the window; the panel can hide with fifteen tasks behind it.
4. `stats_waiting_clear` is a dead string — the Waiting panel hides itself instead.
5. `StatsRepository`'s KDoc says `completedAt` is indexed. It is not; both statistics queries are
   table scans. Irrelevant at this size, wrong as a comment.
6. The 30-day average divides by 30 over a shorter history, and the chart draws ticks for days
   before the app existed.
7. `StatsRangeTest` uses Kotlin's `assert`, a no-op without `-ea`; Gradle enables assertions by
   default, so it runs today.
8. A period switch shows the previous period's numbers until the first emission, because `stateIn`
   keeps the last value across the resubscribe.

Two findings were ruled on rather than fixed:

- **No weekday labels** was re-graded *up* and fixed — the spec's sketch draws them, and
  "no axes, no gridlines" was never about labels.
- **The by-list line built in Kotlin** (`shares.joinToString(" · ") { "${it.name} ${it.count}" }`)
  stands against CLAUDE.md's "user-facing text only in strings.xml": there is no word in it to
  translate, only a list's name, a number and a separator. If the app is ever localised, that line
  moves to a resource.

### Resolved, 9 December 2026

Seven of the eight were fixed on Olda's word, each with a test that failed first:

- **1** — `completionsPerDay` and `streakEndingToday` gained `ZoneId` overloads and `summarise`
  reads the zone once and carries it. The test that can fail is
  `StatsSummaryTest.oneSummaryReadsTheZoneOnce`: a completion at 00:30 on the window's first
  morning, under a clock that alternates Prague and New York. With two reads it is counted in
  `doneTotal` and missing from `perDay` — the screen contradicting itself.
- **2** — `summarise` takes `today` from `window.toDay` instead of reading the clock again, so the
  waiting numbers and the chart cannot end up on different days.
- **3** — the planned-time threshold now counts completions plus the open work due inside the
  window, the same tasks the total sums.
- **4** — `stats_waiting_clear` deleted.
- **5** — the KDoc now says `completedAt` has no index and both queries are scans.
- **7** — `assert` replaced by `assertTrue`.
- **8** — fixed in the screen rather than the ViewModel: a summary carries the period it was
  counted for, and `StatsContent` draws nothing while that differs from the chosen chip. A rule
  with no timing in it, unlike prepending a null to the flow, which `StateFlow` may conflate away.

**6 stands, and here is why.** Dividing a 30-day average by 30 while the app is younger than that
reads low, but there is nothing honest to divide by instead: the app stores no install date, and
`earliestCompletion` is the first *completion*, not the first day the app existed. The number
`createdAt` would have supplied is exactly what Task 7 was for, and that task was dropped. "30
days" divided by 30 is at least the thing the label says.
