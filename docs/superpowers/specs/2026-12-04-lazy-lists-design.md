# Lazy task lists — design

**Date:** 4 December 2026
**Status:** awaiting Olda's approval
**Spec it serves:** `docs/design.md` (no new behaviour; this is how the existing screens are built)

## Intent

Every screen in the app that lists tasks composes and measures **every row it has**, on screen or
not. Each is a `Column` inside a `verticalScroll`, which has no notion of a viewport: a hundred
overdue tasks is a hundred `TaskRow`s built, measured and laid out before the first frame.

Nothing is slow today. At Olda's ~30 tasks this costs nothing measurable, and the 0.13 performance
audit graded it "revisit when a screen's first frame is visibly late, not before".

**Why now is Olda's own reason, and it is not performance:** *"nechci aby aplikace i v případné
budoucnosti trpěla nedostatky a já jí musel předělávat později."* Moving to `LazyColumn` later
means rewriting the shape of every list screen later. Doing it now costs the same work at a moment
he has chosen. That is the whole case — this change buys him nothing he can see today, and it is
not meant to.

Deliberately **out of scope** for the same reason: the audit's database findings (two queries for
the same day, a missing composite index) carry no rewrite risk. An index is additive and can be
added any afternoon. They stay on the list.

## Goals

- **No task row is composed or measured until it can be seen.** One exception, inherent to the
  design rather than to this change: a section measures the widest date among *all* its rows to
  size the column every title starts after, so those dates are still formatted and text-measured
  off screen. See *Proving it*.
- Every screen that lists tasks: Today (both views), Upcoming, Inbox, Search, a list's detail.
- Nothing Olda can see changes. Same layout, same spacing, same fold, same gestures, same
  pull-to-refresh, same scroll positions.
- Shipped in three stages, each green and installable on its own.

## Non-goals

- **Sticky section headers.** `LazyColumn` makes them cheap and Upcoming's day headers are the
  obvious candidate, but that is a visible change to how the app reads and Olda has not asked for
  it. Possible afterwards, as its own decision.
- **Paging or windowing the data.** Room still returns the whole list; this is about composition,
  not queries.
- `LazyColumn` on screens that are forms rather than task lists — Settings, the theme editor, task
  detail, Lists, the quick-add card. They are bounded by their own content.
- **Capping the overdue strip.** Day view's strip has no ceiling and never has; a hundred overdue
  rows would push the grid off the bottom whether the strip is lazy or not. That is a question for
  `docs/design.md`, not for this change.

## Anti-goals

Things that would make this a failure even if every row went lazy:

- **A scroll that feels different.** Fling, overscroll and pull-to-refresh must feel as they do now.
- **A fold that breaks.** A row Olda ticks must still hold, strike through and collapse. This was
  three releases' worth of work today and must not regress. The fold's machinery is the single
  riskiest thing this change touches — see *The fold moves above the items*.
- **State that resets when a row scrolls out** — and, just as bad, **state that is restored when it
  should not be.** Lazy items are disposed and their saveable state is kept; both directions bite.
- **Making the codebase harder to follow.** The spec's own anti-goal. A `LazyListScope` extension
  reads less plainly than a composable, and that cost has to be paid back in how screens read.

## Constraints

- `LazyColumn` **cannot nest inside a `verticalScroll`**. On Today and Upcoming the whole screen
  scrolls — header included, by deliberate design (`TodayScreen.kt:190-200`: the grid needs room to
  keep its floor, and the *Zítra* row must stay reachable). So each screen becomes **one**
  `LazyColumn` whose items include its furniture, not a lazy list nested in the current one.
  (Today, whose two bodies are an `if`/`else`, gets one per body — see below.)
- A `LazyListScope` **builder** block is not a composable scope: `remember` and
  `rememberTextMeasurer` cannot be called where `item {}` and `items {}` are *declared*. The
  content lambdas they take **are** composable, so only state that must outlive a single item has
  to move up. Hoisting more than that is a cost, not a safety margin.
- **Item keys must be unique across the whole list**, not per section, and Bundle-savable (`Long`
  and `String` are; a data class is not).
- `FoldingRows` and `Folding` are `internal` (`FoldingRows.kt:29,57`), so `taskListSection` and
  `rememberTimeColumn` must be declared `internal` too, or they will not compile.
