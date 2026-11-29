# The Day Grid Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn Today's greyed-out Day segment into a working time grid Olda plans in — blocks drawn to scale, dashed free slots, and dragging to set a time or a length.

**Architecture:** The placement of a day is a pure function in `data/day/`, so it is tested on the PC and reused by both the grid and the glance bar's miniature. `ui/today/day/` holds small composables that only draw what the layout says. Two narrow DAO writers give a reschedule and a resize their own door, which is what lets the undo put the old values back.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, Room, no new libraries.

**Spec:** `docs/superpowers/specs/2026-11-29-day-view-design.md` (half two; half one shipped in `cdd3e6a..b5146b0`)

**Half one is already in.** `Busy`, `busySpans()`, `freeMinutes()`, `dayWindow()`/`DayWindow` and `DEFAULT_LENGTH_MINUTES` all live in `app/src/main/java/cz/olda/tasks/data/day/`, and `TaskRepository.observeDayIncludingDone(day)` is the read that includes done and hidden-repeat tasks. This plan consumes them and must not restate their rules.

## Global Constraints

- Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL, one `app` module. No new library or permission.
- No `android.*` imports and no `Context` in `data/` — `DataLayerIsPlatformFreeTest` enforces it by walking the directory.
- Package `cz.olda.tasks`, minimum SDK 29. No dynamic colour.
- Code identifiers in English; every user-facing string in `res/values/strings.xml`.
- **The grid fits the screen and does not scroll.** The whole day, the Anytime strip and the Tomorrow row are on one screen (spec: "dragging fights scrolling" is an anti-goal arriving by another door).
- **The window is 08:00 to 20:00, stretched by `dayWindow()`** — the grid's ruler, the free slots and the glance line's number all come from that one window, so they cannot disagree.
- A done task is still drawn, struck through and dimmed. Hidden repeats still occupy their time.
- With Android's "remove animations" on (`LocalAnimationsEnabled`), the morph becomes a fade and everything still works.
- Small files with one job each.

## What this plan pins that the spec left to the builder

| Left open | Pinned here | Why |
| --- | --- | --- |
| dp per hour | `HourHeight = 32.dp` | 12 h × 32 = 384 dp leaves room for the header, strip and Tomorrow row on one screen |
| A block's floor | `BlockFloorMinutes = 50` (≈ 26 dp, one line of text) | Everything stays grabbable and resizable |
| The snap | 5 minutes, both for a drop and for a resize; a resize floors at 5 minutes | The spec's intent, stated as a number |
| 3+ overlapping blocks | Equal columns: three overlapping blocks are each a third wide | Testable, and never hides one |
| The Anytime strip | Wraps, does not scroll sideways | A strip you have to scroll is a bad drag source |
| The miniature | A variant inside `DayGlance`, fed by the same layout | "Computed once" applies to it too |

## Review Focus

1. **A day whose tasks are all untimed.** The grid has no blocks; it must draw the ruler and one free slot for the whole window, not crash on an empty layout or label the day as having nothing in it. → Task 1 `aDayWithNoTimedTasksIsOneFreeSlot`, Task 4 `aDayOfUntimedTasksStillDrawsTheGrid`.
2. **Three or more tasks overlapping at once.** The spec settles two and leaves the rest to the builder; a column assignment that works for two commonly drops or overlaps the third. → Task 1 `threeOverlappingTasksEachTakeAThird`, `aFourthOverlapDoesNotPushAnyoneOut`.
3. **A resize or a drop that leaves the window.** Dragging a 19:30 block's edge down past 20:00, or dropping at the very bottom pixel, must stretch the window or clamp — never write a `dueMinute` past midnight or a negative length. → Task 7 `aResizePastTheWindowEndStretchesIt`, Task 6 `aDropAtTheVeryBottomStaysInsideTheDay`.
4. **A drag that is abandoned.** Released outside the grid, on the hour ruler, or with Back pressed mid-drag: the block returns and nothing is written. → Task 6 `aDragReleasedOutsideTheGridChangesNothing`, `backMidDragPutsTheBlockBack`.
5. **A task dragged out of the Anytime strip that already has a length.** The drop sets a time and nothing else; a 90-minute task must not become a 30-minute one. → Task 6 `schedulingAnUntimedTaskKeepsItsLength`.

---

### Task 1: The layout engine

