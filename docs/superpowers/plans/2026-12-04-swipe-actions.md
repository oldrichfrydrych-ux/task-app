# Swipe Actions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A task row answers a swipe with the action Olda chose for that side, and a long press with a sheet holding all four, on every screen that lists tasks.

**Architecture:** One wrapper composable carries both gestures and is used by the two places that draw a `TaskRow` — `TaskListSection` and `OverdueBanner`. The mapping is one app-wide setting, read once in `AppShell` and handed down as a composition local. Completion goes through the existing `rememberCompletionUndo`; a day move goes through a new repository function that slips one occurrence of a repeat instead of moving the series, which needs a new column.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3 (`SwipeToDismissBox`, `ModalBottomSheet`), Room (schema 4 → 5).

**Spec:** `docs/superpowers/specs/2026-12-04-swipe-actions-design.md`

## Global Constraints

- Package `cz.olda.tasks`, minSdk 29, one `app` module, Gradle Kotlin DSL.
- `data/` and the parser take **no `android.*` imports and no `Context`** (Phase 8). `SwipeAction` lives in `ui/`, stored as text, the way `SoundLevel` does.
- **User-facing text only in `app/src/main/res/values/strings.xml`, in English.** Code identifiers in English. The pill says `DONE` / `TOMORROW` / `RESCHEDULE` / `DELETE`; the sheet says *Done*, *Tomorrow*, *Reschedule…*, *Delete*; Settings says **Gestures**, *Swipe right*, *Swipe left*.
- No new library and no new permission without asking Olda first.
- Unit tests: `gradlew.bat testDebugUnitTest`. Device tests: build `assembleDebug assembleDebugAndroidTest`, `adb install -r` both, then `adb shell am instrument -w cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner`. **Never the `connectedDebugAndroidTest` Gradle target** — it uninstalls the app and takes Olda's real tasks with it. One phone: never two device runs at once, and it must be awake.
- Room tests (`data/`) live in `app/src/androidTest`; pure-Kotlin tests in `app/src/test`.
- Commit at the end of every task, then push.
- Defaults: swipe right **Done**, swipe left **Reschedule**. Snooze is not an action. The hour is never changed by any of this.

## Review Focus

Five things the spec implies that no task's own happy path exercises. Each has its test named in the task that owns the code.

1. **A second gesture before the first one's snackbar has gone.** The tracker holds one id; a swipe on row B while row A is still folding must not strand A on screen or fold B early. — Task 7.
2. **The task is gone underneath.** `moveDay` on a deleted or missing task returns null and must write nothing and raise no snackbar; the same shape `reschedule` already has. — Task 2, Task 4.
3. **A repeat whose rule cannot be read.** `nextOccurrence` returns null for a bad rule; slipping such a task must still move the day and still complete cleanly, creating nothing. — Task 2.
4. **The phone's "Remove animations" is on.** `LocalAnimationsEnabled` is false: the swipe must still fire and the row must still leave, with no fold and no spring. — Task 7.
5. **A large font scale and a long word.** `RESCHEDULE` in the pill at the largest text size must not force the row taller or clip mid-word; the row already restacks at narrow widths. — Task 5.

---

### Task 1: The `seriesAnchor` column and migration 4 → 5

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/entity/TaskEntity.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/Migrations.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/AppDatabase.kt:50` (`SCHEMA_VERSION`)
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt:64` (`addMigrations`)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/MigrationTest.kt`
- Generated: `app/schemas/cz.olda.tasks.data.AppDatabase/5.json` (committed)

**Interfaces:**
- Consumes: nothing.
- Produces: `TaskEntity.seriesAnchor: Long?` (local epoch day, default null); `MIGRATION_4_5`.

- [ ] **Step 1: Write the failing test** in `MigrationTest.kt`, in the shape the version-4 test already uses

```kotlin
@Test fun migration_4_to_5_keeps_tasks_and_gives_them_no_anchor() {
    helper.createDatabase(DB, 4).use { db -> /* insert one task with a dueDate and a recurrence */ }
    helper.runMigrationsAndValidate(DB, 5, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).use { db ->
        // the task is still there, its dueDate and recurrence unchanged, and seriesAnchor is null
    }
}
```

- [ ] **Step 2: Run it and watch it fail** — device run as the Global Constraints describe. Expected: unresolved reference `MIGRATION_4_5`.

- [ ] **Step 3: Add the column and the migration**

Add `seriesAnchor: Long? = null` to `TaskEntity`, with a KDoc saying what null means: *the due date is the anchor*, which is every task that has never slipped. Add `MIGRATION_4_5` beside the others — one `ALTER TABLE tasks ADD COLUMN seriesAnchor INTEGER DEFAULT NULL`, with the same kind of comment `MIGRATION_3_4` carries. Raise `SCHEMA_VERSION` to 5 and add `MIGRATION_4_5` to `addMigrations`.

- [ ] **Step 4: Run it and watch it pass.** The build also writes `app/schemas/.../5.json`; it is committed, as 1–4 are.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data app/src/main/java/cz/olda/tasks/AppContainer.kt app/schemas app/src/androidTest/java/cz/olda/tasks/data/MigrationTest.kt
git commit -m "feat: a column for where a repeat's series was"
```