- `PullToRefreshBox` (`SyncRefreshBox.kt`) and the bar-slimming `onPreScroll` hook
  (`AppShell.kt:175-183`) both route through `scrollable`, so both work over a `LazyColumn`. This
  is how nested scroll works, not something `SyncRefreshBox.kt` itself states. The one case that
  genuinely wants a device check: **Day view with content that fits**, where pull-to-refresh hangs
  off the screen's own `verticalScroll` today and must still fire when the lazy list has nothing
  to scroll.
- `DayGrid` **reads no incoming height constraint**: it takes 45% of the screen height, floors the
  *hour* at `MinHourHeight` (18.dp, `DayGrid.kt:53`) and sets an explicit `.height(…)`. So it is
  indifferent to being a lazy item. (There is no `MinGridHeight`; the comment at
  `TodayScreen.kt:197` names it and should be corrected while we are in there.)
- Device tests that drive scrolling live in Settings, the theme editor, task detail, Lists, the
  colour picker and quick-add — none of which this touches. The wider risk is different: **in a
  lazy list a row that is off screen does not exist**, so any test asserting on a row below the
  fold needs `performScrollToNode` rather than a bare lookup.

## Approaches

**A — every task-list screen becomes one `LazyColumn`. Chosen.**
`TaskListSection` stops being a composable that draws a `Column` and becomes a `LazyListScope`
extension that contributes items. Screens own the `LazyColumn`; their furniture becomes items.

**B — only Inbox, Search and a list's detail.** Cheap, low risk, and leaves the hole exactly where
the list grows fastest: **overdue tasks have no ceiling**, and they are already a screenful on
Olda's Today and only accumulate. He would be rewriting Today in a year — the thing he asked to
avoid. Rejected.

**C — a lazy list nested inside the screen's existing scroll.** Not possible: Compose forbids it,
and where it is coerced to work (a fixed-height box) the inner list gets its own scrollbar and the
screen stops scrolling as one. Rejected.

## How it is built

### The row machinery

`rememberFoldingRows(items)` returns the rows to draw — the live ones plus any the completion
tracker says Olda acted on, spliced back where they were. It is a composable and stays one; it
gets called by the **screen** instead of by the section, because a lazy builder block cannot call
it.

`rememberTimeColumn` is new, lifted out of the block now inside `TaskListSection` that measures the
widest date so every title in a section starts in the same place. It has to move for the same
reason: it calls `rememberTextMeasurer`.

```
// in the screen, a composable
val overdue = rememberFoldingRows(sections.overdue)
val dates   = rememberTimeColumn(overdue.rows, showDate = false)

LazyColumn(state = listState) {
    item(key = "today/header") { ScreenHeader(...) }
    taskListSection(section = "overdue", title = stringResource(R.string.section_overdue), rows = overdue, dates = dates, ...)
}
```

`internal fun LazyListScope.taskListSection(...)` emits an `item` for the header and
`items(rows, key = …, contentType = …)` for the rows, each one the existing `FoldingRow`.

### Keys are composite

`key = section + task id`, and furniture keys are namespaced the same way (`"today/header"`, not
`"header"`).

Not a style choice. **The fold deliberately makes one task exist twice on one screen**:
`DayMoveUndo.kt:57` stamps `justActedOn` before the write, so the old section holds a `leaving`
copy while the new section already has the live row. Swipe a task due Friday to *Zítra* on Upcoming
and both copies are in the same `LazyColumn` — with a bare task id that is
`IllegalArgumentException: Key … was already used`, i.e. the app dies on one ordinary gesture. The
same path exists in Today's List view via *Přeplánovat* (overdue → anytime, beforeNow → afterNow).
And five `taskListSection` calls on Today would each emit `item(key = "header")`, colliding the
same way.

`contentType` is passed as well, so a header slot is never reused for a row.

### The fold moves above the items

Today `FoldingRow` owns the clock: a `LaunchedEffect` waits `HoldMillis`, flips the transition, and
`onGone` fires from a `SideEffect` **inside the row's own composition** (`FoldingRows.kt:143-194`).
Nothing is ever disposed today, so that works.

In a lazy list it does not. Dispose the item mid-fold and the coroutine is cancelled, `onGone`
never fires, and the id stays in `held` indefinitely — so the holder keeps a phantom row at that
index, carrying the pre-write copy of the task, and `tracker.justActedOn` is never cleared. Tick a
row, scroll away, scroll back: it is there again, struck through, and folds a second time. Hoisting
the holder without moving the clock is what makes that permanent rather than impossible.

So **the hold and the release move into `rememberFoldingRows`'s own scope**, above the items: the
holder starts the timer when a row enters `held`, and drops the row once the hold plus the fold's
own length is up, whether or not the row is on screen. `FoldingRow` keeps its `AnimatedVisibility`
and stops owning the timing.

