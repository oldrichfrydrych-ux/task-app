# Sharing the Inbox with the task app — design

4 December 2026. The contract for the content provider that the task app
(`oldrichfrydrych-ux/task-app`, its Phase 4b) offers and Do-day reads and writes. One document,
two repositories: each side builds its half from this and from nothing else.

This is Do-day's Phase 6 and the task app's Phase 4b. They are the same piece of work seen from
two sides.

A fresh engineer read the first draft of this and asked nine questions. Olda answered two of
them; the rest are settled below and listed under **Calls made for you** at the end, so he can
check those while reading rather than hunting for them.

## Why now

The task app's Phase 4 — its own Google Tasks sync — shipped as 0.8 on 2 December, and Olda has
been running it since. Phase 4b, the sharing, is the next one there and has not been started:
the provider does not exist yet, and `TaskEntity.goalId` is a column whose own comment says
"reserved for a later phase; nothing writes this yet".

Do-day has been waiting behind `InboxSource` since 29 November, running on `LocalInbox`, which
keeps items and goals as JSON in its own DataStore. Nothing in Do-day's screens depends on where
the Inbox lives, which was the point.

## Intent

One Inbox, not two. Olda types a someday item or a standing goal once, in whichever app he has
open, and both know about it. His dated tasks appear next to his events, so Do-day's free time
and Plán stop lying to him about hours he has already promised. And a task ticked in either app
is done in both before he can look at the other one.

## Goals

- Do-day **reads** dated tasks, Inbox items (undated, not goals) and goals.
- Do-day **writes** a task's done flag; Inbox items — creating and deleting them; and goals —
  creating, changing and deleting them. Olda's call, 4 December, for goals; items follow because
  five live writes already exist in `ui/shell/DoDayApp.kt` and taking them away would amputate
  quick-add's capture, the Inbox's delete, Plán's drag-into-a-gap and its undo.
- A change either way is visible in the other app **within a second**, which is Olda's own
  acceptance for this phase.
- Dated tasks draw as **tickable capsules in Agenda and in Den**, in their list's colour, beside
  events. Olda's call, 4 December.
- **A task linked to a goal counts toward that goal's progress**, exactly as a calendar event
  does. Olda's call, 4 December. Without it a goal he works through tasks reads as behind in his
  Cíle rows, in Plán's strip and in the Cíle widget, and the suggester keeps hunting slots for a
  goal he is already keeping — the two-truths anti-goal arriving by a side road.
- Do-day's screens do not change shape. `InboxSource` gains a second implementation; the first
  one stays for tests.

## Non-goals

- Lists, groups, headings, tags, priorities, recurrence and subtasks. Do-day shows a task's list
  **colour and name** and nothing else of the list; everything else is the task app's business.
- Do-day creating, editing or deleting **tasks**. The `+` in Do-day makes events. Ticking is the
  one thing it does to a task, because ticking is what you do to a task you are looking at.
  Inbox items are not tasks and Do-day does write those.
- Do-day talking to Google Tasks. The task app is the only app on the phone that syncs, and it
  stays that way: Do-day has no `INTERNET` permission and this does not give it one.
- A link store between events and Inbox items. `docs/design.md` → Data proposed one; in practice
  goal progress counts any event whose title contains the goal's title, and there is no such
  store in `data/`. This contract does not add one.

## Anti-goals

Things that would make this a failure even if every query worked.

- **Two truths about one goal.** Why the mirroring approach below was dropped, and why `goal_id`
  is in the contract.
- **A stale or missing task on screen.** If Do-day shows a task as open after it was ticked
  elsewhere, or silently drops one, the shared Inbox is worse than two separate ones, because now
  he does not know which to believe.
- **Do-day unusable without the task app.** It must fall back to a calendar that works, not to a
  crash or a blank screen with no explanation.
- **A widget that throws.** Same rule as the rest of the home screen: a provider that throws
  takes the card off the wallpaper until the phone is rebooted.
