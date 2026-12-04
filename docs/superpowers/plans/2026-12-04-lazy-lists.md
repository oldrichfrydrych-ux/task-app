# Lazy task lists — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every screen that lists tasks becomes one `LazyColumn` per body, so no task row is composed or measured until it can be seen, with nothing Olda can see changing.

**Architecture:** `TaskListSection` stops being a composable that draws a `Column` and becomes
`internal fun LazyListScope.taskListSection(...)`, contributing items to a list the screen owns.
Two pieces of state move up because a lazy builder block is not a composable scope:
`rememberFoldingRows` (already a composable) and the shared date-column measurement, extracted as
`rememberTimeColumn`. Two pieces of state change behaviour because lazy items are disposed and
their saveable state is restored: the fold's clock moves above the items, and a swipe state must
snap back to rest when a live row re-enters.

**Tech Stack:** Kotlin, Jetpack Compose (`LazyColumn`, `LazyListScope`), Material 3, Room, JUnit4,
Compose UI test (`androidx.compose.ui.test.junit4`).

**Spec:** `docs/superpowers/specs/2026-12-04-lazy-lists-design.md`

## Global Constraints

- Package `cz.olda.tasks`, minSdk 29, Kotlin, Compose, Material 3, Gradle Kotlin DSL, one `app` module.
- No `android.*` imports and no `Context` in `data/` or the parser (Windows readiness, Phase 8).
- Code identifiers in English; user-facing text only in `res/values/strings.xml`. **This change adds no user-facing text.**
- No new library, no new permission, no dynamic colour.
- Test first: write the failing test, run it, implement, run again.
- Unit tests: `gradlew.bat testDebugUnitTest`.
- Device tests, **without the uninstall that wipes Olda's real tasks** — never `gradlew.bat connectedDebugAndroidTest`:
  ```
  gradlew.bat assembleDebug assembleDebugAndroidTest
  adb install -r app/build/outputs/apk/debug/app-debug.apk
  adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
  adb shell am instrument -w -e class cz.olda.tasks.ui.<pkg>.<Class> cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
  ```
  One class is ~15s; the whole suite ~10.5 minutes. **`am instrument` exits 0 on failure — read the
  run's tail, never the exit code.** The phone must be awake, or every Compose test fails as
  "No compose hierarchies found". Rebuilding is not installing: install both APKs every time.
- The baseline to hold at every task: **533 unit tests and 763 device tests green.**
- Commit at the end of each task with a clear message, then push.

## Review Focus

Five things the spec implies that no task's happy path exercises. Each has its test named in the
task that owns the code.

1. **A section emptied to nothing while its last row folds.** The header is held today so it cannot
   vanish out from over a folding row (`TaskListSection` KDoc). As separate lazy items the header
   and the row no longer share a parent that returns early, so the header item must still be
   emitted while the row folds. → Task 1 `theHeaderStaysWhileItsLastRowFolds`, Task 5
   `aDayHeaderStaysWhileItsLastRowFolds`.
2. **An empty list.** Every screen composes with an empty list before Room answers, and the
   `folding.isEmpty` early return is gone — a builder cannot `return`. The empty-state text must
   appear exactly when it does now. → Task 1 `anEmptyInboxStillSaysSo`, Task 4
   `aQueryWithNoResultsStillSaysSo`, Task 5 `anEmptyUpcomingStillSaysSo`.
3. **A scroll position restored into a shorter list.** `rememberLazyListState` is saveable and
   restores by item *index*; after process death the list may be shorter. Expected: the screen
   opens at the end of what is left, not blank and not crashed. → Task 2
   `aRestoredScrollIndexPastTheEndIsHarmless`.
4. **Two rows folding at once.** Each held row now owns a timer above the items; two must not share
   one. The known limitation (two rows swiped in the same instant fold only the second) must not
   get worse. → Task 2 `twoHeldRowsEachFoldOnTheirOwnClock`.
5. **Day view with content that fits**, where the grid takes most of the height: the lazy list has
   nothing to scroll and pull-to-refresh must still fire, which today hangs off the screen's own
   `verticalScroll`. → Task 7 `dayViewStillPullsToRefreshWhenNothingScrolls`.

---

## File Structure

- `ui/components/TaskListSection.kt` — becomes `internal fun LazyListScope.taskListSection(...)`
  plus `internal fun rememberTimeColumn(...)`. The old `TaskListSection` composable stays beside
  them until its last caller is converted in Task 6, then goes.
