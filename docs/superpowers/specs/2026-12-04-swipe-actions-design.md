# Gesta na řádku — design

4 December 2026. Agreed with Olda in conversation on 4 December, from the "Later: swipe actions"
section `docs/design.md` has carried since 3 December. He picked the look from mockups
(`.superpowers/brainstorm/`, not committed): the pill under the thumb, and the bottom sheet for
the long press.

This is the Phase 6 item "customisable swipe actions". It is the first horizontal gesture on a
task row anywhere in the app.

## Intent

Four things Olda does to a task from a list — tick it, push it to tomorrow, move it to another
day, throw it away — all cost the same today: open the task, do the thing, come back. Only the
tick is cheaper, because the ring is on the row. A swipe makes the two most common ones free, a
long press makes the other two one press away, and **which action sits on which swipe is his**,
because a gesture you have to think about is slower than the menu it replaced.

## Goals

- Swipe a row left or right to act on the task without opening it.
- **Both sides are his to set**, from the app's four row actions or *Nic*, in Settings, and the
  choice survives a restart and a restore from backup.
- A long press opens the rest, so nothing is reachable only by a gesture he has to remember.
- Every one of the four is undoable, as he asked: *Zpět* in a snackbar, never a dialog in the way.
- One gesture, every screen that lists tasks — not a per-screen answer.

## Non-goals

- **A second action per direction** (short swipe vs long swipe). Considered and dropped: four
  actions on two sides would make two of them a guess about where the thumb let go.
- **A per-screen mapping.** One setting for the whole app. He never asked to swipe differently on
  Hledání than on Dnes, and a mapping that changes under you is worse than no mapping.
- **Changing the time of day.** *Přeplánovat* moves the day; the hour stays. The task detail and
  the Day view are where an hour changes.
- **The Day view's time blocks.** They already lift and drag on a long press
  (`ui/today/day/Liftable.kt`) and move by being dragged, which is a better gesture than either of
  these. They get neither the swipe nor the sheet. The rule for the whole app comes out as one
  sentence: **a task row answers the swipe and the long press; a time block answers the drag and
  the lift.**
- **Changing what the Day view's own drop does to a repeat.** `reschedule` keeps its meaning. It
  moves a block inside the day it is already on, so it does not move a series anywhere.
- **Reordering by dragging a row.** Not asked for, and it would want the same long press.
- **Snooze on a gesture.** It exists on the reminder's notification and means an hour there. Olda
  decided on 4 December it does not need a second home: *Přeplánovat* is what he reaches for, and
  snooze moves the ring while leaving the task overdue, which is confusing as a row gesture.
- **Focus.** *Spustit focus* belongs in the long-press sheet when Phase 5 builds it. The sheet is
  shaped so it can be added as a fifth row and nothing else moves.

## Anti-goals

- **A slip of the thumb rewrites data.** `docs/design.md` names this for the Day view's grid and
  it is truer here: five screens, every row, all day. Nothing fires until the thumb lifts past the
  threshold, and everything that fires can be undone from the snackbar.
- **Two ways to complete a task.** A swipe must go through the one door completions already use
  (`rememberCompletionUndo`), or the sound, the streak, the fold and the repeat's next occurrence
  start drifting apart.
- **A scrolling list that fights the thumb.** A vertical drag must still scroll, from anywhere on
  the row, without a horizontal twitch stealing it.

## Constraints

- **The row is drawn in one place.** `ui/components/TaskRow.kt`, wrapped by
  `ui/components/TaskListSection.kt`, which every listing screen uses and which already holds a
  completed row past its own data so it can fold. The gesture goes around the row inside that
  section, so all five screens get it at once — and so the folding animation and the swipe have to
  agree about who owns the row's offset.
- **Completion is not a write.** `rememberCompletionUndo` plays the cue *before* the write, fires a
  `CONFIRM` haptic, stamps `LocalCompletionTracker` so the section knows to fold the row, and
  raises the *Zpět* snackbar. Today's screen passes a different cue for the last task of the day.
  A swipe must call the same function, not the repository.
