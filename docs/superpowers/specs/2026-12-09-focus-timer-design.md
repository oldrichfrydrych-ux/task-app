# Focus timer and time tracking — design (Phase 5)

Agreed with Olda on 9 December 2026. The spec's Phase 5 section (`docs/design.md`) sketched this
feature as Claude's proposal; this document is what Olda actually decided, plus the calls Claude
made and marked as its own.

## Intent

Olda's words: the timer has to give him **time tracking** and **a way to cut off distraction when
he wants to start work on one particular task**.

So the timer is not a feature beside the task list — it is the door into working on a task. He taps
start on a task and two things happen at once: the phone goes quiet, and the time starts being
measured against that task. When he stops, the sitting is recorded.

That ordering decides what matters. The thing that must never break is the pair: *quiet* and *a
number he can trust afterwards*. Everything else is decoration.

## Goals

- Start a focus session from a specific task; the session is recorded against that task and,
  through it, that task's list.
- The phone goes quiet while focusing, at the **priority-only** level. What still gets through is
  whatever Olda's own Do Not Disturb is configured to allow — typically alarms and calls from
  starred contacts. The app sets the level and never writes his policy; see *Quiet mode* below.
- Measured time is visible next to planned time, so "30 planned, 52 actual" is a sentence the app
  can say.
- A session survives the app being closed, the process being killed, and the phone restarting.
- Forgotten or wrong sessions can be corrected or added by hand.
- Focus time by day, by week, by list and by task; a total on task detail; the Focus panel on the
  statistics screen, which was deliberately left empty for this phase.
- Phone only. Covered by the existing backup. Google Tasks gets nothing.
- Two modes: Pomodoro (25 focus / 5 short / 15 long after four rounds, all adjustable) and a
  stopwatch that counts up.

## Non-goals

- **Blocking other apps.** Android does not let an ordinary app stop you opening Instagram. Doing it
  anyway means an accessibility service — a tool built for disabled users, abused as an app blocker —
  and that is not going into this app. The honest ceiling is: the phone is silent, and the focus
  screen shows nothing but the work. Staying put is Olda's job, not the app's.
- Syncing sessions anywhere. No new network traffic, no new scopes.
- Past sessions drawn as bands in the Day view. The spec lists it as a later idea; it stays later.
- A widget or quick-settings tile for the timer.
- White noise or music during focus. The three focus sounds that have waited since 0.10 are
  end-of-round sounds, not a soundscape.

## Anti-goals

Things that would make this a failure even if every test passed:

- **A timer he stops using.** If the quiet mode eats a call he needed, he will stop starting the
  timer, and then the tracking dies with it. This is why the quiet is priority-only and not total.
- **A lost sitting.** If Android kills the app and forty minutes of real work vanish, the numbers
  stop being worth looking at. This is what the architecture below is chosen for.
- **A number that is not true.** A session that ran all night because he forgot it, counted as
  eleven hours of focus, is worse than no number. The app must notice and ask rather than guess.
- **A harder app.** The spec names complexity as an anti-goal for the whole project. Five tabs, two
  modes and a service are already a lot; nothing here gets a setting it does not need.

## Constraints

- Kotlin, Jetpack Compose, Material 3, Room, one `app` module, package `cz.olda.tasks`, minSdk 29.
- **No `android.*` imports and no `Context` in `data/`** — Phase 8 keeps the core buildable on
  Windows, and `DataLayerIsPlatformFreeTest` enforces it. The arithmetic of a session is pure; the
  service, the notification and the Do Not Disturb switch are Android-only files of their own.
- Code identifiers in English; every user-facing string in `res/values/strings.xml`.
- No new library.
- **Two new permissions, approved by Olda on 9 December 2026:**
  - a foreground-service permission, so the timer survives the screen going off;
  - `ACCESS_NOTIFICATION_POLICY`, which he grants once in Android's settings, so the app may switch
    Do Not Disturb on and off.
- Schema 6 → 7. The first migration in this project that carries real data, so it gets a test in
  both directions and a backup is taken before the first install.
- No dynamic colour. The screen uses the app's own palette from `docs/design.md`.