- `ui/components/FoldingRows.kt` — the holder gains the fold's clock (`FoldCeilingMillis`,
  `collapsing`); `FoldingRow` loses its own timer.
- `ui/components/SwipeActionBox.kt` — one effect so a restored dismissed state snaps back to rest
  for a row that has its data.
- `ui/inbox/InboxScreen.kt`, `ui/search/SearchScreen.kt`, `ui/lists/ListDetailScreen.kt`,
  `ui/upcoming/UpcomingScreen.kt` — each body becomes a `LazyColumn`.
- `ui/today/TodayScreen.kt` — one `LazyColumn` per body; the rail becomes a sibling driven from
  `layoutInfo`.
- `ui/today/day/OverdueBanner.kt` — becomes `internal fun LazyListScope.overdueRows(...)`, the
  banner drawn per row.
- New: `app/src/test/java/cz/olda/tasks/ui/components/FoldClockTest.kt`,
  `app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt`.

All main-source paths are under `app/src/main/java/cz/olda/tasks/`.

### The key scheme, used by every task

Every lazy item key is a `String` (Bundle-savable; a data class is not) of the form
`"<owner>/<what>"`, unique across the whole list:

- a row: `"<section>/<task id>"` — `"overdue/42"`, `"2026-12-05/42"`, `"repeats/2026-12-05/42"`
- a header: `"<section>/header"`
- furniture: `"<screen>/<name>"` — `"today/header"`, `"upcoming/chip"`, `"inbox/empty"`

`section` is passed in by the caller and is unique within one screen. **Not the bare task id:** the
fold deliberately keeps a held copy of a task in its old section while the live copy is already in
the new one, so a bare id throws `IllegalArgumentException: Key … was already used` on one swipe.
`contentType` is passed too — `"header"` or `"row"` — so a header slot is never reused for a row.

### The spacing convention, used by every task

`LazyColumn`'s `verticalArrangement` is left at its default. **Each item carries the gap above it**
as top padding, except the first item of the list. For a row that padding goes *inside* its
`AnimatedVisibility`, so a folding row takes its gap with it. The horizontal 20.dp goes on each
item, never `contentPadding` — `ScreenHeader` pads itself.

---

## Stage 1 — the machinery and the three plain screens

### Task 1: `taskListSection`, `rememberTimeColumn`, and the Inbox

**Files:**
- Modify: `ui/components/TaskListSection.kt`
- Modify: `ui/inbox/InboxScreen.kt:55-82`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt` (create)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/inbox/InboxScreenTest.kt`

**Interfaces:**
- Consumes: `rememberFoldingRows(items: List<TaskWithList>): FoldingRows`, `FoldingRow(...)`,
  `Folding.item/index/leaving/asDone` — all `internal` in `FoldingRows.kt`.
- Produces:
  ```kotlin
  @Composable
  internal fun rememberTimeColumn(rows: List<Folding>, showDate: Boolean): Dp?

  internal fun LazyListScope.taskListSection(
      section: String,
      title: String?,
      rows: FoldingRows,
      timeColumn: Dp?,
      onToggleDone: (Long) -> Unit,
      onClick: (Long) -> Unit,
      headerModifier: Modifier = Modifier,
      itemModifier: Modifier = Modifier,
      showDate: Boolean = false,
      showList: Boolean = true,
      gestures: RowGestures? = null,
      gapAbove: Dp = 6.dp,
  )
  ```
  `itemModifier` carries each item's horizontal padding. `gapAbove` is the top padding on every row
  item and on the header; a section's own gap from its neighbour is the caller's, through
  `headerModifier`. Both must be `internal`, because `FoldingRows` and `Folding` are.

- [ ] **Step 1: Write the failing test — a long Inbox composes only a fraction of its rows**

Create `LazyListTest.kt`, copying the `createAndroidComposeRule` and in-memory repository setup
`InboxScreenTest` already uses:

```kotlin
@Test fun anInboxOfTwoHundredComposesOnlyWhatFits() {
    runBlocking { repeat(200) { repo.add("Task $it", null, null, null, 4) } }
    showInbox()
    rule.waitUntil(timeoutMillis = 10_000) { taskNodes() > 0 }
    val composed = taskNodes()
    assertTrue("$composed of 200 rows were composed", composed in 1..40)
}

/** `onAllNodesWithTag` matches exactly; TaskRow's tag is `task-<id>`, so this needs a prefix. */
private fun taskNodes(): Int = rule.onAllNodes(
    SemanticsMatcher("tag starts with task-") { node ->
        node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("task-") == true
    },
).fetchSemanticsNodes().size
```

