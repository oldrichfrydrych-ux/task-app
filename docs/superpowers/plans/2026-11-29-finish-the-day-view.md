# Finish the Day View Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the follow-ups both halves of the Day view left behind — the one spec promise the grid does not keep, five length phrases the parser silently drops, and the code-health and test items each half recorded as deferred.

**Architecture:** No new surfaces and no new state. The resize gesture gains a preview and an escape, matching the lift gesture it sits beside; `formatLength` moves to `ui/components` where its four callers can reach it without `ui/today` importing from `ui/task`; the rest is one regex family, one `when` branch and four tests that do not currently prove their names.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, Room. No new libraries.

**Spec:** `docs/superpowers/specs/2026-11-29-day-view-design.md` — "Half two: the grid" for the resize, the `na 45 minut` table in "Half one: lengths" for the parser.

**Where these came from.** Every item was recorded as a deferred minor or a ruling while the two halves were built, in the ledgers of `docs/superpowers/plans/2026-11-29-task-lengths.md` and `docs/superpowers/plans/2026-11-29-day-view-grid.md` (both ledgers are deleted now that their branches are merged; the reasoning survives in the commit messages of `7d15c54..b5146b0` and `627122f..af84c51`). Nothing here is new design.

## Global Constraints

- Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL, one `app` module. No new library or permission.
- No `android.*` imports and no `Context` in `data/` — `DataLayerIsPlatformFreeTest` walks that directory.
- Package `cz.olda.tasks`, minimum SDK 29. No dynamic colour.
- Code identifiers in English; **every user-facing string in `res/values/strings.xml`** — Task 3 exists because of this rule.
- Small files with one job each.
- With Android's "remove animations" on (`LocalAnimationsEnabled`), everything still works.
- Device runs need the phone idle and awake: `adb shell dumpsys activity activities | grep ResumedActivity` must say `bitpit.launcher`, then `settings put system screen_off_timeout 1800000` and `input keyevent KEYCODE_WAKEUP`, and his 600000 put back afterwards. `adb` is at `~/AppData/Local/Android/Sdk/platform-tools/adb.exe`; the app is `cz.olda.tasks`.

## Review Focus

1. **A resize abandoned while the preview is showing.** Back, or a release outside the grid, must put the edge back where it was *and* clear the preview — a stale preview would leave the block drawn at a length the task does not have. → Task 1 `backMidResizeLeavesNoPreviewBehind`.
2. **Two gestures at once.** A lift and a resize must not both be live: the grid already refuses a second lift, and a resize starting on a lifted block (or a lift starting mid-resize) must be refused the same way. → Task 1 `aResizeIsRefusedWhileABlockIsInTheAir`.
3. **A length phrase that is a prefix of a longer one.** `na 2 h` must not match inside `na 2 hodiny`, and `na pul hodiny` must still beat `na pulhodinu`. → Task 2 `theLongestFormStillWins`.
4. **A decimal phrase in Czech and English punctuation.** `na 1,5 hodiny` uses a comma and `for 1.5 hours` a point; each language's own separator must work and neither must swallow a following sentence. → Task 2 `decimalsUseEachLanguagesOwnSeparator`.
5. **A length string at a font scale that wraps.** `formatLength` moves into `strings.xml`, where a translator or a large font can make "1 h 30" longer than its chip; the chip must ellipsize rather than push the row. → Task 3 `aLongLengthStringDoesNotPushTheChipOffTheRow`.

---

### Task 1: A resize can be abandoned, and the edge follows the finger

The resize is the one gesture in the grid that cannot be taken back mid-flight and gives no feedback until it is over. The lift beside it does both.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayDragState.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/ResizeHandle.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/DayGrid.kt`
- Test: `app/src/test/java/cz/olda/tasks/ui/today/day/DayDragStateTest.kt` (create)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayResizeTest.kt` (new cases, and one existing test becomes real)