- **Reschedule already has an undo.** `rememberRescheduleUndo` (Day view) writes, then offers to
  put back the previous **day, time and length** together. It takes a `suspend (Long, Int)` that
  returns `TaskWhen?`; moving a day needs a sibling that takes a `LocalDate`.
- **`TaskRepository.reschedule` always writes a minute.** It is the Day view's drop, which always
  has one. Moving a day without touching the hour needs a new repository function.
- **A repeat's rhythm is read off its due date.** `nextOccurrence(rule, dueDate, today)` anchors
  the series on the task's own date, so writing a new date to a repeating task rewrites every
  future occurrence of it. Repeating rows are ordinary rows under the thumb — the hidden-repeats
  fold on Dnes and Nadcházející opens into `TaskListSection` like anything else.
- **`completeAndCreateNext` copies the row.** It builds the next occurrence with `task.copy(...)`
  and nulls the handful of columns that must not travel. Any column added for this has to be
  listed there or it travels by accident.
- **Only completions animate out.** `TaskListSection` holds a row past its own data and folds it
  when `LocalCompletionTracker` says it was just completed; every other departure is a removal
  between one frame and the next.
- **`TaskRow` owns its own tap.** The `clickable` is on the inner `Row`, so a long press attached
  from outside the row would never see the gesture.
- **Delete is already soft.** `softDelete` stamps the task and its subtasks; `restore` clears that
  stamp. Both already sync. But every delete in the app today goes through `ConfirmDeleteDialog`,
  which is where the *Smazáno* cue is played, and a swipe/sheet delete does not go through it.
- **A long press is free on list rows and taken in the Day view.** Nothing in `TaskRow` or any
  listing screen uses one today; `Liftable` uses `detectDragGesturesAfterLongPress`.
- **No horizontal gesture competes.** There is no pager and no horizontal drag on any listing
  screen; the week strip is a row of tappable days.
- **Six themes.** Whatever colour the pill takes has to be legible on Paper, Sepia, Mist, Forest,
  Carbon and a Custom theme Olda may set to anything.
- **The app's own words are English**, in one `res/values/strings.xml` with no translations. The
  mockups this was agreed from were drawn in Czech because the conversation was; the pill says
  **DONE** and **RESCHEDULE**, the sheet says *Done*, *Tomorrow*, *Reschedule…*, *Delete*, and the
  Settings section is **Gestures** with *Swipe right* and *Swipe left*. The Czech names in this
  document are the conversation's, not the app's.
- **Phase 8.** The gesture and the sheets are Compose and may use `android.*`; the stored setting
  and what it means must not. `SwipeAction` is an enum in `ui/`, stored as text, the way
  `SoundLevel` is.

## Approaches

Three shapes for the gesture were put to Olda on 4 December.

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| A. Two swipes, one action each | The simplest thing that works; `SwipeToDismissBox` does most of it | Two of the four actions are unreachable by gesture | **Picked**, with the long press carrying the other two |
| B. Short and long swipe each way — four slots | All four actions on a gesture | The thumb has to land in a band to pick between two actions; four rows in Settings; most code | Rejected: "asi bylo lepší to zkrátit" |
| C. One swipe acts, the other opens a menu | No thresholds to guess, everything reachable | One side of the row is always a menu, never an action | Rejected |

Olda picked A and asked for the long press on top of it — which is C's menu moved off the swipe,
where it costs no direction.