- [ ] **Step 2: Run it to verify it fails**

Run the device command for `cz.olda.tasks.ui.components.LazyListTest`.
Expected: FAIL — `200 of 200 rows were composed`.

- [ ] **Step 3: Extract `rememberTimeColumn(rows, showDate)` in `TaskListSection.kt`**

Lift lines 49-60 verbatim into the new function and call it from the existing `TaskListSection`
composable, which keeps working unchanged. Nothing else moves yet.

**This measurement stays eager, by design.** It measures *every* row's date lines so each section's
titles start in the same place, so with 200 tasks the screen still formats and text-measures 200
dates. That is inherent to aligning titles after one column, not a defect to fix here — but it means
Step 1's count test says something about rows only. Do not read it as proving this away, and do not
"optimise" it into measuring the visible rows: the column's width is decided by what a row's
neighbours say.

- [ ] **Step 4: Run the unit suite to verify nothing changed**

Run: `gradlew.bat testDebugUnitTest`
Expected: PASS, 533 tests.

- [ ] **Step 5: Add `internal fun LazyListScope.taskListSection(...)` in `TaskListSection.kt`**

It emits, in order: `item(key = "$section/header", contentType = "header")` for the title when
`title != null`, then `items(rows.rows, key = { "$section/${it.item.task.id}" }, contentType = { "row" })`,
each one the existing `FoldingRow` with `rows.entering(row)` and `onGone = { rows.gone(id) }`,
exactly as the composable does today. The header is emitted whenever `title != null`, including
while the section's only row is folding — it is **not** gated on `rows.isEmpty`.

- [ ] **Step 6: Convert `InboxContent` to one `LazyColumn`**

`InboxScreen.kt:55-82`. The outer `Column` + `verticalScroll` becomes `LazyColumn`, keeping
`testTag("screen-Inbox")`. `ScreenHeader` → `item(key = "inbox/header")`. The section becomes one
`taskListSection(section = "inbox", title = null, showDate = true, showList = false, …)` with
`itemModifier = Modifier.padding(horizontal = 20.dp)`. The empty text → `item(key = "inbox/empty")`
under the condition it has now. A final `item(key = "inbox/bottom") { Spacer(Modifier.height(12.dp)) }`
keeps the bottom clearance. `rememberFoldingRows` and `rememberTimeColumn` are called in
`InboxContent` above the `LazyColumn`.

- [ ] **Step 7: Run the test from Step 1 to verify it passes**

Expected: PASS — a count between 1 and 40.

- [ ] **Step 8: Write the two Review Focus tests for this task**

In `InboxScreenTest.kt`:

```kotlin
@Test fun anEmptyInboxStillSaysSo() {
    showInbox()
    rule.onNodeWithTag("inbox-empty").assertIsDisplayed()
}

@Test fun theHeaderStaysWhileItsLastRowFolds() {
    val id = runBlocking { repo.add("Zaplatit nájem", null, null, null, 4) }
    showInbox()
    rule.onNodeWithTag("task-$id").assertIsDisplayed()
    rule.onNodeWithTag("ring-$id").performClick()
    rule.onNodeWithTag("task-$id").assertExists()       // held, still folding
    rule.onNodeWithTag("inbox-empty").assertDoesNotExist()
    awaitGone("task-$id")
    rule.onNodeWithTag("inbox-empty").assertIsDisplayed()
}
```

- [ ] **Step 9: Run them, then the whole device suite**

Expected: both PASS; the suite's tail reports 0 failures.

- [ ] **Step 10: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/components/TaskListSection.kt app/src/main/java/cz/olda/tasks/ui/inbox/InboxScreen.kt app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt app/src/androidTest/java/cz/olda/tasks/ui/inbox/InboxScreenTest.kt
git commit -m "feat: the Inbox builds only the rows it can show"
```

---

### Task 2: The fold's clock moves above the rows

**Files:**
- Modify: `ui/components/FoldingRows.kt`
- Modify: `ui/components/TaskListSection.kt`, `ui/today/day/OverdueBanner.kt` (the two call sites)
- Test: `app/src/test/java/cz/olda/tasks/ui/components/FoldClockTest.kt` (create)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  /** How long after the hold a held row is dropped even if no item is on screen to say it folded. */
  internal const val FoldCeilingMillis = 400L

  // added to FoldingRows:
  /** True once the hold has elapsed: this row should be collapsing now, on screen or not. */
  fun collapsing(row: Folding): Boolean

  // FoldingRow gains one parameter and loses its own timer:
  internal fun FoldingRow(..., folding: Boolean, collapsing: Boolean, entering: Boolean, ...)
  ```