- **Any of this reaching a third app.** The signature permission is the whole defence.

## Constraints

- **One signing key for both apps.** Olda's call, 4 December, and it reverses what `docs/signing.md`
  prescribed: that document asks for one keystore holding **two** keys, `doday` and `taskapp`,
  "so that if one ever has to be replaced the other is not dragged along". A `signature`
  permission is granted only to an app carrying the *same* signing certificate, so with two keys
  this contract would never be permitted in any release build — it would work on the debug pair
  and nowhere else. `signing.md` is rewritten to one key as part of this phase. The alternative
  Olda turned down was keeping two keys and having the provider check the caller's certificate
  itself with `hasSigningCertificate()`; it works from API 28, but it moves the boundary out of
  the platform and into our own code, and makes each app carry the other's certificate hash.
  `android:knownCerts` is not a way out: it is API 31+ and minSdk here is 29.
- minSdk 29 on both sides. `ContentResolver`, `ContentObserver` and `ContentProvider` are all
  platform, so **no new library on either side** and nothing to ask Olda about.
- Do-day's core stays ready for Windows: no `android.*` in domain logic. The provider client is
  one Android-only file behind `InboxSource`, exactly as `CalendarRepository` sits behind
  `EventSource`.
- Code identifiers in English; every new line Olda reads goes in `res/values/strings.xml` in
  Czech.

## Approaches

Three ways were on the table. The mechanism itself was settled on 24 November in the task app's
design; what 4 December added was the choice inside it.

**1 · Provider in the task app, read directly, `ContentObserver` for change — chosen.** One
truth, which lives where the data lives. A query starts the task app's process if it is not
running, so "within a second" needs nothing clever: the observer fires on the write. Costs a
process hop per read, which is cheap for the windows this contract lets us ask for.

**2 · Mirror into Do-day's own store, provider only to resync — rejected.** It would survive the
task app being uninstalled or force-stopped, and reads would be local. But it makes two copies of
every goal and then needs a rule for which wins when both changed, and that rule is exactly the
thing nobody wants to own. Olda chose against it on 4 December.

**3 · Both apps talk to Google Tasks — rejected.** A cloud round-trip cannot meet "within a
second". Do-day would need `INTERNET`, a Google sign-in and a Google API client, all three of
which `CLAUDE.md` says must be asked for. And goals have no representation in Google Tasks at
all, so the Inbox's most interesting half would still need another channel.

## The contract

### Authority and permission

- **Permission** `cz.olda.tasks.permission.SHARE_INBOX`, `protectionLevel="signature"`.
  **Both apps declare the identical `<permission>` element**, byte for byte, and both declare
  `<uses-permission>` for it. A signature permission that does not exist when Do-day is installed
  is not granted, and without this Olda would have to install the task app first and Do-day
  second, every time. Two declarations that disagree fail the install, so they are copy-paste
  identical and a comment in each manifest says why.
- **Provider** `exported="true"`, `permission=` the above, `grantUriPermissions="false"`. One
  permission for read and write: the only app that can hold it is one signed with Olda's key, and
  that is the trust boundary.
- **Authority** is `<task app applicationId>.provider`, so it is **not a literal on either
  side**: the provider's manifest entry uses `${applicationId}.provider` and Do-day keeps a build
  constant. **Corrected on 4 December, while Phase 4b was being built:** the first draft of this
  line said the task app's debug build is `cz.olda.tasks.debug` and had Do-day's debug build dial
  `cz.olda.tasks.debug.provider`. The task app has no `applicationIdSuffix` — its debug build *is*
  `cz.olda.tasks`, and that one app is where Olda's real tasks are — so a debug Do-day was dialling
  an authority nothing was behind, and the resolver answered null however right every address was.
  **Both builds of Do-day dial `cz.olda.tasks.provider`.** The alternative, giving the task app a
  `.debug` suffix, would rename the package those tasks live in: a second, empty app on the phone
  and his tasks stranded in the old one.
