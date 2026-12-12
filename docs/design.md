# Own task app — design & roadmap

Nov 23, 2026 · Oldřich Frydrych
Live version with diagrams: https://claude.ai/artifact/St9TAeWyo8ztnwEN1Tex6W

## Intent and why

A personal Android task app that is a pleasure to use, with natural-language quick-add in Czech and English, built on Google Tasks so tasks still show up in Google Calendar and Gmail.

- **Why not TickTick:** the design doesn't suit Olda, and it lacks the natural-language input he wants.
- **Why Google Tasks underneath:** its own app is barebones; its only value is living in the Google ecosystem and working with Calendar. Here it is the sync layer, not the app.
- **Inspiration:** Todoist for clean, fast plain-language quick-add; Memorigi for a distinctive look and structure (groups, lists, headings, tasks, tags).
- **Also an experiment:** a first Android app built with AI, so learning that workflow is part of the point.

## Goals, non-goals, anti-goals

**Goals**

- A look Olda enjoys: the warm "rail" direction he chose on 23 November (see Look).
- Capture by typing a sentence: "zítra ve 3 zavolat na úřad #práce" becomes a task with a date, a time and a list.
- Two-way sync with Google Tasks, so tasks appear in Google Calendar and Gmail.
- A focus timer and time tracker like TickTick's, tied to tasks.
- Recurring tasks can be hidden when they clutter the day.
- Learn how to build an Android app with AI.
- A Windows version later (Phase 8), built from the same Kotlin code rather than as a separate app.
- Share tasks and the Inbox with Do-day, Olda's companion calendar app (Phase 4b).
- Animations that feel good and explain what happened: quick, springy and never in the way (see Motion).

**Non-goals**

- iOS and web versions. Until the Windows version arrives, Google's own Tasks panel in Gmail and Calendar shows the tasks on a computer.
- Sharing, teams or collaboration.
- A Play Store release. The app goes straight from Android Studio onto Olda's phone.
- Matching TickTick feature for feature (habits, Eisenhower matrix). The focus timer is the exception: it is in, as Phase 5.

**Anti-goals** (it fails even if it technically works)

- Capturing a task is slower than in TickTick.
- Sync loses or duplicates tasks.
- The app slowly gets as cluttered as the ones it replaces.
- The code grows past what Olda and an AI assistant can follow.

## Constraints

