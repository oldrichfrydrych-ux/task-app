# Task lengths — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A task can be given a length — on task detail, by typing it, or by tapping a chip — and Today says how much of the day is still free.

**Architecture:** `durationMinutes` has been on the task table since version 1 and nothing writes it, so this is plumbing rather than schema: the DAO's editable-column list, the repository's `add`, a picker on task detail, a pattern family in the Phase 2 parser, a chip in quick-add, and one number in the glance line. The free-time sum is a pure function over the day's tasks, so it is tested on the PC.

**Tech Stack:** Kotlin, Room, Jetpack Compose, Material 3, JUnit 4, Compose UI tests. **No new libraries, no schema change.**

**Spec:** `docs/superpowers/specs/2026-11-29-day-view-design.md` — the "Half one: lengths" and ""2 h 30 free"" sections, and "What half one has to touch underneath".

## Global Constraints

- Package `cz.olda.tasks`, minimum SDK 29, one `app` module. **No new libraries. No database change** — `TaskEntity.durationMinutes: Int?` exists and is unused.
- **A task without a length counts as 30 minutes**, which `docs/design.md` fixes.
- **Bare `na hodinu` is not recognised.** Olda's call on 29 November: *hodina* also means a lesson, and his titles are full of it. Every Czech form that stays carries an explicit quantity — a number, or *půl*. English keeps `for an hour`, because *hour* has no twin.
- Code identifiers in English, every user-facing string in `res/values/strings.xml`, no `values-cs`.
- `data/` stays free of `android.*` and of `Context`; `DataLayerIsPlatformFreeTest` enforces it on every unit-test run.
- **New DAO members break `FakeTaskDao` and `FakeSettingDao`, which live inside `app/src/test/.../ui/today/TodayViewModelTest.kt`.** Run `testDebugUnitTest` beside every device command; this bit five times during Phase 4.
- **Olda's 31 real tasks, no destructive migration.** Back up with `adb exec-out` before every device-test run and restore afterwards; the phone is not charging, so raise `screen_off_timeout` for a long run and **put his 600000 back**.
- Commands (Windows: `gradlew.bat`): `testDebugUnitTest`; `connectedDebugAndroidTest`, one class with `-Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.X`; `installDebug`.
- Commit at the end of every task, then push.

## Review Focus

1. **A length on a task with no time.** Most of his tasks have no time at all. A length on one of those must be stored and shown, and must not count against the day's free time — there is no span to subtract. → Task 5.
2. **`na` inside an ordinary title.** It is one of the commonest words in Czech and new to this parser. `Zavolat na úřad`, `jít na hodinu klavíru`, `koupit na víkend` must come through with every word intact. → Task 3.
3. **Clearing a length.** Picking None, or tapping the highlight in quick-add, must actually write null rather than leaving the old value — the Phase 3 repeat row had exactly this bug. → Tasks 2 and 4.
4. **An overbooked day.** Tasks overlapping, or one running past 20:00: free time must floor at zero and never go negative or wrap. → Task 5.
5. **A done task still occupies its hour**, and the glance line's "2 of 7 done" must not move when lengths arrive. → Task 5.

---

### Task 1: Lengths reach the database

The column exists; nothing can write it. Three places assume it is not there.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt`
- Modify: `app/src/test/java/cz/olda/tasks/ui/today/TodayViewModelTest.kt` (the fakes)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/TaskRepositoryTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `TaskDao.updateEditable` and `updateEditableAndFollow` gain `durationMinutes: Int?` in their column list and parameters, positioned after `recurrence`.
  - `TaskRepository.add(..., durationMinutes: Int? = null)` — defaulted, so no existing caller changes.
  - `TaskRepository.update(task)` carries `task.durationMinutes` through.
  - `TaskDao.observeDayIncludingDone(epochDay: Long): Flow<List<TaskWithList>>` — every task on a day, **done ones included**, which `observeDueBetween` filters out. The grid needs it in half two; the free-time sum needs it now.

- [ ] **Step 1: Write the failing tests.**

In `TaskRepositoryTest.kt`:

```kotlin
@Test fun aLengthIsStoredAndComesBack() = runBlocking {
    val id = repo.add("Zavolat zubaři", inbox, null, null, 4, durationMinutes = 45)
    assertEquals(45, repo.getTask(id)!!.durationMinutes)
}