## Approaches

Two decisions were put to Olda. Both are his.

### Where the running timer lives — he chose B

- **A — the service owns the state.** A foreground service remembers the start and the mode, ticks
  the notification, and writes the session when stopped. Textbook, and fine for Pomodoro alone.
  *Cost:* a service is a process, and Android — Samsung especially — kills processes. A killed
  service loses the running session unless it writes the start down anyway, which is B with extra
  steps.
- **B — the database row *is* the timer (chosen).** Starting writes a row with a start time and no
  end. Such a row *means* "running". Everything else reads it: the screen, the chip on Today, the
  notification, the statistics. Elapsed time is `now − start − paused`, pure arithmetic, no ticking
  needed for correctness. The service holds nothing; it draws.
  *What it buys:* a killed app or a rebooted phone still has the row, so the session is still there.
  Correcting a forgotten sitting is the same table and the same write as a normal one — no special
  case. The arithmetic stays in `data/` with no Android imports.
  *What it costs:* a session nobody stopped stays open forever, so it needs the rule below.
- **C — add the time to the task.** No session table; the task carries a total.
  *Dropped:* it destroys the history. One sitting could not be corrected, no record of when he
  worked on what, nothing for the Day view later, and a session with no task could not exist at all.
  Olda asked for time tracking; this tracks only a sum.

### What the running screen looks like — he chose B