---

### Task 2: `moveDay`, the slip, and what undo puts back

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt` (`TaskWhen:39`, `putBack:190`, `setDone:282`)
- Modify: `app/src/main/java/cz/olda/tasks/data/dao/TaskDao.kt` (`setWhen:309`, `completeAndCreateNext:486`)
- Modify: `app/src/main/java/cz/olda/tasks/ui/task/TaskDetailViewModel.kt` (`setDueDate`)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/TaskRepositoryTest.kt`, `app/src/androidTest/java/cz/olda/tasks/data/RecurringCompletionTest.kt`

**Interfaces:**
- Consumes: `TaskEntity.seriesAnchor` (Task 1).
- Produces:
  - `data class TaskWhen(dueDate: LocalDate?, dueMinute: Int?, durationMinutes: Int?, seriesAnchor: LocalDate?)`
  - `suspend fun TaskRepository.moveDay(id: Long, date: LocalDate): TaskWhen?`
  - `suspend fun TaskRepository.putBack(id: Long, previous: TaskWhen)` — now restores the anchor too.

- [ ] **Step 1: Write the failing tests**

In `TaskRepositoryTest`:

```kotlin
@Test fun moveDay_keeps_the_hour_and_the_length()        // dueMinute and durationMinutes unchanged
@Test fun moveDay_gives_an_undated_task_a_day()          // dueDate set, dueMinute still null
@Test fun moveDay_returns_null_for_a_task_that_is_gone() // and writes nothing   [Review Focus 2]
@Test fun moveDay_sets_the_anchor_only_for_a_repeat()    // no recurrence -> seriesAnchor stays null
@Test fun a_second_slip_leaves_the_anchor_where_it_was()
@Test fun putBack_restores_day_hour_length_and_anchor()
```

In `RecurringCompletionTest`:

```kotlin
@Test fun a_weekly_monday_task_slipped_to_tuesday_comes_back_on_monday()
@Test fun the_occurrence_a_completion_creates_carries_no_anchor()
@Test fun slipping_a_task_whose_rule_cannot_be_read_still_completes_and_creates_nothing()  // [Review Focus 3]
@Test fun setting_a_date_on_task_detail_clears_the_anchor()
```

- [ ] **Step 2: Run them and watch them fail** — device run. Expected: unresolved reference `moveDay`.

- [ ] **Step 3: Implement**

- `TaskWhen` gains `seriesAnchor: LocalDate?`; `whenOf` reads it; `putBack` writes it through `setWhen`, which gains the column.
- `moveDay(id, date)`: read the task, return null if it is missing or deleted (same guard `reschedule` uses), then write `dueDate = date` and — only when `recurrence != null` — `seriesAnchor = seriesAnchor ?: old dueDate`. A new DAO query writes exactly those two columns and `updatedAt`, touching neither the hour nor the length.
- `setDone` computes the next occurrence from `task.seriesAnchor ?: task.dueDate`.
- `completeAndCreateNext`'s `task.copy(...)` adds `seriesAnchor = null` to the columns it already nulls.
- `TaskDetailViewModel.setDueDate` clears the anchor.

