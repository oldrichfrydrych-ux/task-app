# Add-task Sheet Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The add-task sheet settles once with the keyboard already there, and looks like the rest of the app: the typed line and a note on a card, chips that wrap and say what the sentence achieved, a coral *Uložit* where the add button was.

**Architecture:** The sheet stays a Material `ModalBottomSheet`; what changes is that it is laid out around the keyboard from the first frame instead of being resized by it, and that the app finally gives `MaterialTheme` a `Shapes` so Material's own 28dp corners stop appearing. The content is rebuilt from `QuickAddState`, which grows one field — which values were *said* rather than defaulted — so a chip can show the difference.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3 1.5.0 (`compose-bom 2026.11.01`), Room. No new libraries.

**Spec:** `docs/superpowers/specs/2026-12-01-add-task-sheet-design.md`

## Global Constraints

- Kotlin, Jetpack Compose, Material 3 1.5.0, one `app` module. No new library or permission.
- `compileSdk` 37.2, `minSdk` 29, `targetSdk` 37.
- **No `@Entity` change and no migration.** The schema is at version 4 and holds Olda's real tasks. `TaskEntity.notes` and `notesNormalised` already exist.
- `data/` stays free of `android.*`, `Context` and Compose — `DataLayerIsPlatformFreeTest` walks the directory.
- Code identifiers in English; every user-facing string in `res/values/strings.xml`.
- **A theme is colours only, and there are six of them.** Everything new reads `MaterialTheme.colorScheme` and `LocalBottomBarColors`; no hard-coded colour outside `ui/theme/`.
- Everything animated jumps to its final state when `LocalAnimationsEnabled` is false.
- **Capture must not get slower.** `docs/design.md` names "capturing a task is slower than in TickTick" as an anti-goal of the whole app, and this is the screen that decides it.
- A task is done when `gradlew.bat testDebugUnitTest` passes and, with the phone awake, `gradlew.bat connectedDebugAndroidTest` passes. **Back up `databases/tasks.db` first** — the device suite uninstalls the app and takes his real tasks. Verify the backup is ~100 kB, not ~4 kB: an empty database is the same shape as a full one.

## Review Focus

Five things the spec implies, that a person would meet, and that no task's main line exercises.

1. **Dismissing must not eat the draft.** The scrim, the swipe and now *Zavřít* all keep what was typed; only a save clears it. Three paths, one rule — Task 5.
2. **A list deleted while the sheet is open** falls back to Inbox, and the chip must then read as *unsaid* rather than claiming he chose Inbox — Task 3.
3. **A note typed and then dismissed** comes back with the draft, like the title does — Task 5.
4. **Large font and landscape**: the content scrolls and *Uložit* stays reachable — Task 6.
5. **Animations off**: the sheet still opens, with no scale and no fade, and the keyboard still arrives — Task 1.

---

## What this plan pins that the spec left to the builder

| Left open | Pinned here | Why |
| --- | --- | --- |
| How provenance is carried | `QuickAddState.said: Set<QuickAddField>`, an enum of the six chips | `build()` already knows pinned-vs-parsed-vs-default at the moment it resolves each field; a set is the smallest thing that survives to the chips |
| Where the dashed chip lives | `QuickAddChips.kt`, beside `PoppingChip` | It is a chip, it pops like the others, and it is used nowhere else |
| The note's state | A seventh saved-state key in `QuickAddViewModel`, beside `INPUT` | The draft rule is already "saved state keeps it, save clears it"; a note that lived anywhere else would need its own rule |
| Sheet content split | `QuickAddSheet.kt` keeps the sheet and the pickers; a new `QuickAddCard.kt` holds the card and the buttons | `QuickAddSheet.kt` is 291 lines before anything is added, and the card is the part the tests drive |

---

### Task 1: The arrival, and nothing else

**The gate.** Nothing else in this plan is built until Olda has watched this on the phone. No instrumented test can see a sheet settle twice.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddSheet.kt:71,95-130`
- Modify: `app/src/main/java/cz/olda/tasks/ui/lists/ListEditSheet.kt:61`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt`

**Interfaces:**
- Consumes: nothing new.
- Produces: nothing other tasks name. The sheet's test tags (`quick-add-field`, `quick-add-save`, `chip-*`) are unchanged, so every existing test keeps working.