**Interfaces:**
- Consumes: `minuteAt`, `lengthFromDrag`, `SNAP_MINUTES`, `MIN_LENGTH_MINUTES` from `DropTarget.kt`; `DayDragState.minuteAtRoot`, `.liftedTaskId`, `.abandon()`; `PlacedBlock`.
- Produces, on `DayDragState`:
  - `val resizingTaskId: Long?` and `val previewLengthMinutes: Int?`, both null when no resize is in flight
  - `fun startResize(id: Long): Boolean` — false, and no state change, when a lift or another resize is already live
  - `fun previewResize(id: Long, lengthMinutes: Int)`
  - `fun endResize(id: Long): Int?` — the length to write, clearing the preview; null if this id is not the one resizing
  - `fun abandonResize()`
  - and `lift` refuses while `resizingTaskId != null`, the mirror of the existing refusal
- `DayGrid` draws a block at `previewLengthMinutes` when `resizingTaskId == block.id`.

- [ ] **Step 1: Write the failing state tests.**

```kotlin
// DayDragStateTest — pure, no Compose
@Test fun aResizeStartsAndReportsItsLength()        // startResize true, previewResize, endResize == that length
@Test fun endResizeClearsThePreview()               // resizingTaskId and previewLengthMinutes null afterwards
@Test fun abandonResizeWritesNothing()              // endResize after abandonResize returns null
@Test fun endResizeIgnoresAnIdThatIsNotResizing()
/** Review Focus 2. */
@Test fun aResizeIsRefusedWhileABlockIsInTheAir() {
    val drag = DayDragState()
    drag.lift(id = 1L, rootX = 0f, rootY = 0f, grabY = 0f)
    assertFalse(drag.startResize(2L))
    assertNull(drag.resizingTaskId)
}
@Test fun aLiftIsRefusedWhileAResizeIsInFlight()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.ui.today.day.*"`
Expected: FAIL — `startResize` unresolved.

- [ ] **Step 3: Add the resize state to `DayDragState`.**

The same shape as the lift: one id, refused while anything else is live, cleared by `abandonResize`.

- [ ] **Step 4: Write the failing device tests.**

```kotlin
// DayResizeTest
/** Review Focus 1. */
@Test fun backMidResizeLeavesNoPreviewBehind()      // Espresso.pressBack mid-drag; length unchanged, block back to its own height
@Test fun aResizeReleasedOutsideTheGridChangesNothing()
/** This one exists and is vacuous: it measures the block only after the write lands. */
@Test fun theBlockGrowsOnScreenAsItIsDragged()      // assert the block is taller *during* the drag, before `up()`
@Test fun theBlockReturnsToItsOwnHeightWhenAbandoned()
```

- [ ] **Step 5: Run them and watch them fail.**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.today.DayResizeTest`
Expected: FAIL — no preview, and Back does not cancel.

- [ ] **Step 6: Wire the preview and the escape.**

`ResizeHandle` calls `startResize` on drag start and bails out if refused, `previewResize` on each move with `lengthFromDrag`, `endResize` on release, and `abandonResize` from `onDragCancel`. `DayGrid`'s existing `BackHandler` is enabled for a resize as well as a lift and calls whichever is live. A release whose `minuteAtRoot` is null abandons rather than writing.

- [ ] **Step 7: Run both, then both whole suites.**

Run: Step 2's command, Step 5's command, then `gradlew.bat testDebugUnitTest` and a full `gradlew.bat connectedDebugAndroidTest`.
Expected: PASS. **A failure count that moves between two identical device runs is the phone** — check the foreground app before believing one.

- [ ] **Step 8: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today/day app/src/test/java/cz/olda/tasks/ui/today/day app/src/androidTest/java/cz/olda/tasks/ui/today
git commit -m "feat: a resize follows the finger, and can be taken back"
```

---

### Task 2: The five length phrases that silently fail