- [ ] **Step 4: Run them and watch them pass**, and run the whole device suite: the repeat and sync tests are the ones a wrong anchor breaks.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: a gesture slips one occurrence, an edit moves the series"
```

---

### Task 3: `SwipeAction`, the mapping, and where it is read

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/SwipeAction.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/SettingsRepository.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/AppShell.kt:143` (beside `soundCue`), `:182` (the provider block)
- Test: `app/src/test/java/cz/olda/tasks/ui/SwipeActionTest.kt`, `app/src/androidTest/java/cz/olda/tasks/data/SettingsRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `enum class SwipeAction(val stored: String) { Done("done"), Tomorrow("tomorrow"), Reschedule("reschedule"), Delete("delete"), None("none") }` with `companion object { fun fromStored(value: String?, default: SwipeAction): SwipeAction }`
  - `data class SwipeMapping(val right: SwipeAction, val left: SwipeAction)` with `companion object { val Default = SwipeMapping(Done, Reschedule) }`
  - `fun SwipeMapping.withPick(side: SwipeSide, action: SwipeAction): SwipeMapping` and `enum class SwipeSide { Right, Left }`
  - `val LocalSwipeMapping: ProvidableCompositionLocal<SwipeMapping>` — `staticCompositionLocalOf { SwipeMapping.Default }`, so a screen composed without the shell (every screen test) gets the defaults rather than a process-wide singleton.
  - `SettingsRepository.GESTURE_SWIPE_RIGHT = "gesture.swipeRight"`, `GESTURE_SWIPE_LEFT = "gesture.swipeLeft"`, `fun observeSwipeMapping(): Flow<Pair<String?, String?>>` — `data/` moves the strings and does not know what they mean, as it does for the theme and the sound level.

- [ ] **Step 1: Write the failing tests** in `SwipeActionTest` (pure Kotlin, no Android)

```kotlin
@Test fun an_unknown_stored_value_reads_as_the_default()
@Test fun the_defaults_are_done_on_the_right_and_reschedule_on_the_left()
@Test fun picking_the_action_the_other_side_holds_swaps_them()      // right=Done,left=Reschedule; pick Done on the left -> right=Reschedule,left=Done
@Test fun picking_none_does_not_swap_anything()                     // None may sit on both sides
@Test fun picking_what_this_side_already_holds_changes_nothing()
```

And in `SettingsRepositoryTest`: writing a mapping and reading it back; an absent key reading as the default.

- [ ] **Step 2: Run them and watch them fail** — `gradlew.bat testDebugUnitTest --tests '*SwipeActionTest*'`. Expected: unresolved reference.

- [ ] **Step 3: Implement `SwipeAction.kt` and the two settings keys**, then read the mapping in `AppShell` from `container.settingsRepository.observeSwipeMapping()` — collected with `collectAsStateWithLifecycle`, mapped through `fromStored` — and provide `LocalSwipeMapping` in the existing `CompositionLocalProvider` beside `LocalSoundCue`.

- [ ] **Step 4: Run them and watch them pass.**

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: the four row actions and the mapping he sets"
```

---

### Task 4: The reschedule sheet

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/ReschedulePickerSheet.kt`
- Create: `app/src/main/java/cz/olda/tasks/ui/components/DayMoveUndo.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/ReschedulePickerSheetTest.kt`

**Interfaces:**
- Consumes: `TaskRepository.moveDay`, `putBack`, `TaskWhen` (Task 2).
- Produces:
  - `@Composable fun ReschedulePickerSheet(taskTitle: String, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit)`
  - `@Composable fun rememberDayMoveUndo(onMove: suspend (Long, LocalDate) -> TaskWhen?, onPutBack: (Long, TaskWhen) -> Unit): (Long, LocalDate) -> Unit`

New strings: `reschedule_title` ("Reschedule “%1$s”"), `reschedule_today`, `reschedule_tomorrow`, `reschedule_next_week`, `reschedule_pick_date` ("Choose a date…"), `task_moved_to_day` ("Moved to %1$s").

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun it_offers_today_tomorrow_next_week_and_a_date()
@Test fun each_row_shows_the_date_it_means()            // tomorrow's row carries tomorrow's date
@Test fun picking_tomorrow_hands_back_tomorrows_date()
@Test fun choose_a_date_opens_the_date_picker()
```

- [ ] **Step 2: Run it and watch it fail** — device run. Expected: unresolved reference.