- [ ] **Step 1: Write the failing test** — Review Focus 5, the one part of the arrival a machine can judge.

```kotlin
@Test
fun withAnimationsOffTheSheetIsSimplyThere() {
    compose.setContent {
        AppTheme(animationsEnabled = false) { QuickAddSheet(onDismiss = {}, viewModel = viewModel) }
    }
    compose.onNodeWithTag("quick-add-field").assertIsDisplayed()
    compose.onNodeWithTag("quick-add-field").assertIsFocused()
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.quickadd.QuickAddSheetTest`
Expected: FAIL — the field is not focused, because focus is requested from a `LaunchedEffect` that runs after the content lands.

- [ ] **Step 3: Make the sheet arrive once**

In `QuickAddSheet`, all four together — each alone leaves two movements:
- `rememberBottomSheetState(initialValue = SheetValue.Hidden)` in place of the deprecated `rememberModalBottomSheetState()`;
- `contentWindowInsets = { WindowInsets(0) }` on the `ModalBottomSheet`, and `Modifier.imePadding()` on its content column, so the sheet is measured around the keyboard rather than resized by it;
- the `focusRequester.requestFocus()` moves out of the trailing `LaunchedEffect(Unit)` to the first composition of the field, so the keyboard rises with the sheet instead of after it;
- the `graphicsLayer { scaleX; scaleY; alpha; transformOrigin }` block and the `grow`/`fade`/`arrived` state go. Three animations were one too many, and the add button's coral comes back as the *Uložit* pill in Task 5.

- [ ] **Step 4: Run it and watch it pass**

Run: the same command.
Expected: PASS, and the rest of `QuickAddSheetTest` still green.

- [ ] **Step 5: Move `ListEditSheet` to the same API**

`rememberBottomSheetState(initialValue = SheetValue.Hidden)` at `ListEditSheet.kt:61`. It carries the same deprecation; leaving one of two sheets behind is how the second is forgotten.

- [ ] **Step 6: Both suites**

Run: `gradlew.bat testDebugUnitTest` then `gradlew.bat connectedDebugAndroidTest`
Expected: PASS, with no deprecation warning for `rememberModalBottomSheetState` in the build output.

- [ ] **Step 7: Commit, install, and stop**

```bash
git add app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddSheet.kt app/src/main/java/cz/olda/tasks/ui/lists/ListEditSheet.kt app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt
git commit -m "fix: the add-task sheet arrives once, with the keyboard"
gradlew.bat installDebug
```

- [ ] **Step 8: [Olda] Does it settle once?**

Tap **+** on Today and watch. One movement, or two? Also: tap **+**, type a word, swipe the sheet down, tap **+** again — the word must still be there.
**If it still steps up, stop.** The next thing to try inside this approach is opening the sheet with the keyboard's height already reserved; if that fails, writing our own sheet gets its own design and plan, and the rest of this one waits.

---

### Task 2: The app's own shapes, everywhere

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/theme/Theme.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/theme/Shape.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/theme/AppThemeTest.kt`

**Interfaces:**
- Consumes: `AppTheme` (Phase 1).
- Produces: `val AppShapes: Shapes` in `ui/theme/Shape.kt`, passed by `AppTheme` to `MaterialTheme`.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test
fun materialDrawsWithTheAppsCorners() {
    var shapes: Shapes? = null
    composeRule.setContent { AppTheme { shapes = MaterialTheme.shapes } }
    composeRule.waitForIdle()
    assertEquals(RoundedCornerShape(8.dp), shapes!!.extraSmall)
    assertEquals(RoundedCornerShape(12.dp), shapes!!.small)
    assertEquals(RoundedCornerShape(16.dp), shapes!!.medium)
    assertEquals(RoundedCornerShape(20.dp), shapes!!.large)
    assertEquals(RoundedCornerShape(22.dp), shapes!!.extraLarge)
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.theme.AppThemeTest`
Expected: FAIL — `extraLarge` is Material's 28dp.

- [ ] **Step 3: Write `AppShapes` and pass it**

The five roles with the values above, from the spec's table. `AppTheme` passes `shapes = AppShapes` to `MaterialTheme` beside `colorScheme`, `motionScheme` and `typography`. The three roles 1.5.0 added (`largeIncreased`, `extraLargeIncreased`, `extraExtraLarge`) are only read by `FloatingActionButtonDefaults`, which this app does not use, so they are left alone.