- **What Google Tasks syncs:** title, notes (up to 8,192 characters), due date without a time, done or not, and one level of subtasks. It does not sync start dates, time of day, recurrence, priority, tags or reminders ([Tasks.org's sync table](https://www.tasks.org/docs/sync_google_tasks)).
- **Consequence:** the app keeps its own database on the phone as the source of truth. The time of day is also written as a line in the task's notes, so it is visible on the desktop. Calendar still shows such tasks as all-day.
- **Mixed Czech and English input:** ready-made date parsers mostly understand English only, so the app gets its own parser that handles both languages, even in one line.
- **Google sign-in:** the app needs its own Google Cloud project. While that project is in "Testing" status, [authorizations expire seven days after consent](https://support.google.com/cloud/answer/15549945), so switch it to "In production" (unverified) to avoid signing in every week.
- **Which Google account:** Olda's personal account (confirmed).
- **Time and skills:** evenings and weekends, first Android app. The AI writes most of the code; Olda steers, tests on his phone and reviews.

## Approaches

Olda picked A: build from scratch.

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| A. Native app from scratch (Kotlin, Jetpack Compose) | Full control of look and behaviour; a small codebase Olda and an AI can fully follow | Sync, reminders and widgets must be built | **Picked** |
| B. Fork Tasks.org and restyle it | Google Tasks sync, reminders and widgets work on day one | A Todoist or Memorigi look touches almost every screen of a large, mature codebase | Rejected |
| C. Cross-platform or web app | Could also run on the desktop | Not what was asked; the desktop is already covered by Google's Tasks panel | Dropped |

**Update 24 November:** Olda wants a Windows version eventually. That stays inside approach A: Kotlin Multiplatform with Compose Multiplatform builds a Windows app from the same Kotlin code, so no web app is needed (Phase 8).

## Design

One Kotlin app with three parts: a database on the phone holds everything, a parser turns Czech or English sentences into tasks, and a background job syncs the basics with Google Tasks. Only title, notes, date and done status travel to Google.

### Stack

- Kotlin and Jetpack Compose, with Material 3 as the base under a custom theme.
- Room (SQLite) for the database, WorkManager for background sync, scheduled notifications for reminders.
- Google sign-in through Google Identity Services; Google Tasks API over REST.
- **Ready for Windows (Phase 8):** the code stays in one `app` module until then, but the core (database entities, DAOs and repositories, text normalising, the quick-add parser, sync logic) uses no Android-only APIs: no `android.*` imports and no `Context`. Android-only work (building the database, WorkManager, notifications, Google sign-in) sits in its own small files. Phase 8 then moves the core into a shared Kotlin Multiplatform module instead of rewriting it.

### Structure

Memorigi-style: groups → lists → headings → tasks → one level of subtasks, with tags across lists. Each list maps to a Google task list; groups, headings, tags and priority stay in the app.

- **Task:** title, notes, list, heading, parent task, due date, due time, priority 1–4, tags, done, order, an optional duration, an optional goal or project, plus Google id and last-change time for sync.
- **List:** name, colour (a preset or any hex code), icon, group, Google list id.
- **Group, heading, tag:** name and order; tags also get a colour (a preset or any hex code).

### Czech and English quick-add

One line of text becomes a task. Symbols follow Todoist. Czech and English work side by side, even in the same line.

| You type | The app understands |
| --- | --- |
| dnes, zítra, pozítří / today, tomorrow | that date |
| v pondělí, příští pátek / on Monday, next Friday | the next such day |
| 24. 12., 24.12.2026 / Dec 24 | that date |
| ve 3, v 15:30, večer / at 3, at 3:30 pm, tonight | a time; "ve 3" or "at 3" means 15:00 (hours 1–7 read as afternoon) |
| za 3 dny, za hodinu / in 3 days, in an hour | relative date or time |
| každý den, každé pondělí / every day, every Monday | repeats |
| #práce | list |
| @telefon | tag |
| p1 to p4 | priority |

- Recognised parts highlight as you type and drop out of the title; tapping a highlight undoes it.
- Works without diacritics ("zitra").
- Backed by a test suite of 100+ real phrases in both languages from Olda's own tasks.

### Google Tasks sync

- Each sync pulls tasks changed since the last one and pushes local changes.
- Conflicts: the newer change to a task wins.
- Due time goes into the notes as a line such as "⏰ 15:30". Recurring tasks: when one is completed, the app creates the next one.
- Runs when the app opens, about a minute after an edit, periodically in the background, and on pull-to-refresh.
- Tags, priorities and headings exist only on the phone, so a backup to a file protects them.

**Built on 29 November (Phase 4), and running against his account since 2 December.**
The decisions Olda made that day:

- **There is one old task in his Google Tasks and he wants it kept**, so the first sync adopts it
  and no title-matching merge was built.
- **Genuinely two-way**, not a push with a safety net: he will tick tasks off and add them in
  Gmail's panel. That is what makes the `⏰ 15:30` line readable as well as writable, makes a tick
  in Gmail create a repeat's next occurrence here, and makes deletions come down.
- **Ktor for HTTP and Google's `AuthorizationClient` for the token**, over a leaner hand-written
  client, for Phase 8 and because untested plumbing is where "nothing lost" goes wrong. The app
  stores no refresh token and no client secret.
- **The first sync just runs**, with no screen previewing it: on that run the only thing coming
  *down* is a single task, so a mapping bug makes a mess in Google and not on the phone.

How it works, in one paragraph: each task row carries a **shadow** — the last version the phone and
Google agreed on, as JSON — so "changed here" and "changed there" are answered by comparing values
rather than two clocks, and a conflict resolves **field by field**. An earlier design detected local
change from `updatedAt`, which moves for priority, heading, recurrence and snooze; that would have
let raising a priority on the phone silently un-tick a task ticked in Gmail.

- **Switching the Cloud project to "In production" does not remove the unverified-app warning.** It
  only stops the seven-day expiry. The `tasks` scope is sensitive, so consent shows "Google hasn't
  verified this app" and he clicks *Advanced → Go to (unsafe)* once. Checked on 29 November.
- **Expect the hourly background run to be unreliable on this phone.** It is the same ColorOS
  throttling that made Phase 3's reminders late, so app-open and pull-to-refresh are the triggers
  that carry this phase. Measuring what the hourly run actually does overnight is still to do.
- **A write Google accepts whose reply is lost will be sent again** on the next run; the Tasks API
  offers no idempotency key. Not yet seen, and written down rather than guessed at.

### Reminders

A notification at the due time, with Done and Snooze buttons.

**Built on 28 November (Phase 3).** The decisions Olda made that day:

- A task with a time rings at that minute; a task dated with no time rings at **08:00**, the same
  hour the parser reads as `ráno`. A task with no date never rings.
- **Snooze means an hour**, and can be tapped again. It moves the ring and never the task: the task
  stays due when it was due and goes overdue normally.
- **Done** ticks the task off without opening the app, through the same path as ticking it on
  screen — so a repeating task creates its next occurrence from the notification.
- Exact alarms are granted at install (`USE_EXACT_ALARM`), so there is no Settings trip. The app
  asks once for permission to post notifications; if that is refused, Settings says so.
- **A reminder missed while the phone was off does not arrive late.** The task is on Today, overdue,
  which is where the app shows it anyway. Firing a just-missed one needs a column to remember what
  has already been shown, and that is written down as a later addition.
- **On Olda's phone a reminder arrives within about two minutes of its minute, either side, and
  that is accepted.** Measured on 28 November: 74 seconds late, and 49 after the app was exempted
  from battery optimisation. Re-measured on 12 December 2026 on Android 16, two 25-minute bookings
  through the shipped scheduler, each timed off `logcat -b system`'s `AlarmManager: sending alarm`
  line: **1 min 48 s late one time and 2 min 02 s early the other.** Early is not a slip of the
  pen, and the 28 November note did not contemplate it: the early booking's `whenElapsed` was
  rewritten *backwards* onto the very instant another app's alarm was due, and the two were sent in
  the same millisecond. ColorOS coalesces an alarm into a neighbouring batch in either direction.
  The late one landed within a second of where the dump's `policyWhenElapsed: ... adjustment=`
  entry had said it would, which is where to look next time rather than guessing.
  Worth knowing which direction matters: for the 08:00 nudge, two minutes either way is nothing. For
  a reminder meaning "leave now", early is a worse kind of wrong than late, and that is the case
  that would make the lever below worth its price.
- ColorOS attaches a window to the alarm whatever the app asks for. The booking is made at the
  exact second with `setExactAndAllowWhileIdle` and `USE_EXACT_ALARM` granted, and `dumpsys alarm`
  still shows a window: on Android 16 it is **three quarters of the wait, capped at an hour** -
  `windowLength 1124992` for a booking 25 minutes out and `3600000` for one 12 hours out, warm or
  cold alike, which is not the `+2m23s` warm / `+1h` closed this note recorded in November. The
  same entry reads `exactAllowReason=policy_permission`: Android acknowledges this app's
  exact-alarm permission and windows the alarm anyway, so the permission is not what buys the
  minute. **A window is permission to drift, not a measurement of drift** - both timings above
  landed about two minutes out, nowhere near the 18 minutes their window allowed, so the window is
  not a number to quote to him as lateness.
- **The way to make it exact is `setAlarmClock()`**, which no policy may delay - documented, and
  not re-tested on 16, so whether backwards coalescing can reach an alarm-clock alarm is an open
  question. Its price is a permanent alarm-clock icon in the status bar, and Olda's call on
  28 November was that a minute is not worth that. **He was asked again on 12 December, with the two
  timings above in hand, and chose the same thing** - two minutes either side being the same order as
  the 74 seconds he accepted first, so this is a decision made twice, and on better numbers the
  second time. If the 08:00 nudge ever drifts far enough to annoy him, that is still
  the lever - and it need not be all or nothing, since only a reminder he gave a time to is a
  promise about a minute, while the 08:00 nudge for tasks dated with no time could stay loose and
  keep the icon off his status bar most of the time. Not built, and his call if he wants it.
- One alarm is booked at a time, re-armed after a restart, a clock or time-zone change, and a
  reinstall — the last because every `installDebug` cancels an app's alarms.

### Recurring tasks

Olda wants recurring tasks to be hideable; the details are Claude's proposal.

- A small repeat icon marks every recurring task.
- A "Hide recurring" switch on Today (both views) and Upcoming; the app remembers the choice.
- Hidden tasks collapse into one row, such as "3 recurring hidden", so nothing disappears silently. Overdue recurring tasks always stay visible.

**Built on 28 November (Phase 3).** As it turned out:

- **The next occurrence keeps the schedule and skips what was missed.** A daily task due Monday and
  ticked on Wednesday comes back on Thursday, not on the Tuesday it missed; a weekly Monday task
  stays on Mondays; "every 3 days" keeps its rhythm. Nothing it creates is ever already overdue.
- **A repeat picker**, reached from the Repeat row on task detail and from the ↺ chip in quick-add:
  Does not repeat, Every day, Every week on the task's own weekday, Every month, Every year, and
  Custom for every N days, weeks, months or years.
- The switch is a **labelled chip** rather than an icon, under the week strip on Today and under the
  header on Upcoming, and one choice serves both screens.
- **The chip changes which rows are listed and nothing that counts a day:** the glance line's "2 of
  7 done" still counts the hidden ones, the week dots are untouched, and "Nothing due today" never
  appears above a folded row.
- The Day view inherits the chip when it arrives; it is still drawn and disabled.

**A gesture slips one occurrence; an edit moves the series (4 December, Phase 6).** Pushing a
repeating task to another day with a swipe or the long-press sheet moves **only that occurrence**:
the next one still comes from where the series was. Changing the date on task detail moves the
series itself, which is what editing a task means. The phone remembers where the series was in a
`seriesAnchor` column (schema 5) that is empty for every task until a gesture slips it, and that an
edit clears again. It is local only: Google Tasks never sees it.

### Durations

A task can have an optional duration, kept only on the phone. The Day view sizes blocks by it and finds free time; a task without one shows as a 30-minute block.

### Focus timer and time tracking (Phase 5)

Olda wants TickTick-style focus time; the details are Claude's proposal.

- **Two modes:** Pomodoro (25 min focus, 5 min break, a 15 min break after four rounds; all adjustable) and a stopwatch that counts up.
- **Start from a task** (its row or detail) or on its own. The session is recorded against that task and its list.
- **Keeps running** when the app is closed or the screen is off, with pause and stop in a notification. A small running-timer chip shows on Today.
- **Records:** each session stores the task (optional), start, end, length and mode. Forgotten sessions can be added or corrected by hand.
- **Stats:** focus time today and this week, by list and by task. A task's detail shows its total tracked time.
- **Storage:** only on the phone, covered by the backup. Google Tasks gets nothing.
- **Navigation:** a Focus tab with a timer icon in the bottom bar.
- **Later ideas:** turn on Do Not Disturb during focus; show past sessions as thin bands in the Day view.

### Screens in the first version

Today (List and Day views), Upcoming, Inbox, Lists (by group), a list with its headings, task detail, the quick-add sheet, Search, Settings. Focus arrives in Phase 5.

### Look

Chosen on 23 November: the warm "rail" direction. Today shows the same tasks in two views, switched at the top right (mockups: https://claude.ai/artifact/7KbFvurP9WWc49FXhS2A2j, page "Chosen direction").

- **List view (default):** a compact rail with the start time on the left and the list name on the right. A thin bar under the week strip shows how the day splits across lists.
- **Day view:** a time grid from 08:00 to 20:00 with blocks sized by duration, free slots as dashed drop targets, and a day strip on top.
- **Shared frame:** header with the List/Day switch, a week strip with one dot per list that has tasks that day, overdue first, Anytime last, a "Tomorrow" row, and a floating bottom bar (a dark rounded pill) with a coral add button.
- **Type and shape:** Manrope, which covers all Czech letters. Cards have 16–22 px corners; buttons and bars are fully round; touch targets are at least 44 px.

| Colour role | Light | Dark |
| --- | --- | --- |
| Background | #FAF7F3 | #1A1714 |
| Surface (cards) | #FFFFFF | #24201C |
| Text | #1F1B17 | #F4EFE9 |
| Secondary text | #6B6157 | #BDB3A8 |
| Rail and grid lines | #E2DAD0 | #3A342E |
| Now line / its text | #E0603F / #C63F22 | #FF7A59 / #FF8E70 |
| Add button | #E2502A | #E2502A |
| Bottom bar | #1F1B17 | #2C2722 |

| List colour | Light | Dark |
| --- | --- | --- |
| Blue | #3D6BE0 | #7EA2FF |
| Orange | #E07B39 | #FF9F5A |
| Green | #23865A | #5ED29A |
| Purple | #7C4FE0 | #B794FF |
| Teal | #157D89 | #5CC8D2 |
| Red | #D43D3D | #FF7B7B |
| Pink | #C2418A | #F28BC4 |
| Amber | #B7791F | #F2C155 |
| Olive | #6E7F1E | #B7CC5A |
| Brown | #8A5A3C | #D1A07E |
| Slate | #5B6575 | #A9B3C2 |
| Cyan | #1E88B8 | #6EC6EE |

These are presets: any of them can be swapped for a custom colour (see Colours). Text written in a list's colour uses a darker shade in light mode so it keeps 4.5:1 contrast.

### Themes

**Built on 30 November** (`docs/superpowers/specs/2026-11-30-theming-design.md`). Olda asked for a
look he can change — "something that will diametrically change the look, but nothing that will
break the idea of the design" — so a theme is a set of colours and nothing else. The layout, the
rail, the ink pill, the rings, Manrope and the rounded corners are the same in all of them.

- **Six themes in Settings → Appearance:** Paper (the table above), Sepia, Mist, Forest, Carbon,
  and Custom, where he sets seven colours himself — paper, cards, text, quiet text, lines, accent,
  bottom bar — for a light and a dark half. Each is shown as a small live Today screen in its own
  colours, so a theme he cannot read still has a legible card to tap his way out of.
- **Theming sits inside light/dark, not instead of it.** Every theme has both halves and the
  phone's setting keeps choosing; Carbon is simply dark in both.
- **A list's, a tag's and a priority's colour are his and no theme touches them.** The shade that
  keeps text in them readable now takes its direction from the theme's own paper rather than from
  Android's setting, which Carbon breaks.
- **Stored in the settings table** — one row for the theme, sixteen for the custom one — so the
  backup file already carries them. None of it reaches Google Tasks.

### Motion

Olda wants cool, intuitive animations in this app and in the companion calendar; the details are Claude's proposal.

- **Springs, not timers:** movement uses spring physics (Compose `spring()`), so it settles naturally and the next touch can interrupt it midway.
- **Fast:** most transitions finish in 200–350 ms. Nothing makes you wait before you can keep working.
- **Cause and effect:** things grow from where you tapped and go where they belong. The quick-add sheet rises out of the add button, a new task slides into its list or day, and a completed task's circle fills, its title strikes through and the row folds away.
- **Live quick-add:** recognised words light up with a small pop as you type; tapping a highlight to undo it fades it back into plain text.
- **Dragging:** a task dragged to another day or into a free slot in the Day view lifts with a shadow, the other items make room, and it snaps in with a light haptic tick.
- **List ↔ Day:** switching views morphs each task row into its time block instead of cutting between screens.
- **Bottom bar:** the selected-tab pill slides between tabs; the bar slims down while you scroll down and comes back when you scroll up.
- **Tab icons:** tapping a tab makes its icon do the thing the icon draws, and the part that moves is the part that means something: the clock's face sweeps a whole turn, the calendar's page slides out and the next one in while its frame stays put, something falls into the inbox and the tray gives under it, and a wave runs through the four tiles of the Lists icon, top-left to bottom-right. Each gesture winds up or recoils rather than sliding politely from A to B: the clock turns backwards before it spins, the tray rebounds past its own level before it settles. Every tap, including one on the tab you are already on. These are the one place the 200–350 ms rule above does not hold: they run close to a second, because nothing waits for them — the tab switches on the tap and the icon finishes afterwards — and at the speed the rest of the app moves they went by unread. Material 3 Expressive asks for spring physics and for things that answer a touch; the four gestures themselves are ours. A gesture that would suit any icon — a tilt, a bounce — suits none of them, which is why the three icons that need it are drawn from parts rather than as one shape.
- **The phone's setting wins:** with Android's "Remove animations" on, everything still works, with simple fades.

### Sound

Built in Phase 6, from `docs/superpowers/specs/2026-12-03-sounds-design.md`, which has the
frequencies. Ten sounds were designed; seven are in the app — six the app plays itself and the
reminder's — all in D major pentatonic so no two of them can clash, and all under 250 ms except
the finished day.

- **What makes a sound:** a tick (*Hotovo*), the last of a day's own tasks (*Den splněn*, which is
  the one longer sound), adding a task, undoing anything, confirming a delete, and a block landing
  in the Day view.
- **The ring filling is the sound,** not the row leaving: the cue fires before the write. Ticking a
  task on its detail screen sounds too, subtasks included, but completing a parent sounds **once**,
  however many subtasks the database rewrites with it.
- **A streak:** ticks within four seconds of each other climb four steps in pitch and then stay
  there. The day ending, or an undo, puts it back to the bottom.
- **Overdue is not part of the day.** A task left from last week does not hold *Den splněn* open,
  and clearing one never plays it — if overdue work is not the day, finishing it is not finishing
  the day.
- **Deliberately silent:** typing, switching tabs, opening a task, scrolling, syncing, snoozing,
  errors, and making a block longer. A resize is an adjustment; a drop is a decision.
- **The three levels** — Settings → Sounds: *All*, *Important only* (the default: just the tick and
  the finished day), *Off*. One switch, not six, and no volume slider of the app's own: the
  phone's volume is the volume.
- **A silent phone is silent.** Before any sound the app reads the ringer switch; anything but
  normal plays nothing. **Do Not Disturb is deliberately not read** — priority-only mode leaves the
  ringer normal, and Olda silences meetings with the volume rocker, which the ringer check already
  catches.
- **Haptics are outside the setting.** `CONFIRM` where a ring fills and a short tick where a block
  lands, whatever Sounds is set to: on a phone switched to silent they are the only confirmation a
  tick gets, which is the whole point of reading the ringer.
- **Reminders ring in the app's own voice too,** and are outside all of this. The tone belongs to
  the notification channel, so Android plays it and Android's own per-channel settings are where it
  is silenced or changed; Sounds → *Off* quietens the app, not the reminding. **This one was a
  one-way door:** a channel's sound cannot be changed after the channel exists, so the app had to
  create a new channel and delete the old `reminders`, which discarded anything set on the old
  channel by hand and took any un-dealt-with reminder in the shade with it. It cost **two** doors,
  not one: `reminders_v2` went out naming the tone by its numeric resource id, which a later build
  can renumber, and correcting that to the resource's name took `reminders_v3` — deleting a channel
  does not make Android forget it, so the same id would have come back carrying the old setting.
  The channel in the app is `reminders_v3`; a different tone later means `_v4` and the same cost.
  `Notifications.kt` says so where it matters.
- **Where the sounds come from:** generated from numbers by a Gradle task, `gradlew.bat
  generateSounds`, and committed as eleven WAVs in `res/raw` (about 430 kB). Changing a tone means
  changing a number and running that, not finding a sound file somewhere.
- **The three focus sounds** from the design wait for Phase 5, because one of them has to sound
  with the screen off, which needs its own notification channel.

### Gesta na řádku

Asked for on 3 December for Phase 6, designed with Olda on 4 December, and built the same day. A
task row can be acted on without being opened, and **which action sits on which swipe is his to
set**.

- **Two swipes.** A horizontal drag moves the row and reveals a **pill** in the gap: an icon and
  the action's name in capitals, growing from the swiped edge. Past a quarter of the row's width,
  letting go fires it; short of that the row springs back and nothing happens. The pill is drawn
  **only inside that gap** — a task row has no background of its own, so an unclipped pill shows
  through the row rather than behind it, and the returning row has nothing to wipe it away with
  (Olda's first finding on 0.12, fixed in 0.13). The word itself is still measured against the
  whole row, so it is revealed as the gap widens rather than broken mid-way.
- **Four actions**, all four of them on both the swipes and the long press: **Hotovo**, **Zítra**
  (one day on), **Přeplánovat** (a short sheet of days), **Smazat**. Each has an undo; a side can
  also be set to **Nic**, which gives the row no gesture at all on that side.
- *Hotovo* and *Smazat* take the row out of the list, so it stays off the edge while the gap folds;
  *Zítra* and *Přeplánovat* spring the row back, because the task may well still belong where it is.
- **A long press** opens a bottom sheet titled with the task and listing all four, *Smazat* in the
  theme's error colour, with a short haptic as the press lands. It hides nothing that a swipe
  already does: a menu that did would make him remember which gesture is which.
- **The reschedule sheet** offers **Dnes**, **Zítra** and **Příští týden**, each with the date it
  means beside it, and **Vybrat datum…** for the Material date picker. It moves the day and leaves
  the hour exactly where it was.
- **Delete does not ask.** The delete is soft and one tap from coming back, so a dialog would turn
  the fast path back into the slow one; it plays the same *Smazáno* cue the dialog plays. Deleting
  from task detail keeps its dialog — there the task is open in front of him.
- **A row that leaves because of a gesture folds**, whichever gesture it was, with the same 120 ms
  hold and spring a completion has always had. A row leaving for any other reason — a search
  re-querying, the week strip swapping the day, a sync bringing a change down — still simply goes.
  Only a tick folds struck through.
- **Colours are the meaning, not the theme:** *Hotovo* green (the palette's own Green, through the
  app's contrast shading, so Carbon gets a readable pill rather than a bright one), *Zítra* and
  *Přeplánovat* in the theme's accent, *Smazat* in its error colour.
- **Settings → Gesta** holds two rows, *Tah doprava* and *Tah doleva*, each showing what it holds
  now and opening the five choices. Defaults: doprava *Hotovo*, doleva *Přeplánovat*. Picking the
  action the other side already holds **swaps them**. Stored as `gesture.swipeRight` and
  `gesture.swipeLeft`, so the mapping is in the backup file and survives a restore; an unknown
  stored value reads as the default. Nothing reaches Google Tasks.
- **Where the gestures are:** every screen that lists task rows — Today in both views, Upcoming,
  Inbox, Search, a list's detail — and the Day view's overdue strip. **Where they are not:** the
  Day view's time blocks, which answer a long press with a lift; task detail's subtask rows; and
  the folded "recurring hidden" row. None of those is a row in a list.

### App icon

The Today screen in miniature: on Paper, a rail with three rings in the list colours — blue done
with a tick, orange and green still open — and three title bars beside them. Olda picked it on
4 December 2026 from four directions drawn in
`docs/proposals/2026-12-03-widgets-icon-sound/`, which keeps the other three and the geometry.
The trade-off he took with it: it is the most *this app* of the four and the most detail at 32 px.

- **Three layers, three files.** `ic_launcher_background.xml` is flat Paper; the drawing is in
  `ic_launcher_foreground.xml`, inside the safe circle of radius 33 on the 108 dp canvas, because
  a launcher may crop 18 dp off every edge.
- **The themed icon has a layer of its own,** `ic_launcher_monochrome.xml`. Android reads only its
  alpha, so the tick has to be a **hole** — one path, circle plus the tick's outline, with
  `evenOdd` — and the rail shrinks to two dashes between the rings, since the open rings have no
  fill there for it to hide behind. Pointing `<monochrome>` at the foreground, which is what
  Android Studio's template does, is the mistake `LauncherIconTest` exists to catch.
- **No bitmaps.** At minSdk 29 the `mipmap-*dpi` WebP fallbacks are never read, so they are gone
  rather than regenerated; the adaptive XML in `mipmap-anydpi` is the icon on every phone the app
  runs on.

### Notification icon

One task row out of the app: an open ring with the title bar beside it, in
`drawable/ic_notification.xml`. Olda picked it on 5 December 2026 over a notched ring and a stack of
three bars. What it replaced was Material's bell, borrowed and never designed — the same bell half
the notifications on his phone show, which is why he could not find the app's own in the row.

- **Only the alpha is drawn.** Android tints a small icon itself and throws the colour away, so
  white and fully transparent are the only values in the file that mean anything, and a gradient
  would survive only as a smear. A coloured small icon does not look wrong, it looks like a white
  blob, so nothing but `NotificationIconTest` would notice.
- **Both parts are strokes.** The hole in the ring is 5.8 dp across and the gap to the bar 2 dp,
  which is what still reads at the ~18 px the status bar draws this at. Filling the ring would make
  it a dot, and a filled ring with the tick cut out would say *done*, which a reminder is not — it
  is also Google Tasks' and Todoist's own mark.
- **It is not the launcher icon.** That one is the rail, three rings and three bars together; this
  is one of its rows, with neither the rail nor the other two.
- **The drawing sits in the middle 20 dp** of the 24 dp canvas, which leaves the 2 dp margin a small
  icon wants on every edge.

### Colours: presets plus any hex code

Every colour (lists, tags, priorities) starts as a preset and can be changed to any colour by hex code, as Olda asked. The details are Claude's proposal; built in Phase 1 with the lists.

- **Picker:** the 12 preset swatches above, plus "Custom" with a hex field (#RRGGBB, with or without the #). An invalid code shows an error and can't be saved.
- **Preview:** the picker shows the colour on a light and a dark card before saving. If text in that colour would fall below 4.5:1 contrast, it warns but still allows it.
- **Dark mode:** presets have their own dark shade. For a custom colour the app works out a lighter shade for dark mode and a darker text shade for light mode; a second hex code for dark mode can be set if the automatic one looks wrong.
- **Priority presets:** p1 Red, p2 Orange, p3 Blue, p4 no colour (secondary text); each can be changed in Settings → Colours.
- **Defaults:** a new list takes the next preset in order; a new tag takes Slate.
- **Storage:** colours are saved as hex values, so custom ones survive updates. None of them sync to Google Tasks.

### Widgets and capture from anywhere

Built 7 December 2026. Three doors into one sheet, so writing a task down never means finding the
app first: a widget on the home screen, a tile in the quick-settings shade, and this app's name in
every other app's share sheet.

All three build the same intent, and `MainActivity` reads it the way it already reads a tapped
reminder. **Nothing a door brings overwrites what is already typed** — the quick-add draft survives
a dismissal on purpose, so an incoming title goes under the note when the field is not empty. The
intent is marked once read, so Android's redelivery after a rotation or a process death does not
put the sheet back up with yesterday's share.

- **Quick-add widget, 4x1.** An ink pill asking *What needs doing?* and the coral `+`; both open
  the empty sheet. It reads the theme and nothing else, so there is no count to go stale and
  nothing it can fail to draw. One line of text, ellipsized: a 4x1 widget can be 40 dp tall and
  every text size on the phone can be doubled, and the fainter second line the first sketch had
  cannot survive both.
- **Inbox widget, 2x2.** The Inbox's colour dot, its open count, up to three titles, and a line
  saying how many more are waiting. Up to three, because the count is the point and a row drawn
  past the bottom of the widget is a row the launcher cuts off: each instance is given as many
  titles as its own height and Olda's text size leave room for, and the rest are said as a
  number. At the top of the text-size slider, in a widget shrunk to its smallest, that is one. The body opens the app on the Inbox tab; a quiet
  `+` — not coral, because one accent per home screen — opens the sheet with the Inbox pinned
  explicitly, since a pin left in an abandoned draft would otherwise drop the task elsewhere. It
  reads the same query as the Inbox screen, so its number is the number behind it. An Inbox with
  nothing in it says so.
- **Quick-settings tile.** *Add task*, one tap from the status bar over any app, which is the one
  capture point a home-screen widget cannot reach. It needs an unlocked phone: capture from the
  lock screen would mean the whole task list behind no lock at all.
- **The share rule.** A share carries two things, and which wins matters. When Chrome or Gmail
  share selected text, the subject is the page's title and the text is the sentence Olda picked —
  so **the text becomes the task** and the subject goes to the note. A link is the exception,
  because a task called `https://…` is one he would retype every time: the link goes to the note
  and the page's title becomes the task. A sentence ending in a link — what Chrome sends when a
  page is shared with a selection — splits there, keeping the sentence as the task. A share
  carrying nothing usable still opens the sheet, empty, rather than a task named after nothing,
  and so does a bare link with no page title to go with it.
- **Staying fresh without a timer.** Room's invalidation tracker pokes the placed widgets, the way
  the app already tells Do-day. The write that matters most is the one no screen makes — a task
  ticked in Gmail and pulled down by the sync worker — and the tracker sees that for the same
  reason it sees a tap. A list recoloured pokes too, since the widget's dot is the Inbox's own
  colour — the same colour the app rings an Inbox task with. The heading is not the stored name but
  the app's own word for that tab, which is what the Inbox screen shows and the one thing in the
  app a rename cannot reach. A sync-only write does not: `settings` is one table holding everything, so the theme
  rows are compared rather than trusted. Only placed widgets are poked, so one Olda never puts on
  the home screen costs nothing.
- **The widgets cost the app's start-up nothing.** `TasksApplication.onCreate` runs on every
  process start, a widget's broadcast included, so the sound player is no longer built there — it
  would have spent eleven `SoundPool.load` calls before the widget's own work began. The app being
  opened pre-warms it instead.

## Roadmap

| Phase | Contents | Done when | Rough effort |
| --- | --- | --- | --- |
| 0 · Setup and look | Tools, empty app on the phone, GitHub; pick the look | Opens on the phone; look chosen | 1 weekend |
| 1 · Core app, no sync | Groups, lists, headings, Today, Upcoming, Inbox; add, edit, complete, search | Used daily beside TickTick for a week | 2–3 weekends |
| 2 · Czech and English quick-add | Parser, live highlighting, 100+ phrase test suite | Nearly all real captures parse correctly | 1–2 weekends |
| 3 · Reminders and repeats | Notifications with Done/Snooze; recurring tasks; hide recurring | A week with no missed reminder | 1 weekend |
| 4 · Google Tasks sync | Cloud project, sign-in, import, two-way sync, time in notes | A week, nothing lost or duplicated; tasks in Calendar | 2–4 weekends · **built 29 Nov as 0.4; Cloud project and first sync 2 Dec, released as 0.8; the week still to run** |
| 4b · Share with Do-day | Tasks and the Inbox shared with Do-day; Inbox goals (every week or month, N times, with a length) | Do-day shows today's tasks, and a task ticked in either app is done in both | **this app's side is built and checked on the phone 12 Dec** — `SHARE_INBOX` is granted to both `cz.olda.doday` and `cz.olda.doday.debug` and is really enforced (a query from `adb shell`, uid 2000, is refused by name), and `InboxProviderReadTest` · `InboxProviderWriteTest` · `InboxNotifierTest` are 38 green. **The cross-app test itself is still unobserved**: nothing of his was due later that evening, so Do-day had no task of his to show, and a tick would have had to be done on a real task of his |
| 5 · Focus timer and time tracking | Pomodoro and stopwatch, sessions per task and list, stats | A week of focus time tracked in the app | 1–2 weekends |
| 6 · Switch and polish | ~~TickTick import~~, backups, widget, quick-add from anywhere, sound, customisable swipe actions | TickTick uninstalled | **everything built; the TickTick import dropped 12 Dec on Olda's call** — his tasks came into the app through Google sync instead (277 of them, the 31 undone ones included), so an importer had nothing left to carry · gestures on a task row built 4 Dec, released as 0.12; the pill settled in 0.13 |
| 7 · Long-term planning | Yearly goals and big projects, local only; tasks link to them | Scope set once Phase 6 is in use | later |
| 8 · Windows app | Shared Kotlin Multiplatform module, desktop screens, browser sign-in, sync while open, Windows notifications | The same tasks on the PC as on the phone for a week | 3–5 weekends |

## Later: sharing with Do-day

Decided on 24 November: the Inbox lives in this app, and Do-day (`oldrichfrydrych-ux/calendar`, spec in its `docs/design.md`) reads it. Phase 4b builds the sharing.

- **What Do-day sees:** tasks with a date (title, date, time, length, list colour, done), Inbox items without a date, and Inbox goals.
- **Inbox goals:** a new kind of Inbox item that should happen every week or every month a number of times, with a length, such as "Běh, 2× týdně, 45 min". Google Tasks sees it as an ordinary undated task with a line in its notes. Do-day counts progress from the events it plans for it.
- **How:** a content provider in this app, protected by a signature permission, so only apps signed with Olda's key can read it. Both apps use the debug key on Olda's PC and must share one release key later.
- **Writing back:** ticking a task in Do-day marks it done here, through the same provider.
- **Until then:** Do-day works against its own stand-in, so neither app waits for the other.

## Later: long-term planning

Phase 7 adds a space for yearly goals and big projects that stays on the phone and never syncs to Google Tasks. Two small choices are made now so Phase 1 needs no rework; everything else waits until the prototype has been in daily use.

- **What it holds:** goals (for example yearly) and big projects with milestones. Everyday tasks can belong to a goal or project.
- **Storage:** only in the app's own database, covered by the same backup as tags and priorities.
- **Decided now:** every task has an optional goal or project link from the first database version, and the navigation leaves room for the module (inside Lists). The fifth tab went to Focus on 9 December 2026, so inside Lists is where the module stays.
- **Decided later:** its screens, timeline and milestone views, periodic reviews, and how goals break down into tasks.

## Later: Windows app

Phase 8 brings the app to Windows with Kotlin Multiplatform and Compose Multiplatform (Windows 10 and 11). Windows' own way of running Android apps ended in March 2025, so this is the route.

- **Shared:** the database, the parser, Google Tasks sync and most screens and theme.
- **Windows-only:** signing in to Google through the browser, syncing on a timer while the app is open (WorkManager is Android-only), Windows notifications, and a layout that uses a wide window.
- **Decided now:** the core stays free of Android-only APIs from Phase 1 on (see Stack), so Phase 8 is mostly a move plus new screens, not a rewrite.
- **Decided later:** window layout, keyboard shortcuts, whether the companion calendar comes to Windows too.

## Answers and builder's calls

- **Sync account:** Olda's personal Google account.
- **Languages:** tasks are typed in a mix of Czech and English.
- **Computer:** has at least 8 GB of RAM.
- Open: name of the app (not urgent).
- Open: how long-term planning relates to Seiza (Olda's planned project-planning app): replace it, link to it, or keep them separate (before Phase 7).

**Left to the builder:** library choices (HTTP client, dependency injection), the exact database schema, the background sync interval, and colour values once the Phase 0 look is chosen.
