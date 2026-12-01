# The add-task sheet — a page, not a strip

Dec 1, 2026 · design agreed with Olda in conversation, before any code.

## Intent and why

Olda's words on 30 November: the add-task sheet "feels bare bones and not synced with the design of
the remaining parts of the app", and "when the page slides up, it jumps up, and then moves again
when the keyboard appears — I would like it to be fluent".

Both are true and they have different causes.

**It looks foreign because it is foreign.** The sheet is stock Material: a bordered
`OutlinedTextField`, outlined `AssistChip`s in two sideways-scrolling rows, a coral `TextButton`
reading *Save*, and a `ModalBottomSheet` whose 28dp corners and near-white lavender surface come
from Material's defaults. The underlying reason is one line missing in `Theme.kt`: the app has
never given `MaterialTheme` a `Shapes`, so every sheet, dialog, chip and text field in the app
silently uses Material's 4/8/12/16/28dp shape scale instead of the app's own 16–22.

**It moves twice because three animations are stacked.** Material's sheet rises on its own spec;
the keyboard then rises separately and resizes the window under it, shoving the sheet up a second
time; and on top of both, the content runs a grow-and-fade from 88% out of the bottom-right corner
— a Phase 1 touch meant to make the sheet read as coming out of the add button, which now fights
the other two.

He chose **direction C** of three mockups on 30 November, and approach **1** of three on
1 December: keep Material's sheet and fix how it arrives.

## Goals, non-goals, anti-goals

**Goals**

- The sheet settles **once**, at the height it will keep, with the keyboard already accounted for.
- It looks like the rest of the app: warm paper, the app's corners, ink pill controls, Manrope.
- More room than a strip: the typed line on a card, with space for a note under it.
- The chips are laid out and wrap, instead of scrolling sideways; what the parser filled in and
  what it did not are different at a glance.
- The coral add button he pressed becomes the coral *Uložit* he presses to finish.
- Every screen in the app stops using Material's default shapes.

**Non-goals**

- The live highlighting of recognised words inside the line (mockup B). He picked C over B. The
  parser already returns `ParsedToken(start, end, kind, text)` for it, so it stays cheap to add
  later; it is not in this work.
- Rewriting the parser, the chips' pickers (date, time, list, priority, repeat, length) or the
  save path beyond what a note requires.
- A full-screen page with its own route. Considered and rejected — see Approaches.
- Replacing the app's hand-built controls with Material's new Expressive components.

**Anti-goals** (the work fails even if it technically works)

- Two movements become three, or the sheet lands and then resizes when the note line wraps.
- Capture gets slower. `docs/design.md` names "capturing a task is slower than in TickTick" as an
  anti-goal of the whole app, and this is the screen that decides it.
- Swipe-down to dismiss, predictive back, or the scrim stop working — the things keeping Material's
  sheet was supposed to buy.
- A draft is lost. Today, dismissing keeps what was typed and only a successful save clears it.

## Constraints

- Kotlin, Jetpack Compose, Material 3 **1.5.0** (`compose-bom 2026.11.01`, bumped 1 December),
  one `app` module. No new library.
- `compileSdk` 37.2, `minSdk` 29, `targetSdk` 37.
- No `@Entity` change: the schema is at version 4 and holds Olda's real tasks. A note needs no new
  column — `TaskEntity.notes` and `notesNormalised` already exist; only `TaskRepository.add` has no
  parameter for them.
- `data/` stays free of `android.*`, `Context` and Compose.
- User-facing text only in `res/values/strings.xml`; identifiers in English.
- Everything animated collapses when `LocalAnimationsEnabled` is false.
- A theme switch must keep working: the sheet reads its colours from `MaterialTheme`, which is now
  fed by the six themes.
- `gradlew.bat testDebugUnitTest`, and with the phone awake `gradlew.bat connectedDebugAndroidTest`.
  **Back up `databases/tasks.db` first** — the device suite uninstalls the app.

## Approaches

Olda picked **1** on 1 December.

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| **1. Keep `ModalBottomSheet`, fix the arrival** | Move to `rememberBottomSheetState` (1.5.0 deprecated the old one), lay the sheet out with the keyboard from the start instead of being shoved by it, request focus before it shows, drop the grow-and-fade. Scrim, swipe-to-dismiss, predictive back and sheet semantics stay Material's. | Material owns the arrival animation; we can stop fighting it but not choreograph it | **Picked** |
| 2. Our own sheet | Total control of one settle, shapes ours by construction | We re-implement and then own scrim, drag-to-dismiss, predictive back and accessibility — a lot of surface for one screen, against the spec's "the code grows past what Olda and an AI can follow" | Fallback if 1 cannot deliver one settle |
| 3. A route of its own | Nothing to synchronise, the most room | Back button instead of swipe-down, and "the sheet rises out of the add button" has to be earned back as a screen transition | Rejected |