Where every block sits and where the gaps are, as a pure function. Everything else draws what this returns.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/day/DayLayout.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/day/FreeTime.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/day/DayLayoutTest.kt`

**Interfaces:**
- Consumes: `Busy(startMinute, lengthMinutes)`, `DayWindow(startMinute, endMinute)`, `dayWindow(busy)` — all from half one's `data/day/`.
- Produces:
  - `const val BLOCK_FLOOR_MINUTES = 50`
  - `data class PlacedBlock(val id: Long, val startMinute: Int, val endMinute: Int, val drawnStartMinute: Int, val drawnEndMinute: Int, val column: Int, val columns: Int)` — `start`/`end` are the truth for the label, `drawn*` are what is painted after the floor is applied.
  - `data class FreeSlot(val startMinute: Int, val endMinute: Int)` with `val lengthMinutes: Int`
  - `data class DayLayout(val window: DayWindow, val blocks: List<PlacedBlock>, val freeSlots: List<FreeSlot>)`
  - `fun layOutDay(timed: List<TimedTask>, window: DayWindow): DayLayout`
  - `data class TimedTask(val id: Long, val startMinute: Int, val lengthMinutes: Int)`
  - `const val SMALLEST_OFFERED_SLOT_MINUTES = 15`
  - In `FreeTime.kt`: `fun mergedBusy(busy: List<Busy>, windowStart: Int, windowEnd: Int): List<Busy>` — the merge `freeMinutes` already does internally, lifted out so the slots and the sum come from one place. `freeMinutes` is then its sum subtracted from the window and must keep every existing test green.

- [ ] **Step 1: Write the failing tests.**

```kotlin
class MergedBusyTest {
    @Test fun overlappingSpansComeBackAsOne()        // (600,60)+(630,60) -> [(600,90)]
    @Test fun touchingSpansComeBackAsOne()           // (600,60)+(660,60) -> [(600,120)]
    @Test fun spansOutsideTheWindowAreDropped()
    @Test fun freeMinutesIsStillTheWindowLessTheMerge()  // same answers as before, via mergedBusy
}

class DayLayoutTest {
    private fun window(vararg t: TimedTask) = dayWindow(t.map { Busy(it.startMinute, it.lengthMinutes) })
    private fun layout(vararg t: TimedTask) = layOutDay(t.toList(), window(*t))

    @Test fun aBlockKeepsItsTrueStartAndEnd()        // TimedTask(1, 600, 60) -> start 600, end 660
    @Test fun aShortBlockIsFlooredButKeepsItsTrueRange() {
        val block = layout(TimedTask(1, 600, 15)).blocks.single()
        assertEquals(600, block.startMinute)
        assertEquals(615, block.endMinute)
        assertEquals(600, block.drawnStartMinute)
        assertEquals(650, block.drawnEndMinute)   // 600 + BLOCK_FLOOR_MINUTES
    }
    @Test fun aLongBlockIsNotFloored()               // 120 long -> drawn 120
    @Test fun oneBlockAloneIsFullWidth()             // column 0, columns 1
    @Test fun twoOverlappingBlocksSitSideBySide()    // columns 2, columns 0 and 1
    /** Review Focus 2. */
    @Test fun threeOverlappingTasksEachTakeAThird()
    @Test fun aFourthOverlapDoesNotPushAnyoneOut()   // 4 blocks, all present, columns == 4
    @Test fun blocksThatDoNotOverlapBothGetFullWidth()   // 08:00-09:00 and 11:00-12:00 -> columns 1 each
    /** Two 15-minute tasks 15 minutes apart both floor and so collide; the spec says side by side. */
    @Test fun twoFlooredBlocksThatOnlyOverlapWhenDrawnSitSideBySide() {
        val blocks = layout(TimedTask(1, 480, 15), TimedTask(2, 495, 15)).blocks
        assertEquals(listOf(480, 495), blocks.map { it.startMinute })
        assertTrue("both floored blocks are half width", blocks.all { it.columns == 2 })
    }
    @Test fun theGapsBetweenBlocksAreFreeSlots()
    @Test fun aGapShorterThanFifteenMinutesIsNotOffered()
    /** Review Focus 1. */
    @Test fun aDayWithNoTimedTasksIsOneFreeSlot() {
        val empty = layOutDay(emptyList(), dayWindow(emptyList()))
        assertEquals(emptyList<PlacedBlock>(), empty.blocks)
        assertEquals(listOf(FreeSlot(8 * 60, 20 * 60)), empty.freeSlots)
    }
    @Test fun aFullDayHasNoFreeSlots()
    @Test fun theWindowStretchesForAnEarlyTask()     // 06:30 task -> window.startMinute 390
    @Test fun aFreeSlotNeverOverlapsABlock()         // property: every slot disjoint from every drawn block
    @Test fun theFreeSlotsSumToTheFreeMinutes()      // slots' total == freeMinutes(spans, window)
}
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.day.*"`
Expected: FAIL — `DayLayout.kt` does not exist, `mergedBusy` unresolved.

