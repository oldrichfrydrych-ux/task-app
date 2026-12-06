# Widgets and capture from anywhere — design

**Date:** 6 December 2026 · **Phase:** 6 (Switch and polish) · **Status:** design, awaiting Olda's approval

## Intent

Writing a task down is the one thing this app is supposed to do faster than TickTick, and today it
has exactly one door: the launcher icon. Everything else — a line in an article, a sentence in an
e-mail, a thought while another app is open — costs a trip home, an app switch and two taps before
the field is there.

Olda's own framing, 6 December: the home screen should **make writing faster**, not show him his
day. He picked scope C: the quick-add widget, sharing from other apps, a quick-settings tile, and
an Inbox widget alongside them.

### Why a separate "fast capture" window is not part of this

Measured on Olda's phone, release 0.17.3, three cold starts after `am force-stop`:
**218 ms, 297 ms, 218 ms** to the first frame. The app is not the slow part — the walk to the add
button is. So every door below opens **MainActivity** with an intent that puts the quick-add sheet
up immediately. No second activity, no stripped-down capture screen, no duplicated sheet.

## Goals

1. **One tap from the home screen into the quick-add sheet**, keyboard up.
2. **Share into a task:** selected text or a link from any app arrives in the quick-add field,
   parsed, still editable before it is saved.
3. **A quick-settings tile**, so capture is reachable from any screen — after unlocking; see §5.
4. **An Inbox widget:** how many are waiting and the first three, so the Inbox is not a place he
   has to remember to visit.
5. Nothing new in `build.gradle.kts`. Classic `RemoteViews`, as Do-day does it.

## Non-goals

- The other five widgets from the 3 December proposal (Today, Today at a glance, Next up, Day at a
  glance, Week, Single list). They are overview, not capture, and three of them overlap heavily.
- **Completing a task from a widget.** Capture first; ticking belongs to a Today widget later.
- A widget configuration screen (no "pick which list this widget shows").
- A focus widget — Phase 5.
- Voice capture. Google Assistant already writes into Google Tasks, which syncs in.

## Anti-goals

Any of these makes the work a failure even if it ships:

- **Capture that is slower than TickTick's widget.** The whole point.
- **A widget showing yesterday's Inbox.** A stale count is worse than no count: he would stop
  trusting it and go back to opening the app.
- **A widget that hangs the launcher at boot.** `onUpdate` runs on a broadcast receiver's main
  thread under the ANR deadline, and at boot the launcher re-adds every widget at once while the
  process is cold starting. Do-day learned this one the hard way; see `AddWidgetProvider`'s note.
- **Two + widgets nobody can tell apart.** Do-day already has a *Přidat* widget that does
  "one tap into the editor with the quick-add line waiting". These two will sit on the same home
  screen.
- A shared URL silently becoming a task called `https://…`.

## Constraints

- `minSdk 29`, `targetSdk 37`. Both the modern and the legacy branch are needed for widget
  previews (`previewLayout` is API 31+) and for the tile's `startActivityAndCollapse`
  (`PendingIntent` overload is API 34+).
- **The core stays Windows-ready** (`CLAUDE.md`): all of this is Android-only and lives in its own
  package, `cz.olda.tasks.widget`. Nothing is added to `data/` or the parser.
- **The app's UI is English.** 236 strings in `res/values/strings.xml`, no translation. The widget
  reuses `quick_add_hint` ("What needs doing?"); every new string goes in the same file.
- No new permission. A widget needs none, `ACTION_SEND` needs none, a tile needs none.

## Approaches

Three scopes were put to Olda on 6 December, after the ~250 ms measurement had already ruled out a
separate capture window and the technology question had been settled by Do-day's six working
widgets.

| | What it is | Trade-off |
| --- | --- | --- |
| A | Quick-add widget only | Smallest. But "anywhere" becomes "from the home screen", which is the one place where opening the app by hand is already cheap. |
| B | A + share target + tile | Every door. The widget is the work; the other two ride on the same entry point — a manifest entry and a small class each. |
| **C** | **B + Inbox widget** | **Picked.** Adds the one overview widget Olda wanted anyway: what is waiting. |