- [ ] **Step 4: Run it and watch it pass, then the whole device suite**

Run: the class, then `gradlew.bat connectedDebugAndroidTest`
Expected: PASS. Four sheets and six dialogs change shape; any test asserting a corner radius changes with them.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/theme/ app/src/androidTest/java/cz/olda/tasks/ui/theme/AppThemeTest.kt
git commit -m "feat: Material draws with the app's corners, not its own"
```

---

### Task 3: The state remembers what was *said*

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddViewModel.kt:36-51,213-250`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddViewModelTest.kt`

**Interfaces:**
- Consumes: `ParsedInput` (Phase 2), `Pins` (private to the ViewModel).
- Produces: `enum class QuickAddField { Date, Time, List, Priority, Repeat, Length }` and `QuickAddState.said: Set<QuickAddField>`, defaulting to `emptySet()`.

A field is in `said` when its value came from the typed line or from a pin Olda set; it is absent when the value is only a fallback — Inbox for a deleted or unnamed list, 4 for priority, null for the rest.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test
fun anEmptyLineHasSaidNothing() = runTest {
    val vm = viewModel(input = "")
    assertEquals(emptySet<QuickAddField>(), vm.state.value.said)
}

@Test
fun theParsersFindingsCountAsSaid() = runTest {
    val vm = viewModel(input = "zítra ve 3 zavolat na úřad #Práce")
    assertEquals(setOf(QuickAddField.Date, QuickAddField.Time, QuickAddField.List), vm.state.value.said)
}

@Test
fun pickingNoPriorityIsStillSaying() = runTest {
    val vm = viewModel(input = "zavolat")
    vm.setPriority(4)
    assertTrue(QuickAddField.Priority in vm.state.value.said)
}

/** Review Focus 2: Inbox because the list was deleted is not a choice he made. */
@Test
fun aFallbackToInboxHasNotBeenSaid() = runTest {
    val vm = viewModel(input = "zavolat #Smazany")
    assertFalse(QuickAddField.List in vm.state.value.said)
    assertEquals(inboxId, vm.state.value.listId)
}
```

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.quickadd.QuickAddViewModelTest`
Expected: FAIL — unresolved reference `said`.

- [ ] **Step 3: Fill `said` in `build()`**

`build()` already resolves each field from pin, then parse, then fallback; record which of the three won as it goes. `List` is said when the pin is set or `parsed.listName` matched a live list — not when the fallback to Inbox fires. `Priority` is said when the pin is non-zero or `parsed.priority != null`.

- [ ] **Step 4: Run them and watch them pass**

Run: the same command.
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddViewModel.kt app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddViewModelTest.kt
git commit -m "feat: quick-add knows which values were said and which are defaults"
```

---

### Task 4: Chips that wrap, in one order, saying what was said

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddChips.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt`

**Interfaces:**
- Consumes: `QuickAddState.said`, `QuickAddField` (Task 3).
- Produces: `QuickAddChips` keeps its signature and every `chip-*` test tag. Each chip gains `testTag("chip-<name>-said")` or `"chip-<name>-unsaid"` as a second node, so a test can ask which it is.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test
fun aSentenceThatSaysNothingLeavesEveryChipDashed() {
    sheet(input = "zavolat na úřad")
    listOf("date", "time", "list", "priority", "repeat", "length")
        .forEach { compose.onNodeWithTag("chip-$it-unsaid", useUnmergedTree = true).assertExists() }
}

@Test
fun whatTheParserFoundIsFilled() {
    sheet(input = "zítra ve 3 zavolat #Práce")
    listOf("date", "time", "list").forEach {
        compose.onNodeWithTag("chip-$it-said", useUnmergedTree = true).assertExists()
    }
    compose.onNodeWithTag("chip-priority-unsaid", useUnmergedTree = true).assertExists()
}

@Test
fun theChipsKeepTheirOrderWhileHeTypes() {
    sheet(input = "")
    val before = chipTagsInOrder()
    compose.onNodeWithTag("quick-add-field").performTextReplacement("zítra ve 3")
    assertEquals(before, chipTagsInOrder())
}

// Local helper, in the style of ColorPickerTest's `isSwatch`.
private fun chipTagsInOrder(): List<String> = compose
    .onAllNodes(SemanticsMatcher("is a chip") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("chip-") == true
    })
    .fetchSemanticsNodes()
    .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
```

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.ui.quickadd.QuickAddSheetTest`
Expected: FAIL — no `-said` / `-unsaid` nodes exist.

- [ ] **Step 3: One `FlowRow`, two looks**

The two `horizontalScroll` rows become one `FlowRow` holding the six chips in the order date, time, list, priority, repeat, length, then one chip per tag. A chip in `said` keeps today's look with an `onBackground` fill and `background`-coloured label; one that is not draws an outline with a dashed `outlineVariant` border and reads `+ priorita` and so on, from `strings.xml`. Both keep `PoppingChip`'s pop on change. The list chip keeps its dot.

- [ ] **Step 4: Run them and watch them pass**

Run: the same command.
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddChips.kt app/src/main/res/values/strings.xml app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt
git commit -m "feat: the chips wrap, hold their order, and say what the sentence achieved"
```