- [ ] **Step 3: Lift `mergedBusy` out of `freeMinutes`.**

Move the clip-and-sweep already inside `freeMinutes` into `mergedBusy`, and make `freeMinutes` the window minus the sum of what it returns. Behaviour must not change: the inverted-window guard and the `end > start` filter stay where they are.

- [ ] **Step 4: Implement `layOutDay`.**

Floor each task to `BLOCK_FLOOR_MINUTES` to get its drawn range, keeping the true one. Then, for the side-by-side layout — the part the signature does not determine:

> Sort by drawn start. Walk the blocks, collecting a **cluster**: a run whose drawn ranges form one connected overlapping group (a block joins the cluster while its drawn start is before the maximum drawn end so far). Within a cluster, give each block the lowest column index not in use at its drawn start, and give every block in the cluster `columns = ` the highest column index used in it, plus one. A block in no cluster gets `column = 0, columns = 1`.

Free slots are the gaps between consecutive merged **drawn** ranges inside the window, plus the lead-in and the run-out, dropping any shorter than `SMALLEST_OFFERED_SLOT_MINUTES`. Use `mergedBusy` so the slots and the number come from one merge.

- [ ] **Step 5: Run them and watch them pass, then the whole unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS — **including half one's `FreeTimeTest` and `DayWindowTest` unchanged**. If `freeMinutes`' answers moved, the refactor is wrong, not the old tests.

- [ ] **Step 6: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data/day app/src/test/java/cz/olda/tasks/data/day
git commit -m "feat: where every block of a day sits, and where the gaps are"
```

---

### Task 2: A door for a reschedule and a resize

Two narrow writers, each handing back what it replaced, which is what the undo puts back.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/TaskRepositoryTest.kt` (new cases)

**Interfaces:**
- Produces:
  - `data class TaskWhen(val dueDate: LocalDate?, val dueMinute: Int?, val durationMinutes: Int?)`
  - `suspend fun TaskRepository.reschedule(id: Long, date: LocalDate, minute: Int): TaskWhen?` — returns the values it replaced, or null if the task is gone or deleted.
  - `suspend fun TaskRepository.resize(id: Long, durationMinutes: Int): TaskWhen?` — same.
  - `suspend fun TaskRepository.putBack(id: Long, previous: TaskWhen)` — the undo.
  - On the DAO: `@Query` updates `setTime(id, dueDate, dueMinute, now)` and `setDuration(id, durationMinutes, now)`, each with `WHERE id = :id AND deletedAt IS NULL`, each also setting `updatedAt = :now`.

Why not `TaskRepository.update(task)`: it writes a whole snapshot, so a drag would clobber a title edited elsewhere between the read and the write, and it cascades list and heading to subtasks — neither is wanted when only the clock moved.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun aRescheduleSetsTheDayAndTheMinuteAndReturnsTheOldOnes()
@Test fun aRescheduleLeavesTheTitleAndTheLengthAlone()
@Test fun aResizeSetsOnlyTheLength()
@Test fun aRescheduleOfAMissingOrDeletedTaskReturnsNullAndWritesNothing()
@Test fun putBackRestoresTheDayTheMinuteAndTheLength()
/** An untimed task is the Anytime strip's case: null minute in, a real one out. */
@Test fun schedulingATaskThatHadNoTimeReturnsANullMinute()
@Test fun aRescheduleBumpsUpdatedAtSoASyncPicksItUp()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.TaskRepositoryTest`
Expected: FAIL — `reschedule` unresolved. **Wake the phone first** (see "Running the tests" below).

- [ ] **Step 3: Add the two DAO queries and the three repository methods.**

- [ ] **Step 4: Run them and watch them pass, then the unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS. `FakeTaskDao` in `TodayViewModelTest.kt` will need the two new members — it has needed one on every DAO change so far.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/androidTest/java/cz/olda/tasks/data app/src/test/java/cz/olda/tasks/ui/today
git commit -m "feat: a reschedule and a resize that hand back what they replaced"
```

---

### Task 3: The grid draws, and the switch works