@Test fun aTaskWithNoLengthHasNone() = runBlocking {
    assertNull(repo.getTask(add("Zavolat zubaři"))!!.durationMinutes)
}

/** Review Focus 3: the Phase 3 repeat row had exactly this bug. */
@Test fun aLengthCanBeChangedAndCleared() = runBlocking {
    val id = repo.add("Zavolat zubaři", inbox, null, null, 4, durationMinutes = 45)
    repo.update(repo.getTask(id)!!.copy(durationMinutes = 90))
    assertEquals(90, repo.getTask(id)!!.durationMinutes)
    repo.update(repo.getTask(id)!!.copy(durationMinutes = null))
    assertNull("None must write null, not leave the old value", repo.getTask(id)!!.durationMinutes)
}

@Test fun editingATaskDoesNotDisturbItsLength() = runBlocking {
    val id = repo.add("Zavolat zubaři", inbox, null, null, 4, durationMinutes = 45)
    repo.update(repo.getTask(id)!!.copy(title = "Zavolat zubaři dnes"))
    assertEquals(45, repo.getTask(id)!!.durationMinutes)
}

@Test fun theDayCanBeReadWithItsDoneTasks() = runBlocking {
    val open = repo.add("Otevřený", inbox, today, 600, 4)
    val done = repo.add("Hotový", inbox, today, 540, 4)
    repo.setDone(done, true)

    val all = db.taskDao().observeDayIncludingDone(today.toEpochDay()).first().map { it.task.id }

    assertTrue("the open one", all.contains(open))
    assertTrue("and the done one, which observeDueBetween hides", all.contains(done))
}
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.TaskRepositoryTest`
Expected: FAIL — `add` has no such parameter, `observeDayIncludingDone` does not exist.
**Back up his database first** (Global Constraints).

- [ ] **Step 3: Add the column to the write path and the new read.**

`durationMinutes` into `updateEditable`'s SQL and parameters and into `updateEditableAndFollow`'s pass-through; a defaulted parameter on `TaskRepository.add` written into the `TaskEntity`; `task.durationMinutes` into `update`. `observeDayIncludingDone` mirrors `observeDueBetween`'s join and ordering without the `done = 0` clause.

- [ ] **Step 4: Run them and watch them pass, then the unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS. **`FakeTaskDao` needs the changed signature and the new member** or the JVM suite will not compile.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/test app/src/androidTest
git commit -m "feat: a task can be given a length, and a day can be read with its done tasks"
```

---

### Task 2: The Length row on task detail

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/task/LengthPickerSheet.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/task/TaskDetailScreen.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/task/TaskDetailViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/task/LengthPickerSheetTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/task/TaskDetailScreenTest.kt` (new cases)

**Interfaces:**
- Consumes: `TaskRepository.update` carrying the length (Task 1).
- Produces:
  - `val LengthChoices: List<Int> = listOf(15, 30, 45, 60, 90, 120)` in `LengthPickerSheet.kt`.
  - `@Composable fun LengthPickerSheet(current: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit)` — the same shape as `RepeatPickerSheet`, with `LengthPickerContent` stateless beside it for the tests.
  - `fun formatLength(minutes: Int): String` — "15 min", "30 min", "1 h", "1 h 30", "2 h".
  - `TaskDetailViewModel.setLength(minutes: Int?)`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// LengthPickerSheetTest
@Test fun itOffersNoneAndTheSixLengths()
@Test fun theCurrentLengthIsMarked()
@Test fun pickingALengthReportsItsMinutes()
/** Review Focus 3. */
@Test fun pickingNoneReportsNull()
@Test fun lengthsAreWrittenAsHoursAndMinutes() {
    assertEquals("15 min", formatLength(15))
    assertEquals("1 h", formatLength(60))
    assertEquals("1 h 30", formatLength(90))
    assertEquals("2 h", formatLength(120))
}

// TaskDetailScreenTest
@Test fun theLengthRowShowsNoneWhenThereIsNoLength()
@Test fun theLengthRowShowsTheLengthWhenThereIsOne()
@Test fun tappingTheLengthRowOpensThePicker()
```