- [ ] **Step 1: Write the failing device test — a row ticked, scrolled away and back is gone**

In `LazyListTest.kt`:

```kotlin
@Test fun aRowTickedAndScrolledAwayDoesNotComeBack() {
    val ids = runBlocking { (0 until 60).map { repo.add("Task $it", null, null, null, 4) } }
    showInbox()
    rule.onNodeWithTag("ring-${ids[0]}").performClick()
    // Away and back inside the hold, so the folding item is disposed mid-fold.
    rule.onNodeWithTag("screen-Inbox").performScrollToIndex(50)
    rule.onNodeWithTag("screen-Inbox").performScrollToIndex(0)
    awaitGone("task-${ids[0]}")
    rule.onNodeWithTag("task-${ids[1]}").assertIsDisplayed()
}
```

- [ ] **Step 2: Run it to verify it fails**

Expected: FAIL — `awaitGone` times out after 10s; the row is back, struck through, folding again.

- [ ] **Step 3: Write the failing unit test for the ceiling**

Create `FoldClockTest.kt`, using the `TargetBasedAnimation` machinery `MotionTest` already uses:

```kotlin
@Test fun theCeilingOutlastsTheFoldItself() {
    val fold = TargetBasedAnimation(
        AppMotion.rowFoldOut(), IntSize.VectorConverter, IntSize(1080, 170), IntSize(1080, 0),
    )
    val foldMs = fold.durationNanos / 1_000_000
    assertTrue(
        "the fold takes $foldMs ms but the ceiling drops the row after $FoldCeilingMillis",
        FoldCeilingMillis > foldMs,
    )
}
```

- [ ] **Step 4: Run it to verify it fails**

Run: `gradlew.bat testDebugUnitTest --tests "*FoldClockTest*"`
Expected: FAIL to compile — `FoldCeilingMillis` is not defined.

- [ ] **Step 5: Move the clock into `rememberFoldingRows`**

Add `FoldCeilingMillis = 400L`. In `rememberFoldingRows`, keep a
`remember { mutableStateMapOf<Long, Boolean>() }` of ids whose hold has elapsed, and for each id in
`held`, inside `key(id)`, run a `LaunchedEffect(id)` that delays `HoldMillis`, marks the id
collapsing, delays `FoldCeilingMillis`, then does what `gone(id)` does. Pass the map into
`FoldingRows` and expose `collapsing(row)`.

In `FoldingRow`, delete `LaunchedEffectOnFolding` and take `collapsing`:
`remember { MutableTransitionState(!entering && !collapsing) }`, a
`LaunchedEffect(collapsing) { state.targetState = !collapsing }`, and the existing `SideEffect`
guarded on `collapsing` rather than `folding`. The `AnimatedVisibility`, both springs and
`showAsDone` are untouched — **the pixels of the fold do not change, only who holds the clock.**
Seeding from `!collapsing` is what stops a row that re-enters after the hold from folding a second
time; the `AnimatedVisibility` still drives the collapse, so the ceiling only removes the row.

Update both call sites to pass `collapsing = rows.collapsing(row)`.

- [ ] **Step 6: Run both tests, then `MotionTest` and the whole device suite**

Expected: the unit test PASSES; `MotionTest`'s five tests PASS unchanged (the fold's own numbers did
not move); `TaskListSectionTest.theFoldCollapsesSmoothly` PASSES; `OverdueFoldTest`'s two PASS; the
device test from Step 1 PASSES; the suite's tail reports 0 failures.

- [ ] **Step 7: Write the two Review Focus tests for this task**

In `LazyListTest.kt`. The second drives `InboxContent` directly, building rows the way
`TaskListSectionTest`'s `private fun task(id, title)` does, so the list can shrink under a restore:

```kotlin
@Test fun twoHeldRowsEachFoldOnTheirOwnClock() {
    val ids = runBlocking { (0 until 3).map { repo.add("Task $it", null, null, null, 4) } }
    showInbox()
    rule.onNodeWithTag("ring-${ids[0]}").performClick()
    rule.onNodeWithTag("ring-${ids[1]}").performClick()
    awaitGone("task-${ids[0]}")
    awaitGone("task-${ids[1]}")
    rule.onNodeWithTag("task-${ids[2]}").assertIsDisplayed()
}

@Test fun aRestoredScrollIndexPastTheEndIsHarmless() {
    val restorer = StateRestorationTester(rule)
    var tasks by mutableStateOf((0 until 60).map { task(it.toLong(), "Task $it") })
    restorer.setContent { AppTheme { InboxContent(tasks, {}, {}) } }
    rule.onNodeWithTag("screen-Inbox").performScrollToIndex(55)
    tasks = (0 until 5).map { task(it.toLong(), "Task $it") }
    restorer.emulateSavedInstanceStateRestore()
    rule.onNodeWithTag("screen-Inbox").assertIsDisplayed()
    rule.onNodeWithText("Task 4").assertIsDisplayed()
}
```