- **`<queries>`** in Do-day's manifest names `cz.olda.tasks` **and** `cz.olda.tasks.debug`.
  Without the package being named there, package visibility on API 30 and up makes the resolver
  answer null however right the authority constant is. Both ids, because a suffixed task app build
  is a thing that may yet exist, and naming a package that is not installed costs nothing.

### URIs

| URI | Holds | Read | Write |
| --- | --- | --- | --- |
| `…/tasks` | tasks with a date | yes | no |
| `…/tasks/#` | one task | yes | `update`, `done` only |
| `…/items` | Inbox items: no date, not a goal | yes | `insert` |
| `…/items/#` | one item | yes | `delete` |
| `…/goals` | standing goals | yes | `insert` |
| `…/goals/#` | one goal | yes | `update`, `delete` |
| `…/version` | one row, one `version` Int | yes | no |

`…/tasks` and `…/items` honour `selection`, `selectionArgs` and `sortOrder`, and `…/tasks` also
takes the query parameters `from` and `to` — inclusive local epoch days. Do-day asks for the
window it is drawing and nothing more: without this, every Agenda scroll and every widget render
would drag every dated task ever written across a process hop. Omitting both parameters means
every dated task, which is what a backup would want and no screen does. A bound that is present
but not a number is refused with `IllegalArgumentException` (corrected on 4 December: it was
treated as absent, which made `?from=abc&to=20800` a window over every task Olda has, silently);
a window the wrong way round answers nothing, because `BETWEEN` holds nothing.

### Columns, tasks

Named after `TaskEntity`'s own fields so the mapping is one to one and nobody has to guess a unit.

| Column | Type | Meaning |
| --- | --- | --- |
| `_id` | Long | `TaskEntity.id` |
| `title` | String | |
| `due_date` | Long | **local epoch day, never an instant** — `TaskEntity.dueDate`'s own words |
| `due_minute` | Int or null | minutes since local midnight; null means a day but no time |
| `duration_minutes` | Int or null | null means no length, and then it costs no free time |
| `done` | Int | 0 or 1 |
| `goal_id` | Long or null | the goal this task counts toward, or null |
| `list_color` | String or null | `ListEntity.colorHex` as `#RRGGBB`; null when the task is on no list |
| `list_name` | String or null | for the capsule's accessibility line, not drawn |
| `updated_at` | Long | epoch millis, the task app's own `updatedAt` |

`…/tasks` answers rows with a `due_date` and `deletedAt` null, inside the asked-for window. A
task on no list arrives with a null colour and Do-day draws it in its own neutral — **never
dropped from the answer**, because a task missing from Do-day is the stale-task anti-goal wearing
a different hat.

### Columns, items

| Column | Type | Meaning |
| --- | --- | --- |
| `_id` | Long | |
| `title` | String | |
| `duration_minutes` | Int or null | Do-day's `InboxItem.lengthMinutes`; null arrives as 0 |
| `wished_for_date` | Long or null | local epoch day, the day his line mentioned |
| `wished_for_minute` | Int or null | minutes since local midnight |
| `updated_at` | Long | |

`wished_for_*` is Do-day's `InboxItem.wishedFor` split in two, for the same reason the task app
splits a due date: a wish is a local day and a local minute, not an instant.

### Columns, goals

| Column | Type | Meaning |
| --- | --- | --- |
| `_id` | Long | |
| `title` | String | what Do-day matches event titles against |
| `length_minutes` | Int | |
| `times_per_period` | Int | |
| `period` | String | `WEEK` or `MONTH`, the names of Do-day's `GoalPeriod` |
| `updated_at` | Long | |

Do-day's `Goal.id` is a `String` and the provider's ids are `Long`. The provider's id is
authoritative and Do-day carries it as its decimal string, so nothing in Do-day's screens or in
the Cíle widget has to change.

### How tasks reach free time, the gaps and the goals