- [ ] **Step 3: Implement the sheet**, modelled on `ui/task/RepeatPickerSheet.kt`: a `ModalBottomSheet` wrapping stateless content, rows at least 48 dp, each row's date formatted with the existing `formatDueDay`. *Choose a date…* opens the Material `DatePickerDialog` the task detail screen already uses; *Next week* means the next Monday after today.

`rememberDayMoveUndo` is `rememberWhenUndo` in `ui/today/day/RescheduleUndo.kt` with a `LocalDate` in place of the minute: write, and if it returns non-null show `task_moved_to_day` with Undo, playing `Cue.Undo` and calling `onPutBack` when it is tapped. **A null return raises no snackbar** [Review Focus 2]. No sound on the move itself.

- [ ] **Step 4: Run it and watch it pass.**

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: the reschedule sheet and its undo"
```

---

### Task 5: The swipe — the pill and the threshold

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/SwipeActionBox.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/SwipeActionBoxTest.kt`

**Interfaces:**
- Consumes: `SwipeAction`, `SwipeMapping`, `LocalSwipeMapping` (Task 3).
- Produces: `@Composable fun SwipeActionBox(onAction: (SwipeAction) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit)` — reads the mapping from `LocalSwipeMapping` itself, so no caller passes it.

New strings: `swipe_done`, `swipe_tomorrow`, `swipe_reschedule`, `swipe_delete` — the pill's words, in capitals as drawn.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun a_swipe_right_past_the_threshold_fires_the_right_hand_action()
@Test fun a_swipe_that_stops_short_fires_nothing_and_leaves_the_row_in_place()
@Test fun a_side_set_to_none_fires_nothing()
@Test fun the_pill_names_the_action_that_would_fire()
@Test fun a_vertical_drag_still_scrolls_the_list_underneath()
@Test fun the_pill_does_not_grow_the_row_at_the_largest_font_scale()   // [Review Focus 5]
```

- [ ] **Step 2: Run it and watch it fail** — device run. Expected: unresolved reference.

- [ ] **Step 3: Implement with `SwipeToDismissBox`**

`rememberSwipeToDismissBoxState` with `confirmValueChange` calling `onAction` and **returning false for `Tomorrow` and `Reschedule`** so the row springs back, true for `Done` and `Delete` so it stays off while the list removes it. `enableDismissFromStartToEnd` / `...EndToStart` follow whether that side's action is `None`. `positionalThreshold` is the default quarter-width. The background slot draws the pill: a `Row` with the icon and the capitalised word inside a `CircleShape` background, aligned to the swiped edge, its colour from `swipeColor(action)` — `Done` the palette's Green through `textShade`, `Tomorrow` and `Reschedule` `colorScheme.primary`, `Delete` `colorScheme.error`. The pill's text is `labelSmall` with `maxLines = 1`; the box never sets a height of its own.

- [ ] **Step 4: Run it and watch it pass.**

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: the swipe, and the pill that says what it will do"
```

---

### Task 6: The long press and its sheet

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/RowActionSheet.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/components/TaskRow.kt:96` (the signature) and its `clickable` (around `:240`)
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/RowActionSheetTest.kt`, `app/src/androidTest/java/cz/olda/tasks/ui/components/TaskRowTest.kt`

**Interfaces:**
- Consumes: `SwipeAction` (Task 3).
- Produces:
  - `TaskRow(..., onLongClick: (() -> Unit)? = null)` — the inner `Row`'s `clickable` becomes `combinedClickable`; a null `onLongClick` leaves the row exactly as it is today.
  - `@Composable fun RowActionSheet(taskTitle: String, onPick: (SwipeAction) -> Unit, onDismiss: () -> Unit)` — four rows, `Delete` in `colorScheme.error`.