The payoff task: the ruler, the blocks, the now line, and a Day segment that is no longer grey. Read-only — every gesture is a later task.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/DayGrid.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/DayBlock.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/ViewSwitch.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/SettingsRepository.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayGridTest.kt`
- Test: `app/src/test/java/cz/olda/tasks/ui/today/TodayViewModelTest.kt` (new cases)

**Interfaces:**
- Consumes: `DayLayout`, `PlacedBlock`, `layOutDay`, `TimedTask` (Task 1); `TaskRepository.observeDayIncludingDone` (half one).
- Produces:
  - `const val HourHeight: Dp = 32.dp` in `DayGrid.kt`
  - `data class DayBlockRow(val block: PlacedBlock, val task: TaskWithList)` — the layout plus what to write on it
  - `@Composable fun DayGrid(window: DayWindow, rows: List<DayBlockRow>, slots: List<FreeSlot>, nowMinute: Int?, onOpenTask: (Long) -> Unit, modifier: Modifier = Modifier)` — `nowMinute` null on a day that is not today
  - `@Composable fun ViewSwitch(dayShown: Boolean, onShowDay: (Boolean) -> Unit, modifier: Modifier = Modifier)`
  - `TodayState.dayShown: Boolean`, `TodayState.dayLayout: DayLayout?`, `TodayState.dayRows: List<DayBlockRow>`
  - `TodayViewModel.setDayShown(shown: Boolean)`
  - `SettingsRepository.DAY_VIEW = "dayView"` (default false, so Today opens as it does today)
- Strings: `grid_block_range` (`%1$s–%2$s`), `grid_block_label` (`%1$s · %2$s` — range, list), `view_day_unavailable` **deleted**.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// TodayViewModelTest - pure, with FakeTaskDao
@Test fun theViewStartsAsTheList()                       // dayShown false by default
@Test fun theChosenViewIsRemembered()                    // setDayShown(true) -> settings key written, state follows
@Test fun theChosenViewIsSharedWithARestart()            // a second ViewModel over the same settings opens on Day
@Test fun theLayoutCoversEveryTimedTaskOfTheDay()        // 3 timed + 1 untimed -> 3 rows
@Test fun aDoneTaskIsStillInTheLayout()
@Test fun aHiddenRepeatIsStillInTheLayout()              // hideRepeats on -> the block is still there
@Test fun anUntimedTaskIsNotABlock()
/** Phase 3's promise, which the new setting goes through the same `combine` as: the view is a
 *  view, so switching it must not move the week dots or the done count. */
@Test fun switchingTheViewLeavesTheWeekDotsAndTheDoneCountAlone()

// DayGridTest - device
@Test fun theDaySegmentCanBeTapped()                     // no longer disabled
@Test fun tappingDayShowsTheGridAndTappingListBringsTheRowsBack()
@Test fun theRulerIsLabelledEveryTwoHours()              // "08", "10" ... "20" present
@Test fun aTimedTaskIsABlockWithItsRangeAndItsList()     // tag "grid-block-$id", text "10:30–11:30", "Práce"
/** The spec: a floored block "never lies about what it is" - the label is the true range. */
@Test fun aFlooredBlocksLabelShowsItsTrueRange()         // a 15:00 task 15 min long reads "15:00–15:15"
@Test fun aDoneBlockIsStruckThroughAndStillThere()
@Test fun theNowLineIsOnTodayAndNotOnAnotherDay()        // tag "grid-now"
@Test fun tappingABlockOpensTheTask()
@Test fun theRulerStretchesForAnEarlyTask()              // a 06:30 task -> "06" is on the ruler
@Test fun theGridAndTheStripAndTomorrowFitWithoutScrolling() {
    // the Tomorrow row's bounds are inside the root's, with the grid shown
}
@Test fun theSwitchIsShownOnADayThatIsNotToday()
@Test fun backToTodayAndTheSwitchAreBothReachable()      // the two stopped sharing a slot
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.ui.today.*"`, then `...-Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.today.DayGridTest`
Expected: FAIL — `DayGrid` does not exist, `ViewSwitch` takes no arguments.

- [ ] **Step 3: Build the pieces.**

- `DayBlock`: a box tinted and outlined in `parseHex(listColorHex)`, the title on one line, the range and list name under it from `grid_block_label`, struck through and dimmed when `task.done` (`TextDecoration.LineThrough`, as `TaskRow` already does). Tagged `grid-block-${task.id}`.
- `DayGrid`: a `Box` whose height is `(window.endMinute - window.startMinute) / 60f * HourHeight`, the hour labels down the left every two hours, each block offset by `(drawnStartMinute - window.startMinute)` converted at `HourHeight`, width `1f / columns` and offset `column / columns`. The now line is an `nowMinute`-positioned rule tagged `grid-now`, drawn only when `nowMinute != null`.
- `TodayViewModel`: build `dayRows` from `observeDayIncludingDone` — the same read half one's free time already uses, so no new query — and `dayLayout` from `layOutDay` with `dayWindow`. Add the `DAY_VIEW` setting to the pins `combine` beside `HIDE_REPEATS`.
- `TodayScreen`: the switch always drawn; the grid replaces the list body when `dayShown`. "Back to today" moves out of the switch's slot.