For the look, three were drawn: a full-bleed coloured background behind the row (Gmail's), a bare
icon on the paper, and **a pill that grows under the thumb**. He picked the pill: the app already
speaks in pills (the bottom bar, the chips, the repeat switch), it keeps colour and a word without
making the loudest surface in the app, and in a dark theme one small shape needs toning down
rather than a whole band.

For the long press, a bottom sheet and a menu popped at the thumb were drawn. He picked **the
bottom sheet**: it is the same shape as the repeat, length and date pickers the app already has,
it is near the thumb even for a row at the top of the screen, it names the task it is about, and
it has room for Phase 5's *Spustit focus*.

## What was decided

### The four actions

| Action | What it does | How it undoes |
| --- | --- | --- |
| **Hotovo** | Ticks the task off, exactly as the ring does | `rememberCompletionUndo` → `undoCompletion` |
| **Zítra** | Moves the due day to tomorrow, keeping the hour; a repeat slips one occurrence | puts back day, hour, length and anchor |
| **Přeplánovat** | Opens the reschedule sheet (below) | the sheet's choice puts back day, hour, length and anchor |
| **Smazat** | Soft-deletes the task and its subtasks | `restore` |

*Zítra* is tomorrow from today, not from the task's own date: a task three weeks overdue that he
pushes to "tomorrow" means tomorrow.

### A repeat slips; it does not move

Olda's call on 4 December, once the consequence was put to him: moving a repeating task's day with
a gesture **moves that occurrence only**. A Monday chore pushed to Tuesday is due Tuesday this
once, and next week it is a Monday chore again. Changing the date on task detail keeps its present
meaning — that one re-anchors the series — so the two paths are deliberately different: a gesture
slips, an edit decides.

The app has nowhere to record that today, because the rhythm is read off the due date. So:

- **A new nullable column `seriesAnchor`** on `tasks`, an epoch day: where the series would have
  been. Schema version 4 → 5, one `ALTER TABLE ... ADD COLUMN ... DEFAULT NULL`, in the shape the
  three migrations before it already use.
- **Null means "the due date is the anchor"**, which is every task that exists today and every
  task that has never slipped. The migration backfills nothing and the behaviour of an untouched
  database does not change.
- **A gesture move sets it** to the due date the task had *before the first slip*
  (`seriesAnchor ?: dueDate`), and only when the task repeats. A second slip of the same occurrence
  does not move the anchor again.
- **The next occurrence is computed from the anchor**: `nextOccurrence(rule, seriesAnchor ?:
  dueDate, today)`. `nextOccurrence` itself is not touched — it already takes the anchor as an
  argument, and its own tests stand.
- **The occurrence it creates carries no anchor.** Its due date *is* a series date, so
  `completeAndCreateNext` must null `seriesAnchor` beside the other columns it already nulls.
- **Setting a date on task detail clears it.** That is what "an edit decides" means.
- **Undo puts it back.** `TaskWhen` gains the anchor, so a snackbar's *Zpět* restores day, hour,
  length and anchor together and a slip leaves nothing behind.
- **It never leaves the phone.** Local-only, like `recurrence` and the priority: no mapper, no
  shadow, no notes line. The file backup copies the database, so it is covered there.

### The swipe

- A horizontal drag on a row moves the row sideways and reveals a **pill** in the gap: an icon and
  the action's name in capitals, growing from the swiped edge, and nothing else — the paper stays
  the paper.
- Past the threshold the pill reads as armed; before it, letting go springs the row back and
  nothing happens. The threshold is a quarter of the row's width, which is Material's own default
  and about a thumb's lazy flick.
- **Letting go past the threshold fires the action.** For *Hotovo* and *Smazat* the row then leaves
  the list on its own, so it stays off-screen; for *Zítra* and *Přeplánovat* it springs back, since
  the row may well still belong where it is.
- Built on Material 3's `SwipeToDismissBox` rather than a hand-rolled `anchoredDraggable`: it
  already handles the threshold, the spring back, the direction's background slot, and nested
  scrolling with the list underneath. A direction set to *Nic* is simply not enabled, which also
  means the row keeps no gesture it cannot honour.
- **One wrapper, two callers.** The swipe lives in a small composable of its own, which
  `TaskListSection` puts around the row it already wraps in `AnimatedVisibility` — so a row folding
  after a tick is never also being dragged — and which `OverdueBanner`, the only other place that
  draws a `TaskRow`, uses just the same. Neither screen grows a gesture of its own.
- **`TaskRow` gains exactly one argument: `onLongClick`**, and its `clickable` becomes a
  `combinedClickable`. Claude's call, against the alternative of pulling the row's tap out to the
  wrapper: the tap belongs to the row, the row already owns it, and a press handled anywhere else
  would be swallowed by it. It defaults to null, so every existing caller and test is untouched.

### The long press

- A long press on a row opens a **modal bottom sheet** titled with the task, then four rows:
  *Hotovo*, *Zítra*, *Přeplánovat…*, *Smazat*. *Smazat* is drawn in the theme's error colour.
- All four, including the two on the swipes. Olda decided this on 4 December: a menu that hides
  what you already have on a gesture makes you remember which is which.
- The long press is on the whole row and does not disturb the tap that opens the task, or the ring.
- A short haptic marks the press landing, the way the Day view's lift does.

### The reschedule sheet

Reached from the swipe and from the long-press sheet alike, and shaped like `RepeatPickerSheet`:

- **Dnes**, **Zítra**, **Příští týden** — each with the date it means beside it, so there is
  nothing to work out — and **Vybrat datum…**, which opens the Material date picker the task
  detail already uses.
- The hour is untouched. A task due at 15:30 moved to Monday is due Monday at 15:30; an undated
  Inbox task given a day simply gets a day.
- Picking a day writes once and raises one *Zpět* snackbar, which puts back day, hour and length
  together.

### A row that leaves by a gesture folds

Today only a completion animates out; everything else is gone between two frames. Left alone, a
swipe-delete and most *Zítra* swipes on Dnes would blink out from under the thumb while the row
was still springing back, and a swipe-tick beside them would fold gracefully — the same gesture
with two different manners. Olda's call on 4 December: fix it.

So the holding that `TaskListSection` does for a completion is generalised to **any departure the
app caused on purpose**. `CompletionTracker` becomes a tracker of the task a gesture just acted
on, with what happened to it, so the section can hold the row, let it finish, and collapse it —
the same 120 ms hold, the same spring. A row leaving for any other reason (a search re-querying, a
day being swapped, a sync bringing a change down) still simply goes, which is the distinction the
tracker exists to draw.

A tick keeps its struck-through hold even when the swipe has already carried the row off the
edge: the fold is what the gap left behind does, and the gap is what Olda sees.

### Delete without a dialog

A delete from the gesture or the sheet **does not ask**. The question is what makes a dialog worth
having, and the answer here is the snackbar: the delete is soft, it is one tap from coming back,
and asking would turn the fast path back into the slow one. It plays the same *Smazáno* cue the
dialog plays, so the app sounds the same whichever door the delete came through. Deleting from
task detail keeps its dialog: there the task is open in front of him and the gesture is not the
point.

**The dialog keeps playing the cue.** The sounds design put *Smazáno* inside `ConfirmDeleteDialog`
on purpose, because one place there covers tasks, lists and headings alike; the gesture and the
sheet are a second place that plays it, not a replacement. Deleting a list must not go silent
because this phase moved a line.

### Sound and haptics

Nothing new is designed. *Hotovo* and *Den splněn* come with `rememberCompletionUndo`, *Zpět* with
every undo, *Smazáno* with the delete. *Zítra* and *Přeplánovat* are silent, as the Day view's drag
is silent until the block lands — and a day moved is an adjustment, not a decision. The `CONFIRM`
haptic rides with the completion as it already does; the long press gets the short tick the lift
uses.

### Colours

Meaning picks the colour, not the theme, with one concession to the theme:

- **Hotovo** green, because "done is green" is older than this app's palette.
- **Zítra** and **Přeplánovat** in the theme's own accent, so a neutral move belongs to whatever
  theme is on.
- **Smazat** in the theme's error colour.

The green and the pill's text go through the app's existing contrast shading
(`ui/theme/TextShade.kt`, `LocalThemeShading`), so Carbon and a dark Custom theme get a readable
pill rather than a bright one. The green is the palette's own Green (`#23865A` / `#5ED29A`), not a
new colour.

### The setting

A new **Gesta** section in Settings, under Zvuky:

- Two rows, *Tah doprava* and *Tah doleva*, each showing the action it currently holds and opening
  a short picker: Hotovo, Zítra, Přeplánovat, Smazat, Nic.
- **Defaults: doprava Hotovo, doleva Přeplánovat.** A tick goes the way a tick is drawn.
- Picking an action that is already on the other side **swaps them** rather than letting the same
  action sit on both sides. Claude's call: the alternative is a silent duplicate or an error
  message, and swapping is what he meant.
- Stored as two rows in the settings table, `gesture.swipeRight` and `gesture.swipeLeft`, holding
  `SwipeAction`'s stored names. The table is already in the backup file, so the mapping survives a
  restore. Nothing reaches Google Tasks.
- An unreadable or unknown stored value reads as the default, the way `SoundLevel` does — a backup
  from a later version must not leave a row with no gesture and no explanation.

### Where it lands

Every screen that draws a task row through `TaskListSection`: **Dnes** (the list view), **Nadcházející**,
**Doručené**, a list's own screen, and **Hledání**. Plus the overdue strip in the Day view, which
draws real `TaskRow`s through `OverdueBanner` — **both gestures there too**, Claude's call. A row
in that strip is a row like any other; the lift it would supposedly clash with belongs to the
blocks in the grid below, which are a different thing entirely, and an exception would cost more
to remember than it saves.

Not: the Day view's time blocks, the subtask rows on task detail (a subtask is in front of you
already), and the folded "3 opakované skryté" row, which is not a task.