The detail screen already scrolls and two Phase 3 tests needed `performScrollTo()` — the Repeat row pushed the subtask section below the fold on a short phone, and a Length row above it pushes further. Expect to need it here.

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.task.LengthPickerSheetTest`
Expected: FAIL — `LengthPickerSheet` does not exist. **Back up the database first.**

- [ ] **Step 3: Build the sheet and the row.**

Modelled on `RepeatPickerSheet`: a `ModalBottomSheet` wrapping stateless content, one row per choice plus None, the current one marked. The Length row sits next to Repeat on task detail and shows `formatLength` or the None string.

- [ ] **Step 4: Run both classes and the unit suite.**

Run: the command above, then `...class=cz.olda.tasks.ui.task.TaskDetailScreenTest`, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/task app/src/main/res/values/strings.xml app/src/androidTest/java/cz/olda/tasks/ui/task
git commit -m "feat: a Length row on task detail"
```

---

### Task 3: The parser understands lengths

A new pattern family beside `RecurrencePatterns`, and the one place Olda's own judgement is already recorded: no bare `na hodinu`.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/parser/DurationPatterns.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/parser/ParsedInput.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/parser/QuickAddParser.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/parser/DurationPatternsTest.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/parser/ParserNegativeCasesTest.kt` (new cases)

**Interfaces:**
- Consumes: the `Candidate` / `wordPattern` / folding machinery already in `data/parser/`.
- Produces:
  - `TokenKind.DURATION`.
  - `ParsedInput.durationMinutes: Int? = null`.
  - `internal fun durationCandidates(folded: String): List<Candidate>` in `DurationPatterns.kt`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// DurationPatternsTest — Czech, every form carrying a quantity
@Test fun minutesInCzech()            // "na 45 minut", "na 45 min", "na 20 minut" -> 45, 45, 20
@Test fun hoursInCzech()              // "na 2 hodiny", "na 3 hodiny" -> 120, 180
@Test fun halvesInCzech()             // "na pul hodiny" -> 30; "na hodinu a pul" -> 90
@Test fun withoutDiacritics()         // "na půl hodiny" and "na pul hodiny" agree
@Test fun theLongestFormWins()        // "na hodinu a pul" is 90, never 60 plus stray words
// English
@Test fun minutesInEnglish()          // "for 45 minutes", "for 45 min" -> 45
@Test fun hoursInEnglish()            // "for an hour" -> 60; "for two hours" -> 120
@Test fun halfAnHourInEnglish()       // "for half an hour" -> 30
// The phrase leaves the title
@Test fun theLengthIsTakenOutOfTheTitle() {
    assertEquals("Zavolat na úřad", parse("Zavolat na úřad na 30 minut").title)
}
```

```kotlin
// ParserNegativeCasesTest — Review Focus 2, the reason Olda dropped the vague forms
@Test fun bareNaHodinuIsNotALength() {
    val parsed = parse("jít na hodinu klavíru")
    assertNull(parsed.durationMinutes)
    assertEquals("jít na hodinu klavíru", parsed.title)
}
@Test fun naInsideAnOrdinaryTitleIsLeftAlone() {
    listOf("Zavolat na úřad", "koupit na víkend", "přesunout na hodinu H", "pohlídat děti na hodinu")
        .forEach { line ->
            val parsed = parse(line)
            assertNull(line, parsed.durationMinutes)
            assertEquals(line, parsed.title)
        }
}
@Test fun aBareNumberIsNotALength() =
    assertNull(parse("koupit 2 rohlíky").durationMinutes)
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.parser.DurationPatternsTest"`
Expected: FAIL — `DurationPatterns.kt` does not exist.

- [ ] **Step 3: Write the patterns.**

Every Czech form requires a quantity: a number, or *půl*. `na hodinu a půl` is matched before anything shorter, the way `RecurrencePatterns` sorts its weekdays longest-first. Wire `durationCandidates` into `QuickAddParser` beside the recurrence family so its range leaves the title and becomes a `DURATION` token.

- [ ] **Step 4: Run them and watch them pass, then the whole unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS — **including `QuickAddPhraseSuiteTest`**, the 100+ real phrases from his own tasks. If a phrase there changes meaning, the pattern is too greedy and the pattern is wrong, not the phrase.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data/parser app/src/test/java/cz/olda/tasks/data/parser
git commit -m "feat: quick-add understands how long a task takes"
```

---

### Task 4: The length chip in quick-add

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddChips.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddSheet.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt` (new cases)