- [ ] **Step 8: Run them**

Expected: both PASS.

- [ ] **Step 9: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/components/FoldingRows.kt app/src/main/java/cz/olda/tasks/ui/components/TaskListSection.kt app/src/main/java/cz/olda/tasks/ui/today/day/OverdueBanner.kt app/src/test/java/cz/olda/tasks/ui/components/FoldClockTest.kt app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt
git commit -m "fix: a folding row keeps its clock when it scrolls out of sight"
```

---

### Task 3: A restored swipe does not hide a row that is back

**Files:**
- Modify: `ui/components/SwipeActionBox.kt:84-100`
- Modify: `ui/components/FoldingRows.kt` (the one call site)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt`

**Interfaces:**
- Produces: `SwipeActionBox` gains `settled: Boolean = true`, meaning "this row has its data, so it
  belongs at rest". `FoldingRow` passes `settled = !folding`.

- [ ] **Step 1: Write the failing test — undo brings the row back where it can be seen**

In `LazyListTest.kt`, reading the snackbar's action string from resources the way
`TaskRowActionsTest` does:

```kotlin
@Test fun anUndoneRowIsNotRestoredOffTheScreenEdge() {
    val ids = runBlocking { (0 until 60).map { repo.add("Task $it", null, null, null, 4) } }
    showInbox()
    rule.onNodeWithTag("task-${ids[0]}").performTouchInput { swipeRight() }   // Hotovo
    awaitGone("task-${ids[0]}")
    rule.onNodeWithTag("screen-Inbox").performScrollToIndex(50)
    rule.onNodeWithText(undoLabel).performClick()
    rule.onNodeWithTag("screen-Inbox").performScrollToIndex(0)
    rule.onNodeWithTag("task-${ids[0]}").assertIsDisplayed()
}
```

- [ ] **Step 2: Run it to verify it fails**

Expected: FAIL — `assertIsDisplayed` reports the node exists but is not displayed: the restored
state still has it settled off the screen edge.

- [ ] **Step 3: Snap a settled row back to rest in `SwipeActionBox`**

Add the `settled: Boolean = true` parameter and, after the state is created, a `LaunchedEffect(Unit)`
that calls `state.snapTo(SwipeToDismissBoxValue.Settled)` when `settled` is true and
`state.currentValue != SwipeToDismissBoxValue.Settled`. A row on its way out keeps the gap it
opened — which is what `SwipeActionBox.kt:241-242` is for — and a row that has its data back starts
at rest.

- [ ] **Step 4: Run the test, then the swipe suites**

Expected: PASS; `SwipeActionBoxTest`, `TaskRowActionsTest` and the swipe-settings suite PASS
unchanged.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/components/SwipeActionBox.kt app/src/main/java/cz/olda/tasks/ui/components/FoldingRows.kt app/src/androidTest/java/cz/olda/tasks/ui/components/LazyListTest.kt
git commit -m "fix: an undone row comes back where it can be seen"
```

---

### Task 4: Search and a list's detail

**Files:**
- Modify: `ui/search/SearchScreen.kt:93-114`
- Modify: `ui/lists/ListDetailScreen.kt:88-135`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/search/SearchScreenTest.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/lists/ListDetailScreenTest.kt`

**Interfaces:**
- Consumes: `taskListSection`, `rememberTimeColumn` from Task 1.
- Produces: nothing new.

- [ ] **Step 1: Write the failing test — a long list's detail composes only a fraction**

In `ListDetailScreenTest.kt`, `aLongListComposesOnlyWhatFits`: 200 tasks in one list, no headings,
the same shape and the same `taskNodes()` prefix matcher as Task 1's test.

- [ ] **Step 2: Run it to verify it fails**

Expected: FAIL — 200 of 200 composed.

- [ ] **Step 3: Convert Search's results to a `LazyColumn`**