`na 2 h` is the sharpest: `TimePatterns` already accepts `v 15h` for a time, so the abbreviation is good enough for the clock but not for a length.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/parser/DurationPatterns.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/parser/DurationPatternsTest.kt` (new cases)
- Test: `app/src/test/java/cz/olda/tasks/data/parser/ParserNegativeCasesTest.kt` (new cases)

**Interfaces:**
- Consumes: `wordPattern`, `Candidate`, `TokenKind.DURATION`, the private `FOR` constant and the `String.minutes(perUnit)` helper already in `DurationPatterns.kt`.
- Produces: nothing new. The five phrases below start resolving to `ParsedInput.durationMinutes`.

**The phrases, and what each must mean:**

| He types | Minutes |
| --- | --- |
| `na 2 h`, `na 2h` | 120 |
| `na pulhodinu`, `na půlhodinu` | 30 |
| `na 1,5 hodiny` | 90 |
| `na 2 a pul hodiny` | 150 |
| `for 1.5 hours`, `for 2.5 h` | 90, 150 |

**The rule that governs all of them**, unchanged from half one: a Czech form must carry an explicit quantity — a number or *pul* — because *hodina* is also a lesson. `na h` is not a length. Czech decimals use a comma and English a point, and neither accepts the other's: `na 1.5 hodiny` is not Czech and `for 1,5 hours` is not English.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// DurationPatternsTest
@Test fun theHourAbbreviation() {
    assertEquals(120, lengthOf("psat na 2 h"))
    assertEquals(120, lengthOf("psat na 2h"))
    assertEquals(null, lengthOf("psat na h"))          // no quantity, not a length
}
@Test fun halfAnHourAsOneWord() {
    assertEquals(30, lengthOf("psat na pulhodinu"))
    assertEquals(30, lengthOf("psát na půlhodinu"))
}
/** Review Focus 4. */
@Test fun decimalsUseEachLanguagesOwnSeparator() {
    assertEquals(90, lengthOf("psat na 1,5 hodiny"))
    assertEquals(150, lengthOf("psat na 2,5 hodiny"))
    assertEquals(90, lengthOf("write for 1.5 hours"))
    assertEquals(null, "a point is not a Czech decimal", lengthOf("psat na 1.5 hodiny"))
    assertEquals(null, "a comma is not an English one", lengthOf("write for 1,5 hours"))
}
@Test fun aNumberAndAHalf() {
    assertEquals(150, lengthOf("psat na 2 a pul hodiny"))
    assertEquals(210, lengthOf("psat na 3 a pul hodiny"))
}
/** Review Focus 3: the longest form wins, as it already does for `na hodinu a pul`. */
@Test fun theLongestFormStillWins() {
    assertEquals(120, lengthOf("psat na 2 hodiny"))              // not `na 2 h` inside it
    assertEquals("psat", parse("psat na 2 a pul hodiny").title)  // the whole phrase leaves the title
    assertEquals(30, lengthOf("psat na pul hodiny"))             // still two words, not `pulhodinu`
}
@Test fun theNewFormsRespectTheDayCeiling() =
    assertEquals(null, lengthOf("psat na 25 h"))

// ParserNegativeCasesTest — added to the existing `naInsideAnOrdinaryTitleIsLeftAlone` list
"objednat 2 h masáž",      // no `na`, so not a length
"koupit 1,5 kg mouky",     // a decimal that is not an hour
"přečíst 2 a půl kapitoly",
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.parser.*"`
Expected: FAIL — five phrases come back null, and the negative lines pass already (they are the guard).

- [ ] **Step 3: Add the patterns.**

Four more regexes beside the existing five, each offered from `durationCandidates` and **ordered longest-first** as `hourAndAHalf` already is, so a shorter form cannot match inside a longer one. The decimal forms multiply by 60 and round to the nearest `SNAP_MINUTES`; `pulhodinu` is a word, not a quantity, and so needs no number.

- [ ] **Step 4: Run them, then the whole unit suite.**

Run: Step 2's command, then `gradlew.bat testDebugUnitTest`.
Expected: PASS — **including `QuickAddPhraseSuiteTest`**, the 100+ phrases from his own tasks. If a phrase there changes meaning, the new pattern is too greedy and the pattern is wrong, not the phrase.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/data/parser app/src/test/java/cz/olda/tasks/data/parser
git commit -m "feat: quick-add understands na 2 h, na pulhodinu and a decimal hour"
```

---

### Task 3: `formatLength` moves where its callers live

Four files in three packages import it from `ui/task`, which is the wrong direction for `ui/today` and `ui/quickadd`, and its three strings are hard-coded in Kotlin against this project's own rule.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/LengthFormat.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/task/LengthPickerSheet.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddChips.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/DayGlance.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/FreeSlotBand.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/day/RescheduleUndo.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/cz/olda/tasks/ui/components/LengthFormatTest.kt` (create — this is the pure test that currently sits on the device)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/task/LengthPickerSheetTest.kt` (its `lengthsAreWrittenAsHoursAndMinutes` moves out)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt` (new case)