**Interfaces:**
- Consumes: `ParsedInput.durationMinutes` (Task 3), `LengthPickerSheet` and `formatLength` (Task 2), `TaskRepository.add(..., durationMinutes)` (Task 1).
- Produces: `QuickAddViewModel.setLength(minutes: Int?)`, and `durationMinutes` on the sheet's state.

- [ ] **Step 1: Write the failing tests.**

```kotlin
@Test fun theLengthChipIsThereBeforeAnyLengthIsTyped()
@Test fun typingALengthShowsItOnTheChip()
@Test fun tappingTheChipOpensThePicker()
@Test fun pickingALengthShowsItOnTheChip()
/** Review Focus 3, and the lesson the repeat chip already learnt. */
@Test fun clearingTheLengthLeavesTheChipThereToSetItAgain()
@Test fun aSavedTaskCarriesItsLength()
@Test fun theLengthDoesNotComeBackInTheNextQuickAdd()
```

The chip is **always shown**, like the repeat chip: `QuickAddChips.kt` records why — a chip that appeared only once the parser found a value, and vanished when it was cleared, left nothing on screen to bring it back.

The quick-add tests type into a field, which is where this project's IME flake lives: a different test fails each run and always as a timeout, never an assertion. Re-run the class alone before believing a failure.

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.quickadd.QuickAddSheetTest`
Expected: FAIL — there is no length chip. **Back up the database first.**

- [ ] **Step 3: Add the chip and the picker.**

A `PoppingChip` beside the repeat one, tagged `chip-length`, reusing `LengthPickerSheet`. The ViewModel's saved-state key for the length is its own, as the repeat pin is — `QuickAddViewModel`'s state flow combines its keys in separate coroutines, so an emission can carry a new typed line beside a pin from before it changed.

- [ ] **Step 4: Run it and watch it pass, then the unit suite.**

Run: as Step 2, then `gradlew.bat testDebugUnitTest`.
Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/quickadd app/src/main/res/values/strings.xml app/src/androidTest/java/cz/olda/tasks/ui/quickadd
git commit -m "feat: a length chip in quick-add, tappable like the repeat one"
```

---

### Task 5: "2 h 30 free"

The number the Phase 1 look plan parked because it could not be computed without lengths.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/day/FreeTime.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/DayGlance.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/cz/olda/tasks/data/day/FreeTimeTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/TodayScreenTest.kt` (new cases)

**Interfaces:**
- Consumes: `TaskDao.observeDayIncludingDone` (Task 1).
- Produces:
  - `const val DAY_START_MINUTE = 8 * 60` and `const val DAY_END_MINUTE = 20 * 60`.
  - `data class Busy(val startMinute: Int, val lengthMinutes: Int)`.
  - `fun freeMinutes(busy: List<Busy>, windowStart: Int = DAY_START_MINUTE, windowEnd: Int = DAY_END_MINUTE): Int` — pure, so it runs on the PC.
  - `TodayState.freeMinutes: Int?` — null when the day has nothing to say.

- [ ] **Step 1: Write the failing tests.**

```kotlin
class FreeTimeTest {
    @Test fun anEmptyDayIsAllFree() = assertEquals(12 * 60, freeMinutes(emptyList()))

    @Test fun oneTaskTakesItsLength() =
        assertEquals(12 * 60 - 60, freeMinutes(listOf(Busy(10 * 60, 60))))

    /** Review Focus 4: overlapping tasks must not be counted twice. */
    @Test fun overlappingTasksAreCountedOnce() =
        assertEquals(12 * 60 - 90, freeMinutes(listOf(Busy(600, 60), Busy(630, 60))))

    @Test fun touchingTasksDoNotDoubleCount() =
        assertEquals(12 * 60 - 120, freeMinutes(listOf(Busy(600, 60), Busy(660, 60))))

    /** Review Focus 4: an overbooked day is zero free, never negative. */
    @Test fun anOverbookedDayHasNoFreeTimeRatherThanNegative() =
        assertEquals(0, freeMinutes(List(30) { Busy(DAY_START_MINUTE, 12 * 60) }))