---

### Task 5: The card, the note, and the two buttons

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddCard.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddSheet.kt`, `QuickAddViewModel.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt:222-232`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt`, `QuickAddViewModelTest.kt`, `app/src/androidTest/java/cz/olda/tasks/data/TaskRepositoryTest.kt`

**Interfaces:**
- Consumes: `QuickAddChips` (Task 4).
- Produces, both in `QuickAddCard.kt`:
  `@Composable fun QuickAddCard(text: String, note: String, onText: (String) -> Unit, onNote: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier)` — the card alone; and
  `@Composable fun QuickAddSheetContent(state: QuickAddState, text: String, note: String, onText: (String) -> Unit, onNote: (String) -> Unit, onSave: () -> Unit, onClose: () -> Unit, onPickDate: () -> Unit, onPickTime: () -> Unit, onPickList: () -> Unit, onPickPriority: () -> Unit, onPickRepeat: () -> Unit, onPickLength: () -> Unit, modifier: Modifier = Modifier)` — card, chips and buttons, which is what `QuickAddSheet` puts inside the sheet and what Task 6's test drives directly.
  Tags: `quick-add-field` (unchanged), `quick-add-note`, `quick-add-save` (unchanged), `quick-add-close`.
  Also `QuickAddViewModel.setNote(String)` and `draftNote: String`; `TaskRepository.add(..., notes: String = "")`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test
fun aNoteIsSavedWithTheTask() = runTest {
    val id = repository.add(title = "Zavolat", listId = inboxId, dueDate = null, dueMinute = null,
        priority = 4, notes = "číslo je na lednici")
    val task = repository.observeTask(id).first()!!
    assertEquals("číslo je na lednici", task.notes)
    assertEquals(normalise("číslo je na lednici"), task.notesNormalised)
}

/** Review Focus 3: a note survives a dismissal exactly as the title does. */
@Test
fun aDismissedNoteComesBack() {
    sheet()
    compose.onNodeWithTag("quick-add-note").performTextInput("číslo je na lednici")
    compose.onNodeWithTag("quick-add-close").performClick()
    sheet()
    compose.onNodeWithTag("quick-add-note").assertTextContains("číslo je na lednici")
}

/** Review Focus 1: closing is not cancelling. */
@Test
fun closingKeepsTheDraftAndSavesNothing() {
    var dismissed = false
    sheet(onDismiss = { dismissed = true })
    compose.onNodeWithTag("quick-add-field").performTextReplacement("Zavolat")
    compose.onNodeWithTag("quick-add-close").performClick()
    assertTrue(dismissed)
    assertNull(saved)
    assertEquals("Zavolat", viewModel.draftInput)
}

/** The note is not a command line: a hash in it is a word, not a list. */
@Test
fun theNoteIsNotParsed() {
    sheet()
    compose.onNodeWithTag("quick-add-field").performTextReplacement("Zavolat")
    compose.onNodeWithTag("quick-add-note").performTextInput("#Práce má nové číslo")
    compose.onNodeWithTag("chip-list-unsaid", useUnmergedTree = true).assertExists()
}