This is the riskiest part of the change, because it is the part Olda confirmed by thumb in 0.16. It
gets the treatment that found the original bug: `MotionTest`'s two measuring tests stay as they
are, and a device test ticks a row, scrolls it out and back, and asserts the row is gone and the
list is the right length.

One harmless leftover: `remember { MutableTransitionState(!entering) }` is re-initialised on a
re-entered slot, so a row that was still unfurling when it scrolled out unfurls again on the way
back. Worth knowing, not worth code.

### Swipe state must not be restored

`rememberSwipeToDismissBoxState` (`SwipeActionBox.kt:86`) is saveable, and a `LazyColumn` keeps a
scrolled-out item's saved state against its key. *Hotovo* and *Smazat* deliberately leave the row
settled off the screen edge (`SwipeActionBox.kt:241-242`). If such a row's data comes back — the
snackbar Undo (`TaskRowActions.kt:176`, `DayMoveUndo.kt:71`) — after its item was disposed, the
restored state can put the row back off-screen: a task that is still there and cannot be seen,
which is exactly the bug `OverdueBanner.kt:51-54` documents.

The swipe state is therefore keyed so an undone row gets a fresh one. Stage 1 gets the device test:
swipe to complete, scroll away, Undo, scroll back, the row is visible.

### Spacing moves onto the items

`verticalArrangement` is uniform across a lazy list; today's gaps are nested and different — 6.dp
between rows in a section (`TaskListSection.kt:62`), 16.dp between sections, 12.dp around Today's
furniture, 8.dp between Day-view blocks, 2.dp in the overdue strip.

Convention: **each item carries the gap above it**, as top padding, except the first. For a row the
padding goes *inside* its `AnimatedVisibility`, so a folding row takes its gap with it instead of
leaving 6.dp standing while the node is still there, which is what `spacedBy` does today. That is a
change during the fold, in the direction the fold wants — so it is on the list of things to look at
on the phone.

The horizontal 20.dp moves onto every item too, not `contentPadding`: `contentPadding` would also
inset `ScreenHeader`, which pads itself (`ScreenHeader.kt:51`).

### Today is two lazy lists, one per body

The two bodies are already an `if`/`else` (`TodayScreen.kt:276-349`) and never coexist. One lazy
list for both would share one `LazyListState`, which restores by **item index**, not pixels:
switching views while scrolled down lands at whatever item holds that index in a completely
different body, and the index survives process death. Two lists keep each view's own place, which
is what the goal asks for.

It also puts the view-morph back on a single wrapper per body — `graphicsLayer { alpha }` and
`blockInputWhile(bodyAlpha < VISIBLE_ENOUGH)` go on each `LazyColumn` itself, not on every item, so
nothing has to be repeated and no item can be left ungated (`ViewMorphTest`
`theArrivingBodyDoesNotTakeTapsWhileItIsInvisible`). `arrived` and its `animateFloatAsState` stay
**above** both lists; inside an item they would reset on disposal and that item would re-fade on
scroll.

### The List view's rail

The vertical line behind the rows is a child `Box` with `matchParentSize()`, inset `RailInset`
(22.dp) top and bottom, at `RailCentre - 1.dp` (`TodayScreen.kt:328-340`). A `LazyColumn` has no
parent box to match and its rows are the items.

It becomes a sibling of the list inside a `Box`: still drawn first and so behind the rows, with its
top and height taken from `listState.layoutInfo` — the first item's top + 22.dp to the last item's
bottom − 22.dp, clamped to the viewport. Read in the layout/draw phase, not in composition, or it
recomposes on every scroll frame.

One node, the same `today-rail` tag, the same pixels. Its four tests only ask whether it exists and
is displayed; none asserts its bounds.

### Day view's overdue strip becomes N items

The strip is a `Column` with a tinted rounded background (`OverdueBanner.kt:42-50`). As a single
lazy item it would stay fully composed — and **that strip is where nearly all of Olda's ticking
lands**, which is the design's own case against approach B. So it becomes one item per row.

The banner is reproduced on the rows: `errorContainer` at 0.35 alpha on each row, 1.dp of that
colour above and below each row's content in place of the 2.dp gap between them, 4.dp at the two
ends, top corners rounded on the first row and bottom corners on the last. The gap between rows is
already banner-coloured today, so this is the same pixels.

What it costs, reported rather than quietly done: the single `grid-overdue` node goes, and five
assertions in `DayFurnitureTest` are rewritten to ask the same questions of the rows — "the banner
sits above the grid" becomes "the last overdue row sits above the grid" (`:202`), and
`hasAnyDescendant` becomes a direct row lookup (`:200`).