Because approach 1 rests on an assumption about Material's behaviour, **the plan proves the arrival
on the phone before anything else is built on it.** If one clean settle cannot be had, that is the
moment to fall back to 2, not after the content is rebuilt.

## The design

### What the sheet becomes

```
      ╭───────────────────────────────╮
      │             ────              │   grab handle
      │  ╭─────────────────────────╮  │
      │  │ zítra ve 3 zavolat…     │  │   the line, on a card
      │  │ Poznámka…               │  │   the note, quieter
      │  ╰─────────────────────────╯  │
      │  (út 1. 12.) (15:00) (●Práce) │   said: ink pills
      │  (+ priorita) (+ opakování)   │   unsaid: dashed
      │  (+ délka)                    │
      │  Zavřít            [ Uložit ] │   coral pill, trailing
      ╰───────────────────────────────╯
```

Six chips, always these six, always in this order: date, time, list, priority, repeat, length.
Plus one per tag the parser found. There is no `+ štítek` chip — tags are unchanged, and adding
one by hand would need a picker the app does not have.

- **The card.** The title line and the note share one `surface`-coloured card with the app's large
  corner. The title is `bodyLarge` bold, one line, as today. The note is `bodyMedium` in
  `onSurfaceVariant`, empty by default, growing to at most three lines before it scrolls — it must
  not be able to change the sheet's height without bound.
- **The chips wrap** in a `FlowRow` instead of two `horizontalScroll` rows, so nothing is hidden
  off the edge. They keep a **fixed order** — the mockup drew the filled ones first, but the parser
  runs on every keystroke, and chips that regroup under his thumb while he types are a mis-tap
  waiting to happen on the one screen where speed is the point.
- **Filled means said, not non-empty.** A chip is an **ink pill** (`onBackground` fill,
  `background`-coloured text) when its value came from the typed line or from him tapping the
  chip; it is an **outlined chip with a dashed border** in `outlineVariant`, labelled `+ priorita`,
  when nobody has said anything and the value is only a default. This matters because three of the
  six always hold a value: the list falls back to Inbox, the priority to 4, and date and time
  render "no date" / "no time". Under a non-empty rule, four of six chips would be filled on an
  empty sheet and the glance would say nothing.
  **It costs state.** `QuickAddState` publishes resolved values only; the pins that record "he
  chose this" live privately in the ViewModel, and what the parser found is not marked either. The
  state grows a per-field provenance, and choosing *Žádná* in the priority picker makes that chip
  filled — he said it.
- The list chip keeps its colour dot. Tapping any chip opens the picker it opens today — no picker
  changes.
- **The buttons.** *Zavřít* as a low-emphasis text button at the leading edge, *Uložit* as a filled
  coral pill at the trailing edge, disabled until `canSave`, exactly as today. The coral is the add
  button's own colour, so the thing he pressed to open the sheet is the thing he presses to finish.
  **Zavřít keeps the draft**, like the scrim and the swipe already do. It is labelled *Zavřít*
  rather than the mockup's *Zrušit* for that reason: a Cancel that silently throws away a typed
  line is the one new way this redesign could lose work, and "a draft is lost" is an anti-goal.
- **Tags** stay as they are: a chip per tag the parser found, not tappable.
- **When it does not fit** — landscape, a large font, three chip rows and a keyboard — the card and
  the chips scroll inside the sheet while the button row stays pinned to the bottom, so *Uložit* is
  never the thing that goes off-screen. `ListEditSheet` already scrolls inside a sheet this way.

### How it arrives

One settle, by removing everything that makes it two:

1. **The keyboard is part of the layout from the first frame.** The sheet takes
   `contentWindowInsets = { WindowInsets(0) }` and the content carries `Modifier.imePadding()`, so
   the sheet measures itself around the keyboard rather than being resized by the window after the
   fact.
   This rests on the window being insets-driven rather than resized, and it is: `MainActivity`
   calls `applyThemeToWindow` before `setContent`, which calls `enableEdgeToEdge` — that landed
   with theming on 30 November, after the sheet was last touched. Olda's phone is Android 16.
   On Android 11–14 the IME resizes the window instead, but no phone in this project is on those.
2. **Focus is requested before the sheet is shown**, not from a `LaunchedEffect` after it lands, so
   the keyboard's rise overlaps the sheet's rise instead of following it.
3. **The grow-and-fade goes.** Three animations were one too many, and the "it comes out of the add
   button" feeling is carried instead by the coral *Uložit* sitting where the add button was.