**Interfaces:**
- Produces, both in `ui/components/LengthFormat.kt`:
  - `internal fun formatLength(minutes: Int, minutesOnly: String, wholeHours: String, hoursAndMinutes: String): String` — the pure one. It picks which of the three templates applies and fills it, so a unit test passes literal templates and needs no device.
  - `@Composable fun formatLength(minutes: Int): String` — three lines over it, resolving the templates with `stringResource`.
- `LengthChoices` and `LengthPickerSheet` stay in `ui/task/LengthPickerSheet.kt`.
- Strings: `length_minutes` (`%1$d min`), `length_hours` (`%1$d h`), `length_hours_minutes` (`%1$d h %2$d`).

**Why the overload rather than one function:** `stringResource` is `@Composable`, so a `formatLength` that reads the strings itself cannot be called from a plain unit test — which is how its test ended up on a device in the first place. The pure overload takes the templates; the composable one fetches them. `RescheduleUndo`'s `rememberResizeUndo` builds its message in a stored lambda and so calls the pure overload with templates it resolved at composition, exactly as that file already does for the clock format.

- [ ] **Step 1: Move the pure test and watch it fail.**

```kotlin
// LengthFormatTest — src/test, no device. Literal templates, so no Android.
private fun format(minutes: Int) = formatLength(minutes, "%1\$d min", "%1\$d h", "%1\$d h %2\$d")

@Test fun lengthsAreWrittenAsHoursAndMinutes() {
    assertEquals("15 min", format(15))
    assertEquals("45 min", format(45))
    assertEquals("1 h", format(60))
    assertEquals("1 h 30", format(90))
    assertEquals("2 h", format(120))
    assertEquals("2 h 15", format(135))
}
```

Expected: FAIL — `ui/components/LengthFormat.kt` does not exist.

- [ ] **Step 2: Write the failing chip test.**

```kotlin
// QuickAddSheetTest — Review Focus 5
@Test fun aLongLengthStringDoesNotPushTheChipOffTheRow()   // 1 h 30 at the widest, chip stays inside the row's bounds
```

- [ ] **Step 3: Run both and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.ui.components.*"`, then `...class=cz.olda.tasks.ui.quickadd.QuickAddSheetTest`
Expected: FAIL — unresolved reference, then the chip test fails or the class does not compile.

- [ ] **Step 4: Create `LengthFormat.kt` and move the five call sites.**

Delete `formatLength` from `LengthPickerSheet.kt`, which then holds `LengthChoices`, the sheet and its content — three related things rather than four. The callers are `LengthPickerSheet`, `QuickAddChips`, `DayGlance`, `FreeSlotBand` and `RescheduleUndo`; the first four use the composable overload unchanged, and only `RescheduleUndo` uses the pure one.

- [ ] **Step 5: Run everything.**

Run: `gradlew.bat testDebugUnitTest`, then `...class=cz.olda.tasks.ui.task.LengthPickerSheetTest`, then `...class=cz.olda.tasks.ui.quickadd.QuickAddSheetTest`, then `...package=cz.olda.tasks.ui.today`.
Expected: PASS. Four packages import this function; if one was missed the build says so.

- [ ] **Step 6: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui app/src/main/res/values/strings.xml app/src/test app/src/androidTest
git commit -m "refactor: a length is formatted in one place, from strings.xml"
```

---

### Task 4: Two small wrongnesses with no test between them

A pin that cannot be read locks the parser out, and a body that is fading in still takes taps.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt`
- Test: `app/src/test/java/cz/olda/tasks/ui/quickadd/QuickAddViewModelTest.kt` (create if absent)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/ViewMorphTest.kt` (new case)

**Interfaces:**
- Consumes: `LengthPin.of(stored: String)` and `RepeatPin.of(stored: String)`, both private in `QuickAddViewModel.kt`.
- Produces: nothing new.

**What each one is.** `LengthPin.of` ends `else -> LengthPin(pinned = true, minutes = stored.toIntOrNull())`, so a value it cannot parse becomes *pinned with no length* — indistinguishable from "he chose No length", which locks the parser out until the field is emptied. It should fall back to "the parser decides". `RepeatPin.of` beside it has no such hole, because its stored value **is** the rule. And `TodayScreen` fades a body in with `graphicsLayer { alpha }`, which does not gate input: for the fade's length, taps land on a body that cannot be seen.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// QuickAddViewModelTest
@Test fun aStoredLengthThatCannotBeReadLetsTheParserDecide() {
    val saved = SavedStateHandle(mapOf(QuickAddViewModel.LENGTH to "banana"))
    // with "psat na 45 minut" typed, the state's durationMinutes is 45, not null
}
@Test fun aPinnedNoLengthStillBeatsTheParser()      // the "none" case must not regress

// ViewMorphTest
@Test fun theArrivingBodyDoesNotTakeTapsWhileItIsInvisible()
```