- [ ] **Step 4: Run everything.**

Run: the two commands from Step 2, then `gradlew.bat testDebugUnitTest`, then `...class=cz.olda.tasks.ui.today.TodayScreenTest`.
Expected: PASS — **`TodayScreenTest`'s `theViewSwitchShowsListWithDayDisabled` will fail and must be rewritten**, since Day is no longer disabled. That is the one existing test this task is allowed to change.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks app/src/main/res/values/strings.xml app/src/test app/src/androidTest
git commit -m "feat: the Day view draws the day"
```

---

### Task 4: The furniture round the grid

Free slots, the overdue banner, the Anytime strip and the folded repeats row — everything the mockups show that is not a block.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/FreeSlotBand.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/AnytimeStrip.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/OverdueBanner.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayGrid.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayFurnitureTest.kt`

**Interfaces:**
- Consumes: `FreeSlot`, `SMALLEST_OFFERED_SLOT_MINUTES` (Task 1); `DayGrid`, `HourHeight` (Task 3); `formatLength` from `ui/task/LengthPickerSheet.kt` (half one); `DaySections.overdue`/`.anytime`/`.hiddenRepeats`.
- Produces:
  - `@Composable fun FreeSlotBand(slot: FreeSlot, modifier: Modifier = Modifier)` — tagged `grid-slot-${slot.startMinute}`
  - `@Composable fun AnytimeStrip(tasks: List<TaskWithList>, onOpenTask: (Long) -> Unit, modifier: Modifier = Modifier)` — chips tagged `anytime-chip-${task.id}`, wrapping with `FlowRow`
  - `@Composable fun OverdueBanner(tasks: List<TaskWithList>, onOpenTask: (Long) -> Unit, onToggleDone: (Long) -> Unit, modifier: Modifier = Modifier)` — tagged `grid-overdue`
- Strings: `grid_slot_label` (`Free · %1$s`), `grid_slot_drop` (`drop a task here`), `grid_anytime` (`Anytime · drag into free time`).

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun aGapIsADashedSlotSayingHowLongItIs()          // "Free · 2 h 30" and "drop a task here"
@Test fun aGapShorterThanFifteenMinutesIsPlainSpace()   // two blocks 10 min apart -> no slot tag between them
/** Review Focus 1. */
@Test fun aDayOfUntimedTasksStillDrawsTheGrid()         // ruler present, one whole-window slot, chips below
@Test fun theDaysUntimedTasksAreChipsUnderTheGrid()
@Test fun anUntimedTaskFromAnotherDayIsNotInTheStrip()  // "this day's untimed tasks, not every undated task"
@Test fun tappingAnAnytimeChipOpensTheTask()
@Test fun overdueSitsAboveTheGridAndNotInIt()           // grid-overdue's bottom is above the ruler's top
@Test fun overdueIsAbsentOnADayThatIsNotToday()
@Test fun aHiddenRepeatKeepsItsBlockAndLeavesNoSlotThere()
@Test fun theFoldedRepeatsRowSitsBesideTheStrip()       // tag "folded-repeats" present in Day view
@Test fun theFoldedRowStillCountsAndStillOpens()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.today.DayFurnitureTest`
Expected: FAIL — `FreeSlotBand` does not exist.

- [ ] **Step 3: Build them.**

The slot band is a dashed outline (`Stroke` with a `PathEffect.dashPathEffect`) positioned in the grid exactly as a block is. The strip uses `FlowRow` so it wraps. The overdue banner reuses `TaskRow` inside a tinted container.

- [ ] **Step 4: Run it, then both suites.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`, then `...class=cz.olda.tasks.ui.today.TodayScreenTest`.
Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today app/src/main/res/values/strings.xml app/src/androidTest
git commit -m "feat: free slots, the overdue banner and the Anytime strip"
```

---

### Task 5: The day in miniature

The glance bar changes meaning in Day view: the same hours on one line, each task a mark in its list's colour, with the now marker on it.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/DayGlance.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayGlanceTest.kt` (new cases; create if absent)