`SearchScreen.kt:93-114`. The inner `Column` + `verticalScroll` becomes a `LazyColumn` with
`state = rememberLazyListState(state.query)` — **keyed on the query, so each new query starts at the
top**: a restored index means nothing when the whole result set has changed, and the list is short.
Section `"search"`; the no-results text → `item(key = "search/empty")` under the condition it has
now. The 16.dp between the field and the results stays on the outer `Column`.

- [ ] **Step 4: Convert a list's detail to a `LazyColumn`**

`ListDetailScreen.kt:88-135`. The scrolled `Column` becomes a `LazyColumn` carrying the
`graphicsLayer { alpha = arrival }` and `weight(1f)` itself, so the arrival fade stays above the
items — `arrived` and `animateFloatAsState` stay where they are. Section `"unheaded"` for
`state.unheaded`; then per heading, the heading `Row` → `item(key = "heading-${heading.id}")`
keeping all three of its tags, and its tasks → `taskListSection(section = "heading-${heading.id}", …)`.

- [ ] **Step 5: Run the test from Step 1, then both screens' suites**

Expected: PASS. Any row now below the fold is reached with `performScrollToNode` — **report each
such change in the final message; do not quietly rewrite it.**

- [ ] **Step 6: Write the Review Focus test for Search's empty state**

In `SearchScreenTest.kt`, `aQueryWithNoResultsStillSaysSo`: type a query matching nothing and assert
`search-no-results` is displayed. If a test already covers "not displayed while the query is
mid-flight", say so in the ledger rather than duplicating it.

- [ ] **Step 7: Run the whole device suite**

Expected: 0 failures.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/search/SearchScreen.kt app/src/main/java/cz/olda/tasks/ui/lists/ListDetailScreen.kt app/src/androidTest/java/cz/olda/tasks/ui/search/SearchScreenTest.kt app/src/androidTest/java/cz/olda/tasks/ui/lists/ListDetailScreenTest.kt
git commit -m "feat: search and a list's detail build only the rows they can show"
```

---

## Stage 2 — Upcoming

### Task 5: Upcoming, and the key collision the fold can cause

**Files:**
- Modify: `ui/upcoming/UpcomingScreen.kt:60-131`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/upcoming/UpcomingScreenTest.kt`

**Interfaces:**
- Consumes: `taskListSection`, `rememberTimeColumn`.
- Produces: nothing new.

- [ ] **Step 1: Write the test — rescheduling to *Zítra* while the old copy still folds**

In `UpcomingScreenTest.kt`:

```kotlin
@Test fun aTaskSwipedToTomorrowDoesNotCollideWithItsOwnFoldingCopy() {
    val id = runBlocking { repo.add("Zaplatit nájem", null, today.plusDays(3), null, 4) }
    showUpcoming()
    rule.onNodeWithTag("task-$id").performTouchInput { swipeLeft() }   // Zítra
    rule.waitForIdle()
    rule.onNodeWithTag("screen-Upcoming").assertIsDisplayed()
    awaitTag("upcoming-day-${today.plusDays(1)}")
}
```

What this really asserts is that the screen is still there: with a bare task id as the key, the held
copy in Friday's section and the live copy in tomorrow's share one key and Compose throws
`IllegalArgumentException: Key … was already used`.

- [ ] **Step 2: Verify it fails with a bare key**

Temporarily change `taskListSection`'s key from `"$section/${it.item.task.id}"` to
`it.item.task.id`, run the class, and watch the crash. Restore the composite key before Step 3.
Record in the ledger that this is a regression guard, verified red by that temporary change.
Expected while bare: FAIL with `Key … was already used`.

- [ ] **Step 3: Convert `UpcomingContent` to one `LazyColumn`**

The outer `Column` + `verticalScroll` becomes `LazyColumn`, keeping `testTag("screen-Upcoming")`.
`ScreenHeader` → `item(key = "upcoming/header")`; `RepeatsChip` → `item(key = "upcoming/chip")`.
Per day: `taskListSection(section = "$date", title = date.format(formatter), headerModifier = Modifier.testTag("upcoming-day-$date"), …)`,
then the bare-date `Text` → `item(key = "$date/bare-date")`, then `FoldedRepeatsRow` →
`item(key = "$date/folded")`, then the peeked repeats →
`taskListSection(section = "repeats/$date", …)`. The 16.dp between days becomes each day header's
`gapAbove`. The empty text → `item(key = "upcoming/empty")`, and the trailing 12.dp spacer as in
Task 1.

- [ ] **Step 4: Run the test from Step 1 and `UpcomingScreenTest`**

Expected: PASS, with scrolled lookups reported as in Task 4.