### Tests

- **Unit** (`SwipeActionTest`, `SettingsRepositoryTest`): what each stored name means, the
  defaults for an absent key, an unknown value reading as the default, and the swap when an action
  is picked that the other side holds.
- **Unit** (`TaskRepositoryTest`): moving a day keeps the hour and the length; moving an undated
  task gives it a day; `putBack` restores all three; moving a task that is gone writes nothing and
  returns null.
- **Unit** (`TaskRepositoryTest`, the slip): a weekly Monday task moved to Tuesday and then
  completed comes back on **Monday**; a second slip does not move the anchor again; the occurrence
  that completion creates carries no anchor; *Zpět* after a slip leaves the anchor as it was;
  setting a date on task detail clears it; a task that does not repeat never gets one.
- **Unit** (`MigrationTest`): a version-4 database opens at 5 with every task's anchor null and
  nothing else changed.
- **Compose** (`SwipeActionsTest`): a swipe past the threshold fires the action for that direction;
  a swipe that stops short fires nothing and leaves the row where it was; a direction set to *Nic*
  does nothing; a vertical drag still scrolls; the pill shows the action's name.
- **Compose** (`RowSheetTest`): a long press opens the sheet, each row does its thing, *Přeplánovat*
  opens the day sheet, *Smazat* deletes and offers *Zpět*.