    @Test fun timeOutsideTheWindowDoesNotCount() {
        assertEquals("before 08:00", 12 * 60, freeMinutes(listOf(Busy(6 * 60, 60))))
        assertEquals("after 20:00", 12 * 60, freeMinutes(listOf(Busy(21 * 60, 60))))
    }

    @Test fun aTaskStraddlingTheEdgeCountsOnlyTheInsidePart() =
        assertEquals(12 * 60 - 30, freeMinutes(listOf(Busy(7 * 60 + 30, 60))))
}
```

```kotlin
// TodayScreenTest
@Test fun theGlanceLineSaysHowMuchOfTheDayIsFree()
/** Review Focus 1: most of his tasks have no time, and those cannot occupy a span. */
@Test fun aTaskWithNoTimeDoesNotTakeUpTheDay()
/** Review Focus 5. */
@Test fun aDoneTaskStillTakesItsHour()
@Test fun theDoneCountIsUnchangedByLengths()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.day.FreeTimeTest"`
Expected: FAIL — `FreeTime.kt` does not exist.

- [ ] **Step 3: Implement `freeMinutes`.**

Clip each `Busy` to the window, merge the overlaps, subtract. A task with no time contributes nothing — it has no start to occupy. A task with no length counts as 30 minutes, which the caller applies when it builds its `Busy` list, so `freeMinutes` never has to know about nulls.

- [ ] **Step 4: Feed it from the day, and show it.**

`TodayViewModel` builds the `Busy` list from `observeDayIncludingDone` — **done and hidden tasks included**, which is the spec's rule: flipping the repeats chip must not move the free time. `DayGlance` shows it at the right of its line, beside "2 of 7 done".

- [ ] **Step 5: Run everything.**

Run: `gradlew.bat testDebugUnitTest`, then `...class=cz.olda.tasks.ui.today.TodayScreenTest`, then a full `gradlew.bat connectedDebugAndroidTest`.
Expected: PASS. A failure count that moves between two identical runs is the phone.

- [ ] **Step 6: On the phone.**

`installDebug`, restore his database, and check: a task given 45 minutes on detail keeps it; `koupit chleba na 20 minut` parses and the chip shows "20 min"; `Zavolat na úřad` still arrives whole; and the glance line's free time falls as lengths are added.

- [ ] **Step 7: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks app/src/main/res/values/strings.xml app/src/test app/src/androidTest
git commit -m "feat: Today says how much of the day is still free"
```

---

## Self-review notes

**Spec coverage.** The Length row and its picker → Task 2. The quick-add phrases, and the dropped vague ones → Task 3. The tappable chip → Task 4. "2 h 30 free", with done and hidden counting as taken → Task 5. The three things half one has to touch underneath — `updateEditable`'s column list, `add`'s signature, and a read that includes done tasks → Task 1. Edge-resizing is half two and named as such in the spec. Nothing in the "Half one" sections is unclaimed.

**Where the Review Focus items live.** 1 → Task 5's `aTaskWithNoTimeDoesNotTakeUpTheDay`. 2 → Task 3's `naInsideAnOrdinaryTitleIsLeftAlone` and `bareNaHodinuIsNotALength`, plus `QuickAddPhraseSuiteTest` standing behind them. 3 → Task 1's `aLengthCanBeChangedAndCleared`, Task 2's `pickingNoneReportsNull`, Task 4's `clearingTheLengthLeavesTheChipThereToSetItAgain`. 4 → Task 5's overlap and overbooked tests. 5 → Task 5's `aDoneTaskStillTakesItsHour`.

**One thing the spec leaves open that this plan pins.** `freeMinutes` takes a list of `Busy` rather than tasks, so the "no length means 30 minutes" rule is applied by the caller and the sum itself stays a pure interval problem. Half two's dashed free slots need the same merged intervals, so they will reuse this rather than compute gaps a second way — which is what stops the number and the slots disagreeing.

**Order.** Task 1 is the only one everything else needs. Tasks 3 and 5 are pure and run on the PC; 2 and 4 need the phone. Task 5 last, because it is the only visible payoff of this half and it wants the others in place to be worth looking at.

**Proportion.** Spec about 200 lines, plan about 230. Code blocks are test names and assertions; the only full bodies are `FreeTimeTest`'s, where the exact numbers are the specification.