Three directions were drawn as phone mockups (canvas:
https://claude.ai/artifact/RYcSZ9yKrfL6oeDvSzHsGB).

- **A — the cell.** The screen goes black, giant time, nothing else. Strongest at the distraction
  half; shows neither the plan nor the measured time.
- **B — the ring (chosen).** The app's warm paper, a large ring, the time inside it, the task and its
  list under it, four dots for the Pomodoro round. Progress at a glance, stays in the app's own look.
  *The cost Claude raised and Olda accepted:* a draining ring only makes sense for Pomodoro. The
  answer is below under "The stopwatch's ring".
- **C — the task's card.** The card grows into the screen with *planned* and *measured* side by side.
  Best at the tracking half; busiest screen of the three.

## The how, as decided

Anything below marked **(Claude's call)** is a decision Claude made, not something Olda asked for.
They are the ones to check first when reading this.

### The table

`focus_session`, schema 7:

| column | type | meaning |
| --- | --- | --- |
| `id` | INTEGER, PK, generated | |
| `taskId` | INTEGER, null | the task; null for a session started on its own. FK to `tasks(id)`, `ON DELETE SET NULL` |
| `startedAt` | INTEGER, not null | epoch millis |
| `endedAt` | INTEGER, null | **null means running** |
| `pausedAt` | INTEGER, null | null means not paused |
| `pausedMillis` | INTEGER, not null, default 0 | paused time already accumulated |
| `mode` | TEXT, not null | `POMODORO` or `STOPWATCH` |
| `plannedMillis` | INTEGER, null | the round's length for a Pomodoro; null for the stopwatch |

Indices on `startedAt`, `taskId` and `endedAt`.

Decisions inside that table:

- **`ON DELETE SET NULL`, not cascade (Claude's call).** Tasks in this app are soft-deleted, so a
  hard delete should be rare — but if one happens, measured time must not be destroyed by it. The
  session keeps its minutes and loses its name.
- **No `listId` column (Claude's call).** The list is read through the task, the way the statistics
  screen already reads it. Time with no task counts as time without a list.
- **`plannedMillis` is stored per row (Claude's call).** The setting may change between sittings, and
  a row that knows its own intended length is what makes the recovery rule below exact instead of a
  guess.
- **At most one open session.** SQLite cannot express "only one null" as a constraint, so the
  repository enforces it: starting while a session is open is refused, and the caller is sent to the
  recovery rule.

### Breaks are not rows (Claude's call)

A break is not focus time, so it must never be able to show up as focus time. Rather than store
breaks in the same table and filter them out of every query for ever — one forgotten `WHERE` and the
numbers inflate silently — a break lives in the existing key–value `settings` table as
`focusBreakEndsAt` and `focusRoundsDone`. Durable enough to survive the app being killed, and
structurally incapable of polluting the statistics.

A break lost to a process death is a break, not a measurement. Nothing of value is gone.

### How a round ends — the bell, not the cut (Olda's decision)

Asked whether a Pomodoro run should advance by itself, Olda said: *when I'm deep in work it shouldn't
interrupt me; it has to make a sound, but we only move on when I click that we move on.*

So a round's length is a **bell, not a cut**:

- At `plannedMillis` of elapsed time an exact alarm plays *Konec fokusu* and posts a notification.
  Nothing else happens: no row is closed, no break is started.
- The session **keeps running**, and the ring goes past full into the overrun colour with "+7 min
  over plan" — the very display the stopwatch already uses. One behaviour, two modes.
- When he acknowledges — Pause, or next round — the session closes **at that moment**, so every
  minute he actually worked is in the record, and the break begins.
- The break rings its own sound when it runs out, and then waits too. The next round starts on a tap.
- `focusRoundsDone`, the four dots, resets when a run ends **(Claude's call)**.

**Reading his words (Claude's call).** He did not say what the clock does between the bell and his
tap. It keeps counting. Stopping the measurement at 25:00 while he works another ten minutes would
throw those ten minutes away, and a number smaller than the work he actually did is the anti-goal
this document opens with. If he meant the other thing, this is the line to correct.

**This is also the cheapest version to build (Claude's note).** Nothing starts itself in the
background, so the restriction on starting a foreground service from the background never arises:
the service is still alive through the overrun because the session never closed, and a break needs
no service at all — only an alarm and a notification. A self-advancing run would have needed a chain
of background service starts and a check on what this target SDK still allows.

### The arithmetic, pure, in `data/focus/`

No Android imports, so Phase 8 gets it for free:

- `elapsedMillis(session, now)` = `now − startedAt − pausedMillis − (pausedAt?.let { now − it } ?: 0)`
- `remainingMillis(session, now)` for a Pomodoro, `null` for the stopwatch.
- `ringFraction(session, priorMillis, plannedMillis, now)` — what the ring draws, 0..1, plus whether
  it is over. `priorMillis` is the task's already-recorded time; see *The stopwatch's ring*.
- `isForgotten(session, now)` — from elapsed time, never wall clock; see the recovery rule.

These are the unit-tested heart of the feature. Durations are millisecond arithmetic and so are
immune to time zones and summer time; grouping sessions **by day** is not, and reuses `dayOf` from
the statistics package rather than dividing by 86 400 000.

### The Android-only files

- `FocusService` — a foreground service whose only jobs are the ongoing notification (task name,
  elapsed or remaining, Pause and Stop actions) and keeping itself alive. It holds no state. If
  Android kills it, the row is still open; the next time the app is opened it re-attaches and starts
  the service again. **The notification is a view, not the truth.**
- `QuietMode` — switches Do Not Disturb to priority-only on start and puts the previous filter back
  when the run ends.
  **It sets the filter level only and never writes his Do Not Disturb policy (Claude's call).** What
  "priority" lets through is his own configuration, not something the filter level decides, and
  `ACCESS_NOTIFICATION_POLICY` would also let the app rewrite that configuration — reaching into a
  system setting of his, which this app does not do. Instead the app *reads* the policy, and the focus
  screen says plainly what will still come through ("Gets through: alarms, calls from starred
  contacts"), so the promise is accurate rather than assumed.
  If Do Not Disturb is **already on** when he starts, by hand or by a schedule, the app leaves it
  alone and restores nothing afterwards: there is nothing of its own to put back **(Claude's call)**.
  The previous filter goes into the `settings` table, not into memory, so a process death cannot
  leave his phone silent for ever. It is restored on the next app open that finds **no running
  session and no open break** — a break is not a row, so "no running session" alone would have lifted
  the quiet in the middle of a run. As a backstop, the end of a run books an alarm that restores the
  filter even if he never opens the app again **(Claude's call)**.
  Without the permission the timer still works, and the screen says the quiet is off with a row that
  takes him to the Android setting. It never silently skips it.
- `FocusAlarm` — the end of a Pomodoro round is an exact alarm, reusing the pattern
  `ReminderScheduler` already uses, so the bell rings even when the app is not on screen. It plays
  the sound and posts a notification, and that is all it does; see *How a round ends*. The same
  mechanism rings the end of a break and books the backstop that restores Do Not Disturb.
- The notification channels that carry the end-of-round and end-of-break sounds; see *The three
  sounds*.

### Quiet stays on through the breaks (Claude's call)

Switching Do Not Disturb off and on four times an hour is worse than one quiet hour. It goes on when
a run starts and comes off when the run ends, breaks included. A **pause** is not the end of a run —
it is a minute to answer the door — so pausing does not lift the quiet **(Claude's call)**.

A run ends when he stops it, or when a bell has rung and nothing has been acknowledged for a grace
period — he has walked away. Either way the restoring alarm described above fires, so the quiet has
an end even if he never picks the phone up again.

### The forgotten session (Claude's call)

**Counted in elapsed time, never wall clock (Claude's call).** A 25-minute round paused for an hour
passes `startedAt + plannedMillis` on the clock while only twelve real minutes were worked. So
`isForgotten` is computed from `elapsedMillis`, and **pausing cancels the round's bell while resuming
books it again**, or the bell would ring during the pause.

**One rule for both modes:** a session with more than 8 hours of elapsed time is treated as
forgotten. Since a round's length is a bell and not a cut, a Pomodoro row running past its plan is
normal rather than suspicious, so there is nothing to tell the two modes apart here — which is one
fewer rule than the earlier draft had **(Claude's call)**.

The app does not invent an end time for a forgotten session. The focus screen shows it as it is —
"running 14 h — did you forget to stop it?" — with three ways out: stop it now, type the end time,
or throw the session away. Until he answers, it is not counted anywhere.

### The stopwatch's ring (Claude's call)

This is the answer to the one weakness of the ring direction.

- **The ring measures the task, not the sitting (Claude's call).** The plan is a plan for the task, so
  a second sitting must not restart the ring at zero and claim "of 30 min planned" for a task that is
  already forty minutes in. The ring draws the task's recorded time plus this sitting; the number in
  the middle stays this sitting's, which is what he is watching. The prior total comes from one query
  and is passed into the pure function, so the arithmetic stays pure.
- **Under the plan:** the ring *fills* instead of draining. One full lap is the task's planned
  length. Inside: this sitting's elapsed time, and under it "of 30 min planned".
- **Over the plan:** the ring is full and turns to the overrun colour (`#C63F22` light,
  `#FF8E70` dark — the palette's "now line" shade), and the label under the time reads "+7 min over
  plan".
- **A task with no planned length:** no progress to show, so the ring is drawn as the bare track and
  the time sits inside it.

This recovers, in one shape and with no extra numbers, the plan-against-actual honesty that
direction C carried — and it is the thing that makes tracking worth having rather than a stopwatch
with a diary.

### Where it lives in the app

- **The Focus tab**, fifth in the floating bottom bar with a timer icon. Olda gave it that slot on
  9 December, which settles a contradiction the spec carried: it had promised the fifth slot both to
  a Focus tab (line 214) and to Phase 7's planning module (line 515). Planning therefore stays inside
  Lists for good. The tab shows the running session, or a start screen, with the list of past sessions
  underneath.
  Two costs come with it, both real work: four tabs, an add button and search already share a 390 dp
  pill, so the labels may have to go for good at that width; and the motion spec gives every tab icon
  its own drawn gesture, so there is a fifth animation to design.
- **Task detail** gets a Focus button and the task's total tracked time. The row's gestures are left
  alone — Phase 6 spent a day on them and this feature is not worth disturbing them.
- **Today** gets the running chip: elapsed time and the task's name; a tap opens the Focus screen.
- **Settings** gets the Pomodoro lengths and the quiet-mode row.
- **The statistics screen's Focus panel** finally has data: focus time today and this week, by list,
  and the busiest tasks.

### Finishing the task stops the session (Claude's call)

The timer is the door into working on a task, so ticking that task closes the door: the session stops
and its time is kept. That has to hold on **every** path that completes a task — the row's swipe, the
long-press sheet, task detail, and the reminder notification's own button, which runs with no UI at
all. Deleting the task stops the session too and keeps its minutes. Rescheduling does nothing to a
running session.

### A running session is not in the numbers yet (Claude's call)

Focus time today and this week, the total on task detail, and the statistics panel all count
**closed** sessions. The running one is shown live where he is already looking at it — the focus
screen and the chip on Today — and on task detail as a separate "+ running" line rather than folded
into the total. This keeps every statistics query a plain sum over finished rows, with no `now`
passed in and no ticking recomposition on screens that are not about the clock.

### The three sounds (Claude's call)

The sounds design (`2026-12-03-sounds-design.md`) names three — *Start fokusu*, *Konec fokusu*,
*Konec přestávky* — and says *Konec fokusu* has to sound with the screen off.

- *Start fokusu* plays through `SoundPool`, like every other sound in the app, so it obeys
  Settings → Sounds and the ringer check. The screen is on and he is looking at it.
- *Konec fokusu* and *Konec přestávky* each get a notification channel, `focus_end_v1` and
  `break_end_v1`. The sounds design names the screen-off requirement only for the focus end, but a
  break that ends silently while he is out of the room is a break that never ends — reading that
  silence as an oversight rather than a decision.
- Both channels are created with `setBypassDnd(true)`, so the app's own sound is not silenced by the
  quiet it just switched on.
- With Settings → Sounds off, the notification goes out on a third, silent channel
  (`focus_silent_v1`), so his own setting still wins. Channel settings are immutable after creation,
  which is why all three are `_v1` and a different tone later means `_v2` — the rule the reminder
  channel already documents.

### What gets tested

- Pure unit tests for every function above: elapsed with and without pauses, a pause that is still
  open, over-plan, the ring fraction, and each branch of the forgotten rule.
- A Room test for the 6 → 7 migration **with rows already in the database**, plus the foreign key
  going null and the one-open-session rule being enforced. Forward only: every migration in this
  project so far is forward-only and additive, so there is no backward migration to test. The way
  back is restoring a schema-6 backup, and since the backup is a whole-file copy of the database,
  `focus_session` is covered by it with no work at all.
- Device tests for the screen's four states (Pomodoro running, stopwatch under plan, stopwatch over
  plan, break), the chip on Today, and the forgotten-session prompt.
- The service and the Do Not Disturb switch are asserted through what they leave in the database and
  the settings table; the notification's own pixels are not tested.

## What is left to the builder

- The Compose structure of the focus screen, and whether the ring is a `Canvas` or a stroked
  `CircularProgressIndicator`.
- Where the one-second tick that redraws the time lives — it belongs to the UI only; nothing below
  the UI needs a clock that ticks.
- The exact wording of every string, within the app's existing voice, and the icon for the tab.
- The grace period on the Pomodoro recovery rule, and the shape of the past-sessions editor.
- The foreground-service type to declare, which depends on what the current target SDK will accept
  for a timer.

## What a fresh builder asked, and what came back

A builder who had not seen the conversation was given this document and asked what it would still
have to guess at. Eight things came back. Six are settled above and marked **(Claude's call)** — the
quiet mode's filter against policy, pause against the forgotten rule, what the ring measures, the
three sounds, what finishing a task does to a running session, and whether a running session counts
in the numbers yet. Two went to Olda on 9 December:

1. **Who gets the bottom bar's fifth slot?** → **Focus.** Planning stays inside Lists for good.
2. **Does a Pomodoro run advance by itself?** → **No, and the round's end is a bell rather than a
   cut.** His words: *when I'm deep in work it shouldn't interrupt me; it has to make a sound, but we
   only move on when I click that we move on.* Written up under *How a round ends*, with the one
   thing his answer left open — what the clock does between the bell and the tap — marked as Claude's
   reading.

Nothing is open. The **(Claude's call)** lines are where to disagree while reading.