Day view's items, in order: the overdue rows, the grid (one item, keeping its own measurement), the
Anytime strip, the *Zítra* row.

### The screens, in three stages

**Stage 1 — the machinery and the three plain screens.** Composite keys, the holder-owned fold, the
swipe-state guard, the spacing convention, `taskListSection`, `rememberTimeColumn`; then Inbox,
Search and a list's detail. Each of those is a header, maybe a chip, and one run of rows — the
design's risk at its lowest, proving the shape before it reaches anything awkward. The fold work
lands here because every later stage depends on it.

**Stage 2 — Upcoming.** A section per day, plus the bare-date row a day of nothing-but-hidden-
repeats draws. Many sections, one lazy list; nothing structurally new, and the first screen where
the composite key earns itself (swipe a Friday task to *Zítra*).

**Stage 3 — Today.** The largest screen (387 lines) and the only one with two bodies. List view
first: two lazy lists, the rail, the view-morph wrapper. Then Day view: the strip as N items, the
grid as one.

### Proving it

The point of this change is invisible, so the test for it cannot be "the screen still works" —
every existing test already says that, and would have said it just as loudly before. **One device
test per stage asserts the thing that is actually new:** a screen given far more tasks than fit
composes only a fraction of them. `TaskRow` is already tagged `task-<id>`, so the count of existing
nodes against a list of 200 is the measurement, and it is the only assertion that distinguishes
this change from doing nothing. Counting needs `onAllNodes` with a prefix matcher on the tag —
`onAllNodesWithTag` matches exactly.

What that test does **not** say: the shared date column still measures every row's date, on screen
or not (`TaskListSection.kt:54-60`), so with 200 tasks the screen still formats and text-measures
200 dates. That is inherent to aligning every title in a section after one column, not a bug this
change introduces — but the count test must not be read as proving it away.

Two more tests carry the risks this change adds, both in Stage 1: a row ticked, scrolled out and
back is gone (the fold's clock); a row swiped to *Hotovo*, scrolled out, undone and scrolled back
is visible (the swipe state).

Everything else is regression cover: the existing 763 device tests and 533 unit tests pass at every
stage, unchanged where possible. Two changes are known and accounted for above — the five
`grid-overdue` assertions, and any row now below the fold that needs `performScrollToNode`. A test
that has to change for any *other* reason is a finding to report, not a line to quietly rewrite.

## Calls I made after the builder check

A reviewer who had not seen this code read the design and found four questions and nine technical
problems. One was Olda's: the fold's clock and the row's gap are the two places this change
reaches back into what 0.16 just got right, and he was asked whether Today should be in scope at
all knowing that. **It should — all five screens, as below.** Everything else is settled here;
these are the calls, so they can be checked while reading:

- **Composite keys** rather than the task id this design first specified. The reviewer found that
  the bare id crashes the app on one swipe; that is a correctness fix, not a preference.
- **The fold's clock moves to the holder.** The original text claimed hoisting the holder *fixed*
  scroll-out mid-fold. It does the opposite. This is the one change that touches 0.16's work.
- **Today becomes two lazy lists, not one.** Keeps each view's scroll place and keeps the
  view-morph on a single wrapper.
- **The rail is driven from `layoutInfo`**, keeping one node and the same pixels.
- **The overdue strip becomes N items** and the banner is reproduced per row; five test assertions
  change.
- **The gap belongs to the item below it**, and a row's gap folds with the row.
- Search resets its lazy state per query: a restored index means nothing when the result set
  changed, and the list is short.
- Bottom clearance keeps the existing 12.dp trailing spacer rather than inventing `contentPadding`
  — `AppShell.kt:233` already pads the nav host by the Scaffold's insets.
- Corrections to this document's own claims: `DayGrid` has no `MinGridHeight` and reads no incoming
  constraint; `SyncRefreshBox.kt` does not itself state anything about nested scroll; the lazy
  content lambdas *are* composable even though the builder block is not.

## Left to the builder

- Whether `taskListSection` takes `FoldingRows` or the raw items plus the hoisted holder — the
  section key and the holder arrive together either way.
- `DayGrid`'s `BackHandler` and its `onGloballyPositioned` bounds go away if the grid item is ever
  disposed. You cannot drag onto a grid you cannot see, so this is a note, not a defect.
- Fix the `MinGridHeight` → `MinHourHeight` comment at `TodayScreen.kt:197` while in there.