- **Compose** (`SettingsScreenTest`): the Gesta rows show the current mapping, a pick writes it,
  picking the other side's action swaps them.
- **Compose** (`TaskListSectionTest`): a row that left because of a gesture folds; a row that left
  for any other reason still goes without one.
- The device suite must stay green, and the phone must be awake for it
  (`docs/` and the memory notes on device runs: build and `adb install -r`, never the
  `connectedDebugAndroidTest` Gradle target, which takes his real tasks with it).

### Documentation

`docs/design.md` loses its "Later: swipe actions" section and gains a **Gesta na řádku** section
beside Sound, written as what was built: the two swipes, the long press, the four actions, the
reschedule sheet, delete without a dialog, the colours, and the setting. The roadmap's Phase 6 row
keeps its wording; the version note says what this release is.

Its **Recurring tasks** section gains the slip: a gesture moves one occurrence and an edit moves
the series, which is a rule about repeats and belongs where the other ones are, not only here.

## Left to the builder

- The exact spring and the pill's growth curve, inside `AppMotion`'s existing vocabulary.
- Where `SwipeAction` lives and how its label strings are looked up (mirroring `SoundLevel`'s
  shape, whose label lives beside the UI rather than in the enum, for Phase 8).
- Whether the reschedule sheet is one composable shared by both entry points or two thin callers —
  it should be one.
- Whether the anchor is read inside `TaskRepository` or passed down from the DAO, and what the
  slip-aware move is called (`moveDay` reads well).
- How much of the hold-and-fold generalisation is a rename of `CompletionTracker` and how much is a
  new type beside it; the composition local is a `staticCompositionLocalOf` with a no-op default
  that screen tests rely on, and that has to survive.
- The picker in the Gesta rows: a dropdown or a small sheet, whichever matches what Settings
  already does for a short choice.
- Whether an already-completed row (Hledání can show one) swipes at all. Claude's call unless it
  proves awkward: it does not — the actions are all about an open task.
- Test tags, and which existing screen tests need a gesture-free default so they keep passing.