Every rule in Do-day today takes `List<EventInstance>`: `freeMinutesOn` (Den's header, the Inbox
week bars, the Dnes widget's free figure), `planGaps` (Plán) and `gaps`/`slots`/`ghostsFor` (the
suggester). Tasks reach them as adapted `EventInstance`s rather than by growing a second
parameter on six pure functions, and these rules decide what an adapted task looks like:

- **Done tasks cost nothing** and are adapted away entirely. A finished task is not a promise.
- **A task with a duration and a `due_minute`** is an ordinary busy block: it costs its minutes
  and it blocks that part of the day.
- **A task with a duration but no `due_minute`** has no position, so it costs its minutes off the
  day's free total but blocks no particular slot. Otherwise Plán would offer him an hour he has
  already spoken for, which is the whole point of the Intent.
- **A task with no duration** costs nothing and blocks nothing; it still draws, and still ticks.
- Tasks **do** shrink Plán's gaps even though they are drawn only in Agenda and Den. A timeline
  that shows a gap which is not a gap is the lie this phase exists to stop.
- **Goal progress** counts a task whose `goal_id` matches, in the current week or month, on top
  of the events counted by title. An adapted task must not *also* be counted by title, or a task
  named like its goal counts twice — so `ui/inbox/GoalProgress.kt` counts tasks by `goal_id` and
  events by title, and never the same row under both rules.

### Change notification

The task app calls `notifyChange` on `…/tasks`, `…/items` or `…/goals` whenever a row of that
kind is written — **including writes that arrive from its own Google Tasks sync**, which is the
case that makes a change on the laptop reach Do-day.

Do-day registers one `ContentObserver` per kind with `notifyForDescendants = true` and refreshes
that flow. The widgets watch the same URIs: `widget/WidgetWatch.kt` already holds a
`JobScheduler` content trigger on `content://com.android.calendar`, and these are three more
trigger URIs on the same job, so the cards stay current without a second mechanism.

### Writing back

- **Tick**: `update(…/tasks/<id>, ContentValues("done" to 0 or 1))`. The task app owns everything
  that follows — `completedAt`, `updatedAt`, the Google Tasks push, the recurrence roll if the
  task repeats — and Do-day sends nothing but `done`.
- **Items**: `insert(…/items, …)` returns the new row's URI; `delete(…/items/<id>)`.
- **Goals**: `insert(…/goals, …)` returns the new row's URI, whose last segment is the id;
  `update(…/goals/<id>, …)`; `delete(…/goals/<id>)`.
- Anything else is refused. An unwritable column or a write to a read-only URI throws
  `UnsupportedOperationException`, and Do-day never sends one: a refusal of that kind is a bug in
  Do-day, not a case to draw on screen. A refusal from a *legitimately older* provider is a
  different thing — see Versioning.

### When the task app is not there

Four cases, and Do-day survives all of them with a calendar that still works.

1. **Not installed.** The resolver answers null. Do-day shows no tasks, no items and no goals,
   and says so in one Czech line on the Inbox screen.
2. **Installed, permission not granted.** A `SecurityException`. In practice this means one app
   is a CI build and the other a local one, so they carry different signatures. Its own Czech
   line, because the cure is different: reinstall one of them from the same source.
3. **A query throws for any other reason.** Treated as case 1 for that refresh only, keeping the
   last good data rather than blanking a screen he is reading.
4. **A provider older than the contract Do-day was built against** — see below.

Widgets get the same cases and never throw, which `widget/` already has the shape for: the loader
answers null and each card draws a card that explains itself.

### Versioning

`…/version` answers one Int, and the first one is **1**. Do-day reads it once per process.

The task app may well land tasks before goals, so Do-day **gates the goal URIs on the version**
rather than finding out by exception: below the version that introduced goals it behaves as if it
had no goals at all, and the goal sheet says so in Czech instead of opening onto something that
cannot be saved. A refusal from a provider whose version is older than Do-day's is case 3 — keep
what we have, draw no blank — and never a crash. A version *newer* than Do-day knows means it
reads the columns it understands and ignores the rest.

### Moving the goals he already has