@Test
fun doneOnTheTitleStillSaves() {
    sheet()
    compose.onNodeWithTag("quick-add-field").performTextReplacement("Zavolat")
    compose.onNodeWithTag("quick-add-field").performImeAction()
    compose.waitUntil { saved != null }
}
```

- [ ] **Step 2: Run them and watch them fail**

Run: both classes by `-Pandroid.testInstrumentationRunnerArguments.class=…`
Expected: FAIL — `notes` is not a parameter of `add`, and no `quick-add-note` node exists.

- [ ] **Step 3: Carry a note to the database**

`TaskRepository.add` gains `notes: String = ""` and stores it with `notesNormalised = normalise(notes)`, the way `title` is normalised. Nothing else in the sync path changes: `composeNotes` / `parseNotes` already carry a note beside the `⏰` line.

- [ ] **Step 4: Hold a note in the draft**

`QuickAddViewModel` gains a `NOTE` saved-state key beside `INPUT`, `setNote(String)`, and `draftNote`. `save()` passes it to `add` and `clear()` clears it with the rest, so the draft rule stays "dismissing keeps it, saving clears it".

- [ ] **Step 5: Write `QuickAddCard`**

The card is a `Surface` in `MaterialTheme.shapes.medium` and `colorScheme.surface` holding the title field and, under it, the note field: `bodyMedium`, `onSurfaceVariant`, placeholder from `strings.xml`, at most three lines then scrolling inside itself. The title keeps `singleLine`, `ImeAction.Done` and `KeyboardActions(onDone = { save() })` — the one-handed path. Under the card, `QuickAddChips`; under that, a row with *Zavřít* as a `TextButton` at the start and *Uložit* as a filled coral `Button` at the end, enabled by `state.canSave`. *Zavřít* calls the same `onDismiss` the scrim does.

- [ ] **Step 6: Run them and watch them pass**

Run: both classes, then `gradlew.bat testDebugUnitTest`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/quickadd/ app/src/main/java/cz/olda/tasks/data/TaskRepository.kt app/src/main/res/values/strings.xml app/src/androidTest/java/cz/olda/tasks/
git commit -m "feat: the typed line and a note on a card, with Zavřít and a coral Uložit"
```

---

### Task 6: It still fits when it doesn't fit

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddSheet.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt`

**Interfaces:**
- Consumes: `QuickAddCard` (Task 5).
- Produces: nothing new.

- [ ] **Step 1: Write the failing test** — Review Focus 4.

```kotlin
@Test
fun theSaveButtonSurvivesAShortScreen() {
    compose.setContent {
        AppTheme {
            Box(Modifier.requiredHeight(260.dp)) {
                QuickAddSheetContent(state = state, text = "Zavolat", note = "", …)
            }
        }
    }
    compose.onNodeWithTag("quick-add-save").assertIsDisplayed()
    compose.onNodeWithTag("quick-add-field").performScrollTo().assertIsDisplayed()
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: the class.
Expected: FAIL — the button is laid out below the available height and is not displayed.

- [ ] **Step 3: Scroll the content, pin the buttons**

The card and the chips go in a `Column` with `verticalScroll`, `weight(1f, fill = false)`; the button row sits outside it, after the scrolling part, so it is the last thing laid out and the first thing guaranteed. `ListEditSheet` already scrolls inside a sheet this way.

- [ ] **Step 4: Run it and watch it pass, then both suites**

Run: the class, then `gradlew.bat testDebugUnitTest` and `gradlew.bat connectedDebugAndroidTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/quickadd/QuickAddSheet.kt app/src/androidTest/java/cz/olda/tasks/ui/quickadd/QuickAddSheetTest.kt
git commit -m "feat: the sheet scrolls rather than pushing Uložit off the screen"
```

---

### Task 7: [Olda] On the phone

- [ ] **Step 1: Install**

```bash
gradlew.bat installDebug
```

- [ ] **Step 2: Look at these**

- Tap **+** and watch it arrive. One movement, keyboard and all.
- Type `zítra ve 3 zavolat na úřad #práce` and watch which chips light up and which stay dashed. Then tap a dashed one and set it — it should fill.
- Type a note, swipe the sheet down, tap **+** again: both lines still there.
- Type a title and press **Done** on the keyboard: it should save and close without you reaching for *Uložit*.
- Turn the phone sideways with the keyboard up: *Uložit* must still be on screen.
- Open the sheet in Carbon and in Sepia; open a date picker from it. The corners should match the rest of the app now, and nothing should be lavender.