4. **`rememberBottomSheetState`** replaces the deprecated `rememberModalBottomSheetState`, in the
   quick-add sheet and in `ListEditSheet`, which has the same deprecation.

**This is the part that can fail**, and no test can tell us. Material owns the show animation, and
only a person watching the phone can say whether it settled once. So the plan's first task builds
*only* the arrival — the sheet as it is today, with these four changes and nothing else — installs
it, and stops. Olda looks and says yes or no. If the sheet still lands before the keyboard and
steps up, the next thing to try inside approach 1 is opening it with the keyboard's height already
reserved. If that fails too, approach 2 is where this goes — and it is **re-planned then, not
carried in this plan**: writing our own sheet with its own scrim, drag-to-dismiss, predictive back
and accessibility is a bigger piece of work than everything else here put together, and planning
it in advance for a branch we may never take would be waste.

"Better but not perfect" is Olda's call at that gate, not a threshold written here.

### Shapes, everywhere

`Theme.kt` gains a `Shapes` and passes it to `MaterialTheme`:

| Material role | Value | Why |
| --- | --- | --- |
| `extraSmall` | 8dp | the smallest thing the app draws with a corner |
| `small` | 12dp | |
| `medium` | 16dp | the app's cards |
| `large` | 20dp | sheets and dialogs — inside the documented 16–22 |
| `extraLarge` | 22dp | the top of the quick-add sheet |

This is one change with app-wide reach: four `ModalBottomSheet`s stop having 28dp corners and six
`AlertDialog`s stop being rounder than anything around them. It belongs here because it is half of
"not synced with the design of the rest of the app", and because fixing only the quick-add sheet
would leave the dialogs it opens looking foreign.

### The note

`TaskEntity.notes` and `notesNormalised` exist and nothing writes them at capture.
`TaskRepository.add` gains `notes: String = ""` and normalises it the way the title is normalised,
so search finds it. `QuickAddViewModel` holds the note beside the input in saved state, so a
rotation keeps it, and clears it on a successful save with everything else.

A note is **not** parsed: `#práce` typed in the note is a word in a note, not a list. Only the
title line goes to the parser.

Sync needs nothing: `composeNotes` / `parseNotes` in `data/sync/NotesWithTime.kt` already carry a
note alongside the `⏰ 15:30` line, and `TaskRepository.update` already normalises notes.

**The keyboard path does not change.** The title line keeps `ImeAction.Done`, and Done still saves
— "type, Done, gone" is the one-handed path this app is measured against, and the spec's anti-goal
"capturing a task is slower than in TickTick" is decided here. The note is reached by tapping it,
not by tabbing out of the title; inside it Enter inserts a line break, and saving is the *Uložit*
pill. A note is a deliberate detour, not something you fall into by pressing the wrong key.

### What is left to the builder

- Whether the sheet's content is one composable or a handful of small ones, within "small files
  with one job each".
- Exact spacings, within the app's existing 8/12/16/20dp rhythm.
- Test names and placement, within the project's conventions.
- Whether the dashed empty chip is a `Modifier` on `AssistChip` or a small composable of its own.

## Calls made while writing this, for Olda to check

- **The note is capped at three lines.** A note that can grow without bound can move the sheet
  after it has settled, which is the thing this work exists to stop.
- **Tags stay unchanged and untappable.** Making them editable is a feature, not a redesign, and
  the sheet has no gesture spare for it.
- **The pickers are untouched.** Date, time, list, priority, repeat and length open exactly what
  they open today. They are Material dialogs and will inherit the new shapes, which is most of
  what was wrong with them.
- **`ListEditSheet` moves to the new sheet API too**, because it carries the same deprecation and
  leaving one of two sheets on a deprecated call is how the second one gets forgotten.

Added on 1 December, after a reviewer read this document cold:

- **A chip is filled when the value was *said*, not when it is non-empty.** Otherwise four of six
  chips are filled on an empty sheet. The price is provenance in `QuickAddState`.
- **The chips keep a fixed order**, against the mockup, which grouped the filled ones first. The
  parser runs on every keystroke and regrouping chips under a moving thumb is a mis-tap.
- **There is no `+ štítek` chip.** The mockup drew one; the prose said tags are unchanged. The
  prose wins — a tag picker is a feature, and the app has none.
- **The Cancel button is *Zavřít* and keeps the draft.** Same as the scrim and the swipe.
- **Done still saves from the title line.** The note is reached by tapping, and Enter inside it
  makes a new line.
- **The content scrolls when it will not fit; the buttons stay pinned**, so *Uložit* can never be
  the thing pushed off a landscape screen.
- **Approach 2 is not pre-planned.** If the arrival gate fails, it gets its own design and plan.