- [ ] **Step 5: Write the two Review Focus tests for this task**

```kotlin
@Test fun aDayHeaderStaysWhileItsLastRowFolds() {
    val id = runBlocking { repo.add("Zaplatit nájem", null, today.plusDays(3), null, 4) }
    showUpcoming()
    rule.onNodeWithTag("ring-$id").performClick()
    rule.onNodeWithTag("upcoming-day-${today.plusDays(3)}").assertIsDisplayed()
    awaitGone("task-$id")
}

@Test fun anEmptyUpcomingStillSaysSo() {
    showUpcoming()
    rule.onNodeWithTag("upcoming-empty").assertIsDisplayed()
}
```

- [ ] **Step 6: Run them, then the whole device suite**

Expected: 0 failures.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/upcoming/UpcomingScreen.kt app/src/androidTest/java/cz/olda/tasks/ui/upcoming/UpcomingScreenTest.kt
git commit -m "feat: Upcoming builds only the rows it can show"
```

---

## Stage 3 — Today

### Task 6: Today's List view, and the rail

**Files:**
- Modify: `ui/today/TodayScreen.kt:188-360`
- Modify: `ui/components/TaskListSection.kt` (delete the old composable)
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/TodayScreenTest.kt`

**Interfaces:**
- Consumes: `taskListSection`, `rememberTimeColumn`.
- Produces: nothing new. After this task the `TaskListSection` composable no longer exists.

- [ ] **Step 1: Write the failing test — a Today of two hundred composes only a fraction**

In `TodayScreenTest.kt`, `aTodayOfTwoHundredComposesOnlyWhatFits`: 200 overdue tasks, List view,
same shape as Task 1's.

- [ ] **Step 2: Run it to verify it fails**

Expected: FAIL — 200 of 200 composed.

- [ ] **Step 3: Give each Today body its own `LazyColumn`**

The screen's outer `Column` + `verticalScroll` goes. The `if (state.dayShown)` branch becomes a
`LazyColumn` and the `else` branch another, each carrying `graphicsLayer { alpha = bodyAlpha }`,
`blockInputWhile(bodyAlpha < VISIBLE_ENOUGH)` and `testTag("screen-Today")`; `arrived` and
`animateFloatAsState` stay above both, or an item's disposal would reset the fade. Each body gets
its own `rememberLazyListState()`: one shared state restores by item index and would land in the
wrong part of the other body.

`ScreenHeader`, the chip, `FoldedRepeatsRow` and the *Zítra* row become items of whichever body is
showing, keyed `"today/…"`. List view's sections are `"overdue"`, `"beforeNow"`, `"afterNow"`,
`"anytime"`, with `NowRow` as `item(key = "today/now")`.

- [ ] **Step 4: Rebuild the rail as a sibling of the list**

Wrap List view's `LazyColumn` in a `Box`. The rail goes first, so it is still drawn behind the rows,
as a `Box` keeping `testTag("today-rail")`, its top offset and height read from
`listState.layoutInfo` — the first item's top + `RailInset` to the last item's bottom − `RailInset`,
clamped to the viewport. Read it in the layout or draw phase, not in composition, or the screen
recomposes on every scroll frame.

- [ ] **Step 5: Run `TodayScreenTest` and `ViewMorphTest`**

Expected: PASS, including `theArrivingBodyDoesNotTakeTapsWhileItIsInvisible` and the four
`today-rail` assertions, unchanged.

- [ ] **Step 6: Delete the `TaskListSection` composable and fix the stale comment**

Remove the composable from `TaskListSection.kt` now that no caller is left; `rememberTimeColumn` and
`taskListSection` stay. Correct `MinGridHeight` → `MinHourHeight` in the comment at
`TodayScreen.kt:197`.

- [ ] **Step 7: Run the whole unit and device suites**

Expected: `gradlew.bat testDebugUnitTest` PASS; the device suite's tail 0 failures.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt app/src/main/java/cz/olda/tasks/ui/components/TaskListSection.kt app/src/androidTest/java/cz/olda/tasks/ui/today/TodayScreenTest.kt
git commit -m "feat: Today's list view builds only the rows it can show"
```

---

### Task 7: Today's Day view, and the overdue strip

**Files:**
- Modify: `ui/today/day/OverdueBanner.kt`
- Modify: `ui/today/TodayScreen.kt:276-315`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/today/DayFurnitureTest.kt`