New strings: `row_actions_done`, `row_actions_tomorrow`, `row_actions_reschedule`, `row_actions_delete` (sentence case, unlike the pill's).

- [ ] **Step 1: Write the failing tests**

```kotlin
// TaskRowTest
@Test fun a_long_press_calls_on_long_click()
@Test fun a_row_without_on_long_click_still_opens_on_a_tap()
// RowActionSheetTest
@Test fun it_names_the_task_and_offers_all_four()
@Test fun picking_a_row_hands_back_that_action()
```

- [ ] **Step 2: Run them and watch them fail** — device run.

- [ ] **Step 3: Implement.** `combinedClickable` in `TaskRow` with a short haptic on the press landing, the same `performHapticFeedback` the Day view's lift uses. `RowActionSheet` is a `ModalBottomSheet` shaped like Task 4's.

- [ ] **Step 4: Run them and watch them pass**, and the whole `TaskRowTest` with them: the row's layout maths must be untouched.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: a long press opens the rest of the actions"
```

---

### Task 7: A row that leaves by a gesture folds

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/ui/components/CompletionUndo.kt` (`CompletionTracker`)
- Modify: `app/src/main/java/cz/olda/tasks/ui/components/TaskListSection.kt:80-110`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/TaskListSectionTest.kt`

**Interfaces:**
- Produces: `CompletionTracker.justActedOn: Long?` replacing `justCompleted`, with the same no-op default object and the same composition local. Everything that writes `justCompleted` today writes this instead; the fold reads it.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun a_row_that_left_after_a_gesture_folds()
@Test fun a_row_that_left_for_any_other_reason_just_goes()
@Test fun a_gesture_on_a_second_row_while_the_first_folds_folds_both()   // [Review Focus 1]
@Test fun with_animations_off_the_row_leaves_at_once_and_nothing_breaks() // [Review Focus 4]
```

- [ ] **Step 2: Run them and watch them fail** — device run.

- [ ] **Step 3: Implement.** Rename the tracker's property and widen its KDoc: it marks *the task a gesture just acted on*, whatever the gesture was, which is exactly the distinction that keeps a search re-querying from folding every row. The section's `folding` map already holds more than one row; the test above is what proves it. Keep the 120 ms hold and the existing enter and exit transitions.

- [ ] **Step 4: Run them and watch them pass**, with the whole `TaskListSectionTest`.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: a row that leaves because of a gesture folds away"
```

---

### Task 8: The five screens and the overdue strip

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/components/TaskRowActions.kt`
- Modify: `TodayViewModel.kt`, `UpcomingViewModel.kt`, `InboxViewModel.kt`, `SearchViewModel.kt`, `ListDetailViewModel.kt`
- Modify: `TaskListSection.kt`, `OverdueBanner.kt`, and the five screens that call them
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/components/TaskListSectionTest.kt`, `app/src/androidTest/java/cz/olda/tasks/ui/today/TodayScreenTest.kt`

**Interfaces:**
- Consumes: everything above.
- Produces:
  - `interface TaskRowActions { fun complete(id: Long); fun undoCompletion(id: Long); suspend fun moveDay(id: Long, date: LocalDate): TaskWhen?; fun putBack(id: Long, previous: TaskWhen); fun delete(id: Long); fun restore(id: Long) }` — the five ViewModels implement it; `complete` and `undoCompletion` already match.
  - `@Composable fun rememberRowGestures(actions: TaskRowActions, cue: (Long) -> Cue = { Cue.Done }): RowGestures`, where `RowGestures` carries `onSwipe: (Long, SwipeAction) -> Unit` and `onLongPress: (Long) -> Unit` and owns the two sheets and the three undos.
  - `TaskListSection(..., gestures: RowGestures? = null)` and `OverdueBanner(..., gestures: RowGestures? = null)` — null means no gestures, so existing tests compose unchanged.

- [ ] **Step 1: Write the failing test**

```kotlin
// TaskListSectionTest
@Test fun a_swipe_on_a_row_completes_it_through_the_completion_undo()   // the Zpět snackbar appears
@Test fun a_swipe_set_to_delete_removes_the_row_and_offers_undo()
// TodayScreenTest
@Test fun a_row_in_the_overdue_strip_swipes_too()
```

- [ ] **Step 2: Run them and watch them fail** — device run.

- [ ] **Step 3: Implement.** Each ViewModel gains the four missing methods, three lines each, calling the repository in `viewModelScope` — `TodayViewModel`'s `reschedule`/`putBack` show the shape, including the `async` a suspending one needs. `TaskListSection` and `OverdueBanner` wrap each row in Task 5's `SwipeActionBox` and pass Task 6's `onLongClick`, but only when `gestures` is non-null. Each screen builds its `RowGestures` once and hands it to its sections. `rememberRowGestures` wires `Done` to `rememberCompletionUndo` (passing the screen's own `cue`), `Tomorrow` and the sheet's picks to `rememberDayMoveUndo`, and `Delete` to a delete with `Cue.Delete` and an Undo snackbar backed by `restore`.

**Two things not to do here.** `ConfirmDeleteDialog` is not touched: it keeps playing `Cue.Delete`, because it is still the one door lists and headings are deleted through, and silencing it would be a change to shipped behaviour nobody asked for. And no gesture goes on the Day view's time blocks, the subtask rows on task detail, or the folded "recurring hidden" row — the first already answers a long press with a lift, and the others are not rows in a list.

- [ ] **Step 4: Run them and watch them pass**, then the whole device suite.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: the gestures on every screen that lists tasks"
```

---

### Task 9: Settings → Gestures

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/ui/settings/GestureSection.kt`
- Modify: `app/src/main/java/cz/olda/tasks/ui/settings/SettingsScreen.kt`, `SettingsViewModel.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/ui/settings/SettingsScreenTest.kt`

**Interfaces:**
- Consumes: `SwipeMapping`, `withPick`, the two settings keys (Task 3).
- Produces: `@Composable fun GestureSection(mapping: SwipeMapping, onPick: (SwipeSide, SwipeAction) -> Unit, modifier: Modifier = Modifier)`; `SettingsViewModel.pickSwipeAction(side: SwipeSide, action: SwipeAction)`, which applies `withPick` and writes **both** keys.

New strings: `settings_gestures` ("Gestures"), `gesture_swipe_right`, `gesture_swipe_left`, `gesture_none` ("Nothing"), and the four action names reused from Task 6.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun the_gesture_rows_show_the_current_mapping()
@Test fun picking_an_action_writes_it()
@Test fun picking_the_other_sides_action_swaps_them_on_screen()
```

- [ ] **Step 2: Run it and watch it fail** — device run.

- [ ] **Step 3: Implement.** Two rows under a *Gestures* heading, placed after `SoundSection` in `SettingsScreen`. Each row shows its side's name and its current action and opens a short picker of the five choices; follow whatever `SettingsScreen` already does for a short choice, as `SoundSection` does with a segmented row. Rows at least 48 dp.

- [ ] **Step 4: Run it and watch it pass.**

- [ ] **Step 5: Commit**

```bash
git commit -am "feat: Gestures in Settings, so both sides are his to set"
```

---

### Task 10: The spec, `docs/design.md` and 0.12

**Files:**
- Modify: `docs/design.md`
- Modify: `app/build.gradle.kts` (`versionName`, `versionCode`)

- [ ] **Step 1: Run the whole suite** — `gradlew.bat testDebugUnitTest`, then the device suite as the Global Constraints describe. Both green before anything below.

- [ ] **Step 2: Rewrite the docs.** Replace *Later: swipe actions* with a **Gesta na řádku** section beside Sound, written as what was built: the two swipes and the mapping, the long press and its sheet, the four actions, the reschedule sheet, delete without a dialog, the colours, and where the gestures are and are not. Add the slip to **Recurring tasks**: a gesture moves one occurrence, an edit moves the series. Note the schema at 5.

- [ ] **Step 3: Bump the version** to 0.12 and commit.

```bash
git commit -am "chore: 0.12 - swipe and long-press actions on a task row"
```

- [ ] **Step 4: Push, and cut the release** — the GitHub release per phase, the APK attached as `tasks-0.12.apk`.

- [ ] **Step 5: Tell Olda what to check on his phone**, in plain language: that his old tasks are all still there after the database change, that a swipe does what he set it to, that pushing a weekly task to another day does not move it permanently, and that Settings → Gestures survives a restart.

---

## Notes for whoever executes this

- **Task 1 changes the database.** Back up Olda's real tasks before the first device run of this plan, the way the memory note describes (`adb exec-out`, never `shell cat`), and never run the `connectedDebugAndroidTest` Gradle target.
- **A backup file made by 0.12 cannot be restored into 0.11.** `BackupCheck` already refuses a database from a later version, which is correct and needs no change — but it is worth knowing before telling Olda to try an old file.
- Tasks 1 → 2 and 3 → 5 → 8 are chains; 4, 6, 7 and 9 need only what their Interfaces blocks name.
- The pill's colours are the only place a new colour value appears. Take Green from `ui/theme/ListPalette.kt` rather than typing `#23865A` again.