**Interfaces:**
- Consumes: `DayLayout`, `PlacedBlock` (Task 1); `DayBlockRow` (Task 3).
- Produces: `DayGlance` gains `layout: DayLayout? = null`, `rows: List<DayBlockRow> = emptyList()` and `nowMinute: Int? = null`. When `layout` is non-null it draws the miniature in place of the per-list split bar; the done count and the free number below it do not change.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun theBarIsTheListSplitInListView()              // tag "glance-bar" still, unchanged
@Test fun theBarIsTheDayInMiniatureInDayView()          // tag "glance-miniature"
@Test fun eachTimedTaskIsAMarkOnTheMiniature()          // 3 timed -> 3 marks
@Test fun theNowMarkerIsOnTheMiniatureOnTodayOnly()
@Test fun theDoneCountAndTheFreeNumberAreTheSameInBothViews()
@Test fun theMiniatureUsesTheSameWindowAsTheGrid()      // a 06:30 task -> its mark is at the very left
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.today.DayGlanceTest`
Expected: FAIL — no `glance-miniature`.

- [ ] **Step 3: Add the miniature.**

One `Canvas` the width of the bar, each block a rect at `(drawnStartMinute - window.startMinute) / window.length` of the width, in `parseHex(listColorHex)`. Its `contentDescription` lists the blocks by time, so a screen reader gets what the picture shows.

- [ ] **Step 4: Run it, then both suites.** Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today app/src/androidTest
git commit -m "feat: the glance bar becomes the day in miniature"
```

**The read-only Day view is complete here.** Tasks 6–8 add the gestures. If Olda wants to live with it for a few days before they land, this is the place to stop.

---

### Task 6: Dragging to set a time

Long-press to lift, drop to schedule, and an undo — the gesture the whole view is for.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/DropTarget.kt` — pure geometry, no Compose imports, so `DropTargetTest` runs on the PC
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/DayDragState.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/today/day/RescheduleUndo.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayGrid.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayBlock.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/AnytimeStrip.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/cz/olda/tasks/ui/today/day/DropTargetTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayDragTest.kt`

**Interfaces:**
- Consumes: `TaskRepository.reschedule`, `putBack`, `TaskWhen` (Task 2); `DayLayout`, `FreeSlot` (Task 1); `HourHeight` (Task 3); `rememberCompletionUndo` in `ui/components/CompletionUndo.kt` as the pattern.
- Produces:
  - In `DropTarget.kt`: `const val SNAP_MINUTES = 5` and `fun minuteAt(offsetY: Float, hourHeightPx: Float, window: DayWindow): Int` — pure, snapped to `SNAP_MINUTES` and clamped to the window. Takes `Float`, not `Dp`, so the file needs no Compose import and the test needs no device.
  - `class DayDragState` — `liftedTaskId: Long?`, `thumbY: Float`, `fun lift(id: Long)`, `fun moveTo(y: Float)`, `fun abandon()`, `val litSlot: FreeSlot?`
  - `@Composable fun rememberRescheduleUndo(onReschedule: (Long, Int) -> Unit, onPutBack: (Long, TaskWhen) -> Unit): (Long, Int) -> Unit`
  - `TodayViewModel.reschedule(id: Long, minute: Int)` and `TodayViewModel.putBack(id: Long, previous: TaskWhen)`
- Strings: `task_rescheduled` (`Moved to %1$s`), reusing the existing `undo`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// DropTargetTest - pure
@Test fun theTopOfTheGridIsTheWindowStart()
@Test fun aDropIsSnappedToFiveMinutes()                 // y for 10:03 -> 605
@Test fun aDropAboveTheGridIsTheWindowStart()
/** Review Focus 3. */
@Test fun aDropAtTheVeryBottomStaysInsideTheDay()       // never > window.endMinute, never > 24*60

// DayDragTest - device
@Test fun aLongPressLiftsTheBlock()                     // tag "grid-block-$id-lifted"
@Test fun droppingSetsTheTimeToWhereItWasDropped()
@Test fun droppingSetsTheDayToTheDayTheGridShows()      // on a day that is not today
/** Review Focus 4. */
@Test fun aDragReleasedOutsideTheGridChangesNothing()
@Test fun backMidDragPutsTheBlockBack()
@Test fun aDropOnTheHourRulerChangesNothing()
@Test fun aDropOnTopOfAnotherBlockIsAllowedAndBothAreDrawn()
@Test fun aFreeSlotLightsUpWhileTheThumbIsOverIt()      // tag "grid-slot-$start-lit"
/** Review Focus 5. */
@Test fun schedulingAnUntimedTaskKeepsItsLength()       // 90-minute chip dropped -> still 90
@Test fun draggingAChipOutOfTheStripSchedulesIt()
@Test fun aDropOffersAnUndoThatPutsTheOldTimeBack()
@Test fun aDropOnADayThatIsNotTodayAlsoOffersTheUndo()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.ui.today.day.*"`, then `...class=cz.olda.tasks.ui.today.DayDragTest`
Expected: FAIL — `minuteAt` unresolved.