**Interfaces:**
- Consumes: `rememberFoldingRows`, `FoldingRow`, `FoldingRows.collapsing`.
- Produces:
  ```kotlin
  internal fun LazyListScope.overdueRows(
      rows: FoldingRows,
      onOpenTask: (Long) -> Unit,
      onToggleDone: (Long) -> Unit,
      itemModifier: Modifier = Modifier,
      gestures: RowGestures? = null,
  )
  ```

- [ ] **Step 1: Write the failing test — a Day view of two hundred overdue composes only a fraction**

In `DayFurnitureTest.kt`, `aDayOfTwoHundredOverdueComposesOnlyWhatFits`.

- [ ] **Step 2: Run it to verify it fails**

Expected: FAIL — 200 of 200 composed, because the strip is one item.

- [ ] **Step 3: Turn `OverdueBanner` into `overdueRows`**

One item per row, keyed `"overdue-strip/<task id>"`. The banner is reproduced on the rows:
`errorContainer` at 0.35 alpha as each row's background, 1.dp of that colour above and below each
row's content in place of the 2.dp gap between them, 4.dp at the two ends,
`RoundedCornerShape(10.dp)` on the first row's top corners and the last row's bottom corners. Each
row carries `testTag("grid-overdue-row")`. `timeColumn = null` and `showDate = true`, as now — the
strip measures no shared date column, so each row is as wide as its own date.

- [ ] **Step 4: Make Day view's body items**

`TodayScreen.kt:276-315`. `overdueRows` first (only when `state.isToday`), then the grid as
`item(key = "today/grid")`, then `AnytimeStrip` as `item(key = "today/anytime")`. The grid keeps its
own measurement and its explicit `.height(…)`; it reads no incoming constraint, so a lazy item's
constraints are the ones it already had. The 8.dp between blocks becomes each item's `gapAbove`.

- [ ] **Step 5: Rewrite the `grid-overdue` assertions**

`DayFurnitureTest.kt:196, 200, 202, 214, 234, 255, 260`. Each asks the same question of the rows:
"the banner is displayed" becomes the first `grid-overdue-row` is displayed; `:202`'s
`banner.bottom <= grid.top` becomes the **last** `grid-overdue-row`'s bottom against the grid's top;
`:200`'s `hasAnyDescendant` becomes a direct `task-<id>` lookup; `:260`'s "no banner" becomes no
`grid-overdue-row` nodes. **Report this list in the final message** — it is the design's one
accounted-for test change.

- [ ] **Step 6: Run `DayFurnitureTest`, `OverdueFoldTest`, `DayGridTest`, `DayDragTest`, `DayGlanceTest`**

Expected: PASS. `OverdueFoldTest`'s two tests are the fold in the strip and must not change.

- [ ] **Step 7: Write the Review Focus test for this task**

First read `SyncRefreshBox.kt` and the existing test that already asserts a pull-to-refresh fires
(grep the device tests for `swipeDown`), and pin this test's assertion exactly the way that one
does — a tag on the indicator if there is one, otherwise the sync call on the fake ViewModel.

```kotlin
@Test fun dayViewStillPullsToRefreshWhenNothingScrolls() {
    // One timed task and no overdue, so the day fits and the lazy list has nothing to scroll.
    runBlocking { timed("Porada", 10 * 60, 60) }
    showDayView()
    rule.onNodeWithTag("screen-Today").performTouchInput { swipeDown() }
    // <the same assertion the existing pull-to-refresh test makes>
}
```

**Also expected, and not a defect:** `DayGrid`'s `BackHandler` (`DayGrid.kt:86`) and its
`onGloballyPositioned` bounds (`DayGrid.kt:110-113`) go away if the grid item is ever disposed. You
cannot drag onto a grid you cannot see, so leave them where they are; do not hoist them.

- [ ] **Step 8: Run the whole unit and device suites**

Expected: `gradlew.bat testDebugUnitTest` PASS; the device suite's tail 0 failures.

- [ ] **Step 9: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/ui/today/day/OverdueBanner.kt app/src/main/java/cz/olda/tasks/ui/today/TodayScreen.kt app/src/androidTest/java/cz/olda/tasks/ui/today/DayFurnitureTest.kt
git commit -m "feat: the day view builds only the rows it can show"
```

---

## What to tell Olda at the end

Three things only his thumb can judge, because nothing in either suite can see them:

1. **The fold**, in the Day view's overdue strip and in a list — it is the machinery this change
   moved, and the one he confirmed by thumb in 0.16.
2. **The gap a row leaves**, which now folds with the row instead of standing for a moment.
3. **Scrolling and pull-to-refresh** on Today in both views, and the line behind the rows in the
   list view.