Do-day's goals live in its own DataStore today, and he has typed real ones. On the first run after
the switch, once and never again:

1. the provider answers, the version offers goals, Do-day's local goals are not empty, and the
   move flag is unset;
2. insert each local goal through the provider;
3. set the flag — and **leave the local copy where it is**, untouched.

That kept copy is a **safety copy, not a live fallback**: `ProviderInbox` never reads through to
it, because reading through is approach 2 by the back door — a goal edited while the task app was
missing would be the second truth this design refuses. So when the task app is gone, the Inbox
screen and the Cíle widget show no goals and say why, and the kept copy exists only so that a
mistake in this one step is recoverable by hand rather than by retyping.

**One ordering trap.** `docs/signing.md` §4 warns that the first build with the real key cannot
install over the debug-signed one, so Do-day has to be uninstalled once — and that wipes its own
storage, which is where these goals are. §4 lists only the four settings and does not mention
them; it is corrected as part of this phase. The move therefore cannot rescue goals across that
uninstall: the re-key happens first, Olda retypes his handful of goals once on the debug-free
side, and the move exists for the switch to the provider, which comes after.

## What is left to the builder

- **Nobody yet writes `tasks.goal_id`, so goal progress has nothing to count.** The column is
  exported, the goals table exists, and Goal progress above says a task whose `goal_id` matches
  counts toward its goal — but neither app has a way to set it. The contract's writable item
  columns do not include it (deliberately: a captured line is not yet work toward anything), and
  the task app has no screen for linking a task to a goal. So until something does, every goal's
  progress is zero out of N. Assigned to no one by this contract; it needs its own decision —
  does Olda link a task to a goal in the task app, or does Do-day do it when it plans an item
  into a gap? — and whichever it is, it is a later phase's. Recorded on 4 December, after the
  provider shipped.
- **The task app:** a goals table and its DAO, which do not exist — `TaskEntity.goalId` is the
  only trace of them. How a goal looks to Google Tasks is the task app's own decision (its design
  proposes an undated task with a line in its notes) and is invisible through this contract.
- **Do-day:** `ProviderInbox : InboxSource`, a dated-task source that adapts tasks for Agenda and
  Den and for the rules above, the `ContentObserver` wiring, the Czech fallback lines, and the
  three provider URIs added to `WidgetWatch`.
- **Do-day's look for a task capsule** — tickable, in the list's colour, told apart from an event
  at a glance. That is Do-day's own design question and not this contract's; it needs its own
  short design before Phase 6's plan.

## Calls made for you

Settled here rather than asked, because a sensible builder would settle them the same way. Worth
a glance while reading.

1. `…/items` is read **and** write. The first draft had it read-only, which would have amputated
   five live writes.
2. `…/tasks` takes `from`/`to` and honours `selection`/`sortOrder`, so no screen pulls a year of
   tasks across a process hop.
3. Both apps declare the permission identically, so install order stops mattering.
4. `<queries>` names both ids. (The authority itself is `cz.olda.tasks.provider` in both builds —
   see the correction under Authority and permission.)
5. The first contract version is 1, and Do-day gates the goal URIs on the version instead of
   learning by exception.
6. The kept local goals are a safety copy, not a live fallback.
7. A task on no list arrives with a null colour rather than being dropped; the hex is `#RRGGBB`.
8. Done tasks cost no free time; a task with a length but no time costs minutes without blocking
   a slot; tasks shrink Plán's gaps though they are drawn only in Agenda and Den.
9. Tasks are adapted into `EventInstance` rather than threading a second list through six pure
   functions — and are counted toward goals by `goal_id` only, never also by title.

## Still open, and Olda's

- Which calendar planned Inbox items go into: a new "Plán" calendar in Google, or an existing
  one. Already open in `docs/design.md`.
- Whether the task app gets a door back into Do-day. The door is one-way today, and the other
  side is its own repository and its own change.
- The release key both apps now share. Until it exists, this works on his PC's debug key and
  nowhere else.