- [ ] **Step 3: Build the gesture.**

`detectDragGesturesAfterLongPress` on the block and on the chip, both reporting into one `DayDragState` the grid owns. A lifted block draws with a shadow and fires `performHapticFeedback(LongPress)`, as `docs/design.md`'s Motion section asks. Release inside the grid calls the undo-wrapped reschedule; release anywhere else calls `abandon()`. Back mid-drag is a `BackHandler(enabled = liftedTaskId != null)` that calls `abandon()`.

- [ ] **Step 4: Run them, then both whole suites.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`, then a full `gradlew.bat connectedDebugAndroidTest`.
Expected: PASS. A failure count that moves between two identical device runs is the phone, not the code.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today app/src/main/res/values/strings.xml app/src/test app/src/androidTest
git commit -m "feat: drag a task to a time, and undo it"
```

---

### Task 7: The lower edge resizes

The third way in to a length, and the one the grid invites.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayBlock.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DropTarget.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/RescheduleUndo.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/cz/olda/tasks/ui/today/day/DropTargetTest.kt` (new cases)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayResizeTest.kt`

**Interfaces:**
- Consumes: `TaskRepository.resize`, `putBack` (Task 2); `minuteAt`, `SNAP_MINUTES`, `rememberRescheduleUndo`'s file (Task 6).
- Produces:
  - In `DropTarget.kt`, beside `minuteAt`: `const val MIN_LENGTH_MINUTES = 5` and `fun lengthFromDrag(startMinute: Int, edgeMinute: Int): Int` — pure, snapped and floored at `MIN_LENGTH_MINUTES`.
  - `@Composable fun rememberResizeUndo(onResize: (Long, Int) -> Unit, onPutBack: (Long, TaskWhen) -> Unit): (Long, Int) -> Unit`
  - `TodayViewModel.resize(id: Long, durationMinutes: Int)`
- Strings: `task_resized` (`Now %1$s long`).

- [ ] **Step 1: Write the failing tests.**

```kotlin
// DropTargetTest
@Test fun draggingTheEdgeDownMakesItLonger()
@Test fun aResizeIsSnappedToFiveMinutes()
@Test fun draggingTheEdgeAboveTheStartFloorsAtFiveMinutes()   // never 0, never negative

// DayResizeTest - device
@Test fun aBlockHasAGrabHandleOnItsLowerEdge()               // tag "grid-block-$id-resize"
@Test fun draggingTheHandleWritesTheLength()
@Test fun aFlooredShortBlockStillHasAGrabbableHandle()        // a 15-minute block
/** Review Focus 3. */
@Test fun aResizePastTheWindowEndStretchesIt()                // 19:30 + drag past 20:00 -> ruler shows 21
@Test fun aResizeOffersAnUndoThatPutsTheOldLengthBack()
@Test fun aResizeDoesNotMoveTheBlocksStart()
@Test fun aResizeChangesTheFreeNumber()                       // the glance line follows
```

- [ ] **Step 2: Run them and watch them fail.** Expected: FAIL — no resize handle.

- [ ] **Step 3: Add the handle and the writer.**

A handle inside the block's bottom edge, at least 44 dp of touch target even on a floored block (it may overhang the drawn box; the block itself stays its drawn height).

- [ ] **Step 4: Run them, then both whole suites.** Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks app/src/main/res/values/strings.xml app/src/test app/src/androidTest
git commit -m "feat: drag a block's lower edge to set how long it takes"
```

---

### Task 8: The morph between the views

`docs/design.md` asks for a morph rather than a cut: each row becomes its block.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayGrid.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/ViewMorphTest.kt`