- [ ] **Step 2: Run them and watch them fail.**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.ui.quickadd.*"`, then `...class=cz.olda.tasks.ui.today.ViewMorphTest`
Expected: FAIL — the unreadable pin wins, and a tap lands mid-fade.

- [ ] **Step 3: Fix both.**

`LengthPin.of` falls back to unpinned when the stored value is not an Int. The fading body is wrapped so input is disabled until the animation settles — one flag, not a new animation.

- [ ] **Step 4: Run them, then both whole suites.** Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/main/java/cz/olda/tasks/ui app/src/test app/src/androidTest
git commit -m "fix: an unreadable length pin defers to the parser, and a fading view takes no taps"
```

---

### Task 5: Three tests that do not prove their names

Each of these was recorded as deferred while a branch was being finished. Together they are the gap between what the suite claims and what it checks.

**Files:**
- Modify: `app/src/androidTest/java/cz/olda/tasks/ui/task/TaskDetailScreenTest.kt:304-320`
- Modify: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayDragTest.kt`
- Modify: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayGridTest.kt`

**Interfaces:**
- Consumes: everything already there. This task adds no production code — and if making one of these tests honest turns it red, that is a finding, and the fix belongs in this task with its own RED→GREEN.

**The three:**

1. **`aTagCanBeAddedAndRemoved` fires the chips' own handler** (`performSemanticsAction(OnClick)`) rather than tapping them, so it no longer proves a tap reaches the tag chips. The reviewer of half one gave the remedy: `rule.onNodeWithTag("task-delete").performScrollTo()` first — whose nearest scrollable ancestor **is** the vertical Column, unlike the chip's own sideways-scrolling Row — then a real `performClick()`.
2. **`aDropOnTheHourRulerChangesNothing` is missing** from `DayDragTest`. It is one of the Day grid plan's own Review Focus 4 cases, and it was never written. The behaviour is believed right — `overGrid` requires `thumbX >= gridLeft`, and `gridLeft` is measured after the 26dp ruler — so this pins it.
3. **Nobody knows whether a long press released without moving also opens the task.** `DayBlock`'s `clickable` sits inside the `liftable` chain and nothing consumes the up. Nothing is written either way, so it is cosmetic — but it is unknown, and a test is cheaper than wondering. Write it to assert what the app *should* do: a long press that goes nowhere opens nothing.

- [ ] **Step 1: Write all three.**

```kotlin
// TaskDetailScreenTest — a real tap, not the handler
@Test fun aTagCanBeAddedAndRemoved()