Rejected outright: **Glance** (a new dependency, and `CLAUDE.md` says ask first — Do-day's
`RemoteViews` pattern is proven on this phone and keeps the two apps alike) and a **foreground
notification with an input field** (a permanent notification to save one tap, and Android's
inline reply would bypass the parser's live highlighting).

## What gets built

### 1. One door: `MainActivity` opens on the quick-add sheet

The seam already exists. `AppShell` holds `var quickAddOpen by rememberSaveable { … }`, and
`QuickAddViewModel` already has `setInput(input)` and **already defaults to the Inbox list**
(`lists.firstOrNull { it.isInbox }?.id`). So:

- `MainActivity` reads new extras alongside the reminder's `EXTRA_TASK_ID`, in `onCreate` and
  `onNewIntent` both (it is `singleTop`): a flag that says "open quick-add", an optional **title**,
  an optional **note**, an optional **list to pin**, and an optional tab to land on.
- `AppShell` gains parameters and a `LaunchedEffect` that sets `quickAddOpen = true` and seeds the
  field, then reports back so a configuration change does not reopen the sheet. Same shape as the
  existing `openTaskId` / `onTaskOpened` pair.
- `QuickAddSheet` gains optional initial values, passed to `setInput`, `setNote` and `setList`.

**Decided (builder's call):** the sheet is seeded through the existing `setInput`, so the parser,
the live highlighting and the chips behave exactly as if Olda had typed the text himself. Nothing
is saved without him.

Four things the review of 6 December turned up here, all settled as builder's calls:

- **Nothing a door brings ever overwrites what is already typed.** `QuickAddViewModel`'s draft
  survives dismissal *and* process death on purpose (`savedState[INPUT]`, cleared only by a
  successful `save()`). So: shared text takes the title only when the title is empty; otherwise it
  goes to the note, on a new line after whatever is there. A widget or tile tap carries no text and
  leaves the draft exactly as it was — which is what reopening the sheet does today, so the doors
  behave like the add button.
- **The extra is consumed.** `MainActivity` rewrites its own intent after reading it, so a process
  death and Android's redelivery do not re-open the sheet with the same share a day later.
- **The Inbox widget's `+` pins the Inbox list explicitly** (`setList(inboxId)`) rather than
  trusting the default. Quick-add does default to the Inbox — but only while no list is pinned, and
  a pin from an abandoned draft survives, which would quietly drop the task into "Shopping".
- **The shell takes a tab to land on** (Do-day's `WidgetIntents.EXTRA_OPEN_TAB` has the pattern,
  including its rule that an unknown tab name is null and never an exception). The Inbox widget's
  body tap needs it.

### 2. Quick-add widget, 4×1

The 3 December design: a dark ink pill (`#1F1B17`), the hint "What needs doing?", a faded sample
sentence, and the coral `+`. Resizable; `targetCellWidth/Height` 4×1 on API 31+, with
`minWidth`/`minHeight` for 29–30. Reads nothing from the database, so it can never fail to draw.

**Decided (Olda, 6 December):** it must be clearly *not* Do-day's *Přidat* widget — hence the pill
with words in it rather than a bare `+`.

Tap anywhere: the door above, with no text.

### 3. Inbox widget, 2×2

Colour dot, "Inbox", the open count, and the first three titles; a fourth line "+N more" when
there are more. Reads the Inbox list — which **is a real list** in this app
(`listRepository.inboxId()`), not "tasks without a date".

**Decided (builder's call):** the widget reads **the same query as the Inbox screen**,
`TaskDao.observeInList(inboxId)` — open, top-level, not deleted, dated tasks included, ordered by
`position, id` — and the count is that list's size. The codebase holds a second, narrower reading
(`InboxQuery.items`, which is what Do-day's *Někdy* shows and leaves out anything with a day), and
picking it would give a widget that disagrees with the screen it opens. Agreeing with our own
screen matters more than agreeing with Do-day's different idea of the same word; a widget whose
number is not the number behind it is the stale-count anti-goal in another form.

- Tapping the body opens the app on the Inbox tab.
- **Decided (builder's call):** it keeps a `+`, but drawn as a quiet outline rather than coral.
  The 3 December review found that four coral `+` buttons on one screen compete, and one accent per
  home screen is the rule that follows from it. The `+` does the same thing as the quick-add
  widget's tap (quick-add defaults to Inbox already), so it is there for the case where only this
  widget is placed.
- Empty state: "Inbox is empty" (`inbox_empty`, already in `strings.xml`).

### 4. Share target

A second `intent-filter` on `MainActivity`: `ACTION_SEND` with `text/plain`.

**Decided (builder's call)** on what arrives in the field, because a share carries two things.
The first draft of this document had the rule the other way round, and the review was right to
reject it: when Chrome or Gmail share **selected text**, `EXTRA_SUBJECT` is the page or mail title
and `EXTRA_TEXT` is the sentence Olda picked. Letting the subject win would name every task after
the page and bury his own words in the note — and that is the case goal 2 opens with. So:

- `EXTRA_TEXT` is the title. It is the thing he chose.
- **Unless it is a bare URL** — then the URL goes in the **note**, and the title is `EXTRA_SUBJECT`
  if there is one, otherwise empty and waiting. A task called `https://…` is useless and he would
  retype it every time.
- A share carrying both a sentence and a trailing URL (Chrome does this) keeps the sentence as the
  title and puts the URL in the note.

The note field already exists in quick-add (`quick_add_note_hint`).

### 5. Quick-settings tile

A `TileService` labelled "Add task", opening the same door.
`startActivityAndCollapse(PendingIntent)` on API 34+, the deprecated `Intent` overload below it.
Olda adds the tile to his shade by hand once; the app does not ask.

**Decided (builder's call): the tile does not work on a locked phone.** On a secured lock screen
Android raises the keyguard first — he unlocks, then the sheet is there. Capturing *while locked*
would need `showWhenLocked` on `MainActivity`, which puts the whole app, task list and all, in
front of anyone holding the phone. One tap saved is not worth that, and the privacy-preserving
direction is the one to take without being asked. Olda can overrule this; it is one manifest
attribute.

### 6. Staying fresh

The Inbox widget must never show a stale count, and **periodic updates are not an option** —
ColorOS throttles background work on this phone (see *Reminders* and *Sync* in `docs/design.md`).

The app already has the right mechanism, and it is already used for exactly this problem:
`InboxNotifier` watches Room's own `InvalidationTracker` and tells Do-day when anything it draws
has changed. A `WidgetNotifier` of the same shape, started by `TasksApplication` beside it, watches
the `tasks` and `lists` tables and pokes every placed widget.

Why that is enough, with no timers at all:

- Every write to the database happens **in this app's process** — a tap on a screen, the
  reminder's Done, the Google Tasks sync worker, and even Do-day ticking a task through
  `InboxProvider` (a provider call starts our process). The tracker sees all of them, which is the
  same argument `InboxNotifier` makes in its own KDoc.
- When no process is alive, nothing is writing, so the widget is already right.
- Neither widget shows anything that changes with time — no dates, no counts of "today". So
  `updatePeriodMillis` is 0 and there is no `DATE_CHANGED` receiver, unlike Do-day's widgets.

Poking is Do-day's `refreshWidgets()`: for each provider, ask `AppWidgetManager` for the ids
actually placed and broadcast `ACTION_APPWIDGET_UPDATE` to those only, so an unplaced widget costs
nothing. The list of providers lives in one place with a test holding it, because a widget left out
of that list is invisibly stale.

`onUpdate` itself does its database read inside `goAsync()` on a background dispatcher, with a
timeout — the ANR lesson above.

Two holes the review found in that argument, both closed here:

- **`settings` is one table holding everything** — `sync.lastRunAt`, `sync.lastError`,
  `sync.mark.*`, `notificationsAsked` — so watching it raw would redraw both widgets on every sync
  run, repeatedly. Do-day solved exactly this with a pure `widgetNeedsRefresh(before, after)` over
  the handful of rows its widgets actually draw from. Same here: a pure function over the theme
  rows, which are the only settings the widgets read. Pure, so it is one of the few parts of this
  that can be tested without a phone.
- **A database restore bypasses the invalidation tracker entirely.** `DatabaseBackup` stages
  `tasks.db.restore` and the restart swaps the file in before Room opens it, so every row changes
  with nothing watching. The restore path pokes the widgets itself, after the swap.

### 7. Light and dark

**Decided (Olda, 6 December):** the widgets follow light and dark.

This **changes a non-goal** in `docs/superpowers/specs/2026-11-30-theming-design.md`, which rules
the widget out of theming, and the change should be read there as well as here. The reason is on
the home screen itself: Do-day switches its widgets by Olda's setting, and a permanently light
Tasks widget beside them would read as a bug.

**Decided (builder's call):** they follow **the chosen theme's** light or dark half, not just
Paper's, because the machinery is already there — `themeFrom(stored).half(dark)` plus `toArgb()` —
and reading one setting inside `goAsync` is what Do-day's widgets already do. The app itself has no
manual light/dark switch; it follows the system (`isSystemInDarkTheme`), so the widget reads the
system's night mode from its own configuration.

A theme change in Settings therefore has to poke the widgets too — through the pure guard in §6,
not by watching the whole table.

**Which colours the parts are, and why it is not "`#1F1B17` forever" (builder's call).** The
approved drawing is Paper's light half, where the pill is near-black on warm paper. Taken
literally, that same hex is a black slab on Forest or Carbon dark. `AppPalette` has no
inverse-surface role to reach for, so the widget maps its parts to roles that exist and lets the
half decide:

| Part | Role |
| --- | --- |
| Ground | `paper` |
| Pill | `ink` |
| Words in the pill | `paper` |
| The `+` | `accent` |

In Paper light that reproduces the approved picture exactly. In a dark half it inverts along with
everything else, which is the point. **One trap:** `half.darkHalf` exists because a half's own
lightness is not the system's — Carbon's *light* half is itself dark — so anything that needs to
know whether it is drawing on dark reads `darkHalf` from the half, never the system's night mode.
A contrast test over all six themes, both halves, holds it, as the theming work does elsewhere.

### 8. What a widget costs the app's start-up

The review found the one place where the ANR anti-goal was unguarded, and it is not in the widget
code at all. `TasksApplication.onCreate` runs on **every** process start, and today it does four
eager things — the notification channel, `reminderSync.start()`, `syncTrigger.start()`,
`inboxNotifier.start()` (each of which opens the Room database to register an observer) — and then
touches `container.soundCue`, which builds a `SoundPool` and issues eleven `load` calls.

A widget-update broadcast *is* a process start. So all of that runs on the main thread before
`onUpdate` is ever called, and `goAsync()` cannot help with a deadline that has already been spent.

**Decided (builder's call):** move the sound pre-warm out of `TasksApplication.onCreate` and into
`MainActivity`. Its own reason for existing — "so the first tick of the day is not the one that
waits" — is about the UI, and the UI is where it now happens, still off the first frame's path.
Every process start that is *not* the app opening gets cheaper for it: a widget refresh, a sync
worker, a reminder receiver, a Do-day provider call.

The three starters stay where they are: a sync worker's writes must re-book alarms and tell Do-day,
so they genuinely belong to every process. Opening the database is the price of being correct, and
it is one open, not eleven file descriptors.

## How this gets tested

Do-day's widget suite settles the pattern, and it is the part worth copying most carefully:

- **The view tree a launcher would inflate.** Each widget's drawing is a top-level function —
  `quickAddWidgetViews(context, dark)`, `inboxWidgetViews(context, content, dark)` — and the test
  calls `views.apply(context, parent)` into a real `FrameLayout`, then reads the text, the colours
  and the tap targets off it. Also at `fontScale = 2f`, where a widget has a fixed box and the
  words grow.
- **A pure unit test, no phone**, for the content: how an Inbox of 0, 1, 3, 4 and 40 tasks turns
  into a count, three titles and "+N more".
- **The intents before they are wrapped.** A `PendingIntent` is opaque, so the intent each tap
  builds is asserted on directly, and separately.
- **The provider list** that `refreshWidgets` walks, so a new widget cannot be left out of it.
- **The keyboard actually being there.** "One tap into the sheet, keyboard up" is the goal, and on
  a cold start the field's `requestFocus()` can run before the window has focus — the classic way a
  soft keyboard silently fails to appear. A device test per door asserts the field is focused and
  editable after the intent, not merely that the sheet is on screen. This sheet's arrival has
  history: see the `KeyboardReserve` comments and the half-screen Back trap in `QuickAddSheet`.
- Device tests run with `am instrument`, never `connectedDebugAndroidTest` — it uninstalls the app
  and takes Olda's real tasks with it.

**What "faster than TickTick" means for verification (builder's call).** The anti-goal cannot be a
stopwatch in CI: the figure depends on his phone, his launcher and what else is running. So the
suite asserts the thing that makes it fast — field focused and editable after one tap, through each
of the three doors — and the comparison itself is one hand measurement Olda makes once on his
phone, widget tap against TickTick's widget, recorded in `docs/design.md` the way the 74-second
reminder measurement was.

## Left to the builder

- The exact layout XML, dimensions and the two preview resources.
- Where the dark/light colour pair is read and cached, as long as it is off the main thread.
- How `AppShell`'s new parameters are named and cleared.
- Whether the tile and the share target share one small intent-building helper with the widgets
  (they should, but its shape is open).
- The order the work is done in, and where the commits fall — that is the plan's job.

## The review, and the calls it produced

A fresh Android engineer who had not seen the conversation read this document on 6 December, with
the codebase and Do-day's widget package in front of them, and reported what they would have had to
guess. Everything they raised is settled above; this is the list, so Olda can check the calls
rather than hunt for them.

| What the review found | How it is settled |
| --- | --- |
| The share rule was **inverted** — Chrome and Gmail send the page title as the subject and the selected sentence as the text | The text wins the title (§4). This was a real mistake in the first draft. |
| `TasksApplication.onCreate` runs eleven sound loads and three database opens on **every** process start, a widget's included — before `goAsync` exists | The sound pre-warm moves to `MainActivity` (§8). |
| A seeded sheet could **overwrite a draft** that survives process death | Nothing a door brings overwrites typed text; it goes to the note instead (§1). |
| The Inbox `+` trusts a default that an abandoned draft's pinned list defeats | The `+` pins the Inbox list explicitly (§1). |
| Two readings of "Inbox" exist in the code | The widget uses the Inbox screen's own query (§3). |
| Watching the `settings` table would redraw on every sync write | A pure guard over the theme rows only (§6). |
| A **database restore** changes every row without the tracker seeing it | The restore path pokes the widgets after the swap (§6). |
| `#1F1B17` literally would be a black slab on dark themes; Carbon's *light* half is itself dark | Parts map to palette roles, and `darkHalf` decides lightness, not the system (§7). |
| Capture on the lock screen would need `showWhenLocked`, exposing the task list | It does not; he unlocks first (§5). |
| The anti-goal had no way to pass or fail | Focus asserted per door in the suite; one hand measurement by Olda (*How this gets tested*). |
| The body tap needs a third extra | The shell takes a tab to land on (§1). |

## What Olda has to do by hand

Nothing while it is being built. Once it is on his phone: long-press the home screen, add the two
widgets, and drag the tile into his quick-settings shade. The share target appears in Android's
share sheet on its own.