**Interfaces:**
- Consumes: `AppMotion.spatial()`, `LocalAnimationsEnabled` from `ui/theme/`.
- Produces: nothing new; the switch's two bodies are wrapped in a shared-element transition keyed on the task id.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun switchingToDayEndsWithTheGridShown()
@Test fun switchingBackEndsWithTheRowsShown()
@Test fun aTaskIsOnScreenThroughoutTheSwitch()        // its tag never disappears between the two states
/** The project's standing rule: with animations off everything still works. */
@Test fun withAnimationsOffTheSwitchStillChangesTheView()
@Test fun switchingTwiceQuicklyLandsOnTheSecondChoice()
```

- [ ] **Step 2: Run them and watch them fail.** Expected: FAIL — the bodies cut.

- [ ] **Step 3: Add the morph.**

`LookaheadScope` with `Modifier.animateBounds` on each task, at `AppMotion.spatial()`. When `LocalAnimationsEnabled.current` is false, cross-fade instead — the existing convention in `TaskDetailScreen` and `QuickAddChips`.

- [ ] **Step 4: Run it, then both whole suites, then install.**

Run: the class, then `gradlew.bat testDebugUnitTest`, then a full `gradlew.bat connectedDebugAndroidTest`, then `gradlew.bat installDebug`.
Expected: PASS.

- [ ] **Step 5: On the phone.**

Restore his database, then check: the Day segment switches and is still on Day after a restart; a 10:30 meeting is a block at 10:30 with its range on it; a done task is struck through and still there; the gaps are dashed and say how long they are; long-press a block and drop it at 15:00 — it moves, and the snackbar's Undo puts it back; drag a chip out of Anytime into a gap; drag a block's lower edge and watch "free" change.

- [ ] **Step 6: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today app/src/androidTest
git commit -m "feat: the rows morph into their blocks"
```

---

## Running the tests

Every device run on this phone needs **both** of these, and his value put back afterwards:

```bash
adb shell settings put system screen_off_timeout 1800000
adb shell input keyevent KEYCODE_WAKEUP
# ... run ...
adb shell settings put system screen_off_timeout 600000
```

A dozing phone fails every Compose test as "No compose hierarchies found", which reads exactly like a broken change. `adb` is at `~/AppData/Local/Android/Sdk/platform-tools/adb.exe` and is not on PATH; the app is `cz.olda.tasks` (`cz.olda.doday` in `pm list` is a different app of his). Back up `databases/tasks.db` with `adb exec-out run-as`, never `adb shell cat`, and in Git Bash export `MSYS_NO_PATHCONV=1` before any `adb push`.

---

## Self-review notes

**Spec coverage.** The grid, the ruler, blocks to scale, done tasks drawn quietly → Task 3. The window and its stretch → Tasks 1 and 3. Fits without scrolling → Task 3's `theGridAndTheStripAndTomorrowFitWithoutScrolling`. Free slots and the 15-minute floor → Tasks 1 and 4. Overdue above the grid, the Anytime strip, "untimed not undated", hidden repeats keeping their time and the folded row moving → Task 4. The miniature bar → Task 5. Long-press, drop, snap, overlap allowed, abandonment, undo → Task 6. The lower-edge resize → Task 7. The morph, the live switch, the remembered view, the switch on every day → Tasks 3 and 8. Block floor and side-by-side → Task 1. Dropping on another day is a spec non-goal for this half and has no task.

**Where the Review Focus items live.** 1 → Task 1 `aDayWithNoTimedTasksIsOneFreeSlot`, Task 4 `aDayOfUntimedTasksStillDrawsTheGrid`. 2 → Task 1 `threeOverlappingTasksEachTakeAThird`, `aFourthOverlapDoesNotPushAnyoneOut`. 3 → Task 6 `aDropAtTheVeryBottomStaysInsideTheDay`, Task 7 `aResizePastTheWindowEndStretchesIt`. 4 → Task 6's three abandonment tests. 5 → Task 6 `schedulingAnUntimedTaskKeepsItsLength`.

**Three defects this review found in the plan itself, and fixed.** `minuteAt` had a test file and no file to live in — `DropTarget.kt` is now created in Task 6 and modified in Task 7, and it takes `Float` rather than `Dp` so it stays testable on the PC. Two spec lines had no test: "the block never lies about what it is" (a floored block's label must read its true range) and Phase 3's promise that the week dots and the done count are untouched by a view choice, which matters because the new setting goes through the same `combine`. Both now have one.

**One thing this plan pins that the spec left open, and why it matters most.** `mergedBusy` is lifted out of `freeMinutes` in Task 1 so the dashed slots and the glance line's number come from the same merge. The spec demands they "always agree"; two separate traversals would have been the obvious implementation and the slowest disagreement to notice.

**Order.** Task 1 is pure and everything consumes it. Task 2 is independent of it and could run in parallel. Tasks 3–5 build the read-only view and each is visible on the phone. Tasks 6–8 need 1, 2 and 3 together. The split at Task 5 is deliberate: the view is complete and useful there, and the gestures are the risky half.

**Proportion.** Spec's half two about 170 lines, plan about 400 including the header, the pinned-decisions table and these notes. Code blocks are test names and assertions; the only prose algorithm is Task 1's cluster-and-column walk, which the signature does not determine, and the only pinned numbers are the six in the table above.