// DayDragTest
@Test fun aDropOnTheHourRulerChangesNothing()
@Test fun aLongPressReleasedWithoutMovingOpensNothing()
```

- [ ] **Step 2: Run the three classes.**

Run: `...class=cz.olda.tasks.ui.task.TaskDetailScreenTest`, then `...class=cz.olda.tasks.ui.today.DayDragTest`
Expected: the two new ones FAIL (they do not exist); `aTagCanBeAddedAndRemoved` may pass or fail — **if it fails, the scroll remedy is wrong or the chips really are unreachable, and that is a finding to fix here.**

- [ ] **Step 3: Make them pass.**

For 1, the scroll-then-tap above. For 2 and 3, no production change is expected; if one is needed, it is the finding this task existed to surface.

- [ ] **Step 4: Run both whole suites.** Expected: PASS.

- [ ] **Step 5: Commit.**

```bash
git add app/src/androidTest/java/cz/olda/tasks
git commit -m "test: a real tap on a tag chip, a drop on the ruler, a long press that goes nowhere"
```

---

## What this plan deliberately leaves out

Three things, each with its reason, so the next person does not think they were forgotten.

**The floored blocks swallowing the dashed slots.** On a day of several short tasks half an hour apart, every gap is covered by the blocks' floored heights, so the grid shows no free slots while the glance line says hours are free. The spec says the number and the slots "always agree", so this is a promise broken — but every way out is a design decision, not a fix: shrink the floor and short blocks lose their text; compute the number from the drawn ranges and a 15-minute task is reported as costing 50; stop flooring and give short blocks an overhanging touch target instead, which is the most honest and the largest change. It wants a conversation, not a task in a tidy-up plan.

**The per-row morph.** `docs/design.md` asks for each row to become its block; the switch cross-fades instead. A true morph needs both views laid out at once, and the grid must be *given* a bounded height while the list must be free to outgrow the screen, so they cannot share one animated container. Its own design job.

**Dragging onto another day.** The spec defers it in so many words — "get the grid into daily use first, then add it knowing how he actually drags" — and it writes a different field, needs hit-testing outside the grid, and has to decide what happens to a task's time when its day changes.

**One more, smaller:** `RelativePatterns` and `DurationPatterns` each keep their own table of Czech inflections of *hodina* and *minuta*, so the next inflection gets added to one and not the other. Merging them touches the shared tables that `QuickAddPhraseSuiteTest`'s 100+ real titles depend on, and it is worth doing on its own rather than inside a plan that is already adding four regexes to one of them.

---

## Self-review notes

**Coverage of what was deferred.** The resize's missing escape and preview → Task 1, which also makes `theBlockGrowsOnScreenAsItIsDragged` real. The five parser phrases → Task 2. `formatLength`'s strings, its direction of import, `LengthPickerSheet`'s four jobs, and the pure test on a device → Task 3, which is one move rather than four. `LengthPin`'s sticky null and the interactive fade → Task 4. The three unproven tests → Task 5. The four items left out are listed above with reasons. Nothing recorded as deferred in either half is unaccounted for.

**Where the Review Focus items live.** 1 → Task 1 `backMidResizeLeavesNoPreviewBehind`. 2 → Task 1 `aResizeIsRefusedWhileABlockIsInTheAir` and `aLiftIsRefusedWhileAResizeIsInFlight`. 3 → Task 2 `theLongestFormStillWins`. 4 → Task 2 `decimalsUseEachLanguagesOwnSeparator`. 5 → Task 3 `aLongLengthStringDoesNotPushTheChipOffTheRow`.

**Type consistency.** `DayDragState` gains `resizingTaskId`/`previewLengthMinutes`/`startResize`/`previewResize`/`endResize`/`abandonResize` in Task 1 and nothing later renames them. Task 3's two `formatLength` overloads differ only in their parameters, so every existing call site compiles against the composable one unchanged. `QuickAddViewModel.LENGTH` is in that class's `internal companion object`, so Task 4's test in the same module can read it. Checked while writing: `TimePatterns` accepts `v 15h` only after `v`, `ve` or `at` (`TimePatterns.kt:47`), so Task 2's `na 2 h` cannot collide with it.

**Two defects this review found in the plan itself, and fixed.** Task 3 named a `LengthShape` type that no task defined — the "a type no task defines" failure — and its first step explained a design decision inside a step instead of in the Interfaces block. The pure core is now an overload that takes the three templates, which is simpler than the parts-and-shape split it replaced and is what makes the test runnable off the device at all.

**Order.** Task 1 is the only one with real design in it and goes first while the context is freshest. Task 2 is pure and runs on the PC. Task 3 touches five files but is mechanical. Tasks 4 and 5 are independent of everything and could run in any order. No task consumes another's interfaces except through what already exists, so a reviewer could reject any one of them without blocking the rest.

**Proportion.** Five tasks, about 260 lines, against a change that is four regexes, one file move, two `when` branches, a preview flag and six tests. The longest block in the document is Task 2's phrase table, which is the specification of what the parser must understand and is the one thing the implementer cannot work out alone.
