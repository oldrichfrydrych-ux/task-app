# Phase 4 · Google Tasks sync — Design

Nov 29, 2026 · for Olda's task app
Spec this serves: `docs/design.md`, the Phase 4 roadmap row and the sections "Constraints" and
"Google Tasks sync"
Phases 1 to 3 shipped and are in daily use with 31 real tasks on the phone; the database is at
version 3, with 192 unit and 382 device tests green.

## Intent and why

This is the phase the app exists for.

`docs/design.md` opens by saying why Google Tasks is underneath at all: "its own app is barebones;
its only value is living in the Google ecosystem and working with Calendar. Here it is the sync
layer, not the app." Three phases in, that sync layer is not there. The app is a beautiful island.
Olda's 31 tasks live on one phone, in one SQLite file, with no second copy anywhere — which is why
every device-test run in this project is preceded by a manual `adb` backup, and why losing the
phone would lose the tasks.

So Phase 4 buys three things at once:

1. **Tasks on the computer.** Until the Windows app arrives in Phase 8, Google's own Tasks panel in
   Gmail and Calendar is the desktop version of this app — `docs/design.md` says so explicitly under
   Non-goals. Today that panel is empty.
2. **Tasks in Calendar.** A dated task showing up in Google Calendar beside the meetings is the one
   feature TickTick gave him that this app cannot yet match.
3. **A second copy.** Not a backup in the proper sense — tags, priorities, groups and headings never
   leave the phone, and `docs/design.md` notes a file backup is still needed for those — but after
   this phase, a dead phone no longer means 31 lost tasks.

The schema has been waiting for it since Phase 1. `TaskEntity.googleId` and `updatedAt`,
`ListEntity.googleListId`, and soft deletes on both, were all written in the first database version
with a comment saying "reserved for the Google Tasks sync phase". Nothing has ever written them.

**Done when:** his tasks appear in Google Calendar and in Gmail's Tasks panel; a week passes with
nothing lost and nothing duplicated; a task ticked in Gmail is done on the phone and a task ticked
on the phone is done in Gmail; and the JVM tests for the sync logic pass.

## Goals

- **Two-way, properly.** Olda confirmed on 29 November that he will tick tasks off and add them in
  Gmail's panel during the workday, not merely look at them. So pulling is first-class: a tick, an
  edit, a new task or a deletion made on the computer reaches the phone.
- **The phone stays the source of truth.** Google holds five fields; the phone holds everything.
  Where they disagree about one of those five, the newer change wins; where Google has no opinion
  (tags, priority, groups, headings, duration, the repeat rule), the phone is simply right.
- **The time of day survives the trip.** Google discards it, so it rides in the notes as `⏰ 15:30`
  — and because that line is *also* readable, editing it on the computer moves the time on the
  phone. That is the only way to set a due time from a desktop before Phase 8.
- **Nothing lost, nothing duplicated.** `docs/design.md` names "sync loses or duplicates tasks" as
  an anti-goal of the whole project. This phase is where that is won or lost.
- **The sync logic runs on the PC in tests.** Everything that could lose or duplicate a task is pure
  Kotlin with no network and no Android, tested the way the Phase 2 parser was: a large JUnit suite
  that runs in seconds.
- **Ready for Windows.** Phase 8 moves `data/` to a shared Kotlin Multiplatform module. The HTTP
  client chosen here compiles for Windows too, so Phase 8 inherits the networking instead of
  rewriting it.

## Non-goals

- **Syncing anything Google cannot hold.** Groups, headings, tags, priority, duration, the goal or
  project link, the repeat rule, the snooze time and the sort order stay on the phone. This is not
  a limitation to work around; it is the design.
- **Syncing the order of tasks.** Google has a `position` field and so do we, and reconciling two
  orderings is a rabbit hole with no payoff: the phone orders by time of day and then position, and
  Gmail's panel orders by its own rules regardless. The order of tasks inside a Google list is
  whatever Google makes of it.
- **A second Google account, or sharing.** One account, Olda's personal one, confirmed in
  `docs/design.md`.
- **Google's own recurring tasks.** Phase 3 creates the next occurrence locally, so Google only ever
  sees an ordinary new task. The API does not expose recurrence anyway.
- **Push notifications from Google.** The Tasks API has none. The app polls.
- **A file backup of the local-only fields.** Named in `docs/design.md` and belongs to Phase 6.
- **Purging old tombstones.** A soft-deleted task stays soft-deleted locally forever in this phase;
  it is also the undo record. Housekeeping belongs with the Phase 6 backup work.
- **A Play Store release, or Google verification.** The app is installed from Android Studio. The
  consent screen will say the app is unverified, and that is correct — see Constraints.

## Anti-goals

It has failed, even if it technically works, if:

- **A task exists twice.** One task becoming two is worse than sync not working at all, because it
  is quiet and it compounds: both copies then sync happily forever.
- **A tick in Gmail does nothing.** A panel where his ticks silently do not count is worse than no
  panel.
- **A local-only field is collateral damage.** Google winning a conflict must never clear a tag, a
  priority, a heading or a repeat rule, because Google has never heard of them.
- **A repeat stops repeating because the tick came from Google.** Ticking a repeating task in Gmail
  must create its next occurrence on the phone, exactly as ticking it on screen does.
- **A sync bug can only be found on the phone.** If the interesting cases need a device run, an
  `adb` backup and his Google account, they will not get tested.
- **He has to sign in again every week.** The whole reason the Cloud project goes to "In production".

## Constraints

- **What Google Tasks holds**, confirmed against Google's own REST reference on 29 November:
  `title` (max 1024 chars), `notes` (max 8192), `status` (`needsAction` or `completed`), `due`,
  `completed`, `deleted`, and `parent` for one level of subtasks. Nothing else.
- **`due` is a date, with no time, ever.** Google's reference is blunt about it: "Only date
  information is recorded; the time portion of the timestamp is discarded when setting this field.
  It isn't possible to read or write the time that a task is scheduled for using the API." It is
  returned as an RFC 3339 timestamp at `00:00:00.000Z`, which must be read as a **plain local date
  and never as an instant** — reading it as an instant shifts the day by one in a positive time
  zone, and Prague is always positive.
- **`parent` and `position` are output-only.** A subtask cannot be created in one call: it is
  `insert` into the list, then `POST .../move?parent=<id>`. So a parent must reach Google before its
  children can be attached to it.
- **There is no sync token.** Unlike the Calendar API, Tasks has nothing like it. Incremental reads
  use `updatedMin`, and the app keeps its own high-water mark per list.
- **`hidden` is not `deleted`.** A completed task that Google "clears" from a list gets
  `hidden: true`, and `tasks.list` omits hidden tasks by default. Deleted tasks get `deleted: true`
  and are omitted by default too. So every read passes `showCompleted=true&showHidden=true&
  showDeleted=true`, and the two flags mean completely different things: `hidden` means *completed
  and tidied away*, `deleted` means *gone*. Treating them alike would delete his completed history.
- **`tasks.update` is a PUT and `tasks.patch` is a true partial update.** Google's reference marks
  patch as supporting patch semantics. Every write in this phase uses `PATCH`, so a field this app
  does not know about cannot be wiped by an update that omits it.
- **Volume is a non-issue.** The documented ceilings are 20,000 non-hidden tasks per list and
  100,000 in total. He has 31.
- **Google sign-in needs a Google Cloud project**, and while that project is in "Testing" status
  [authorizations expire seven days after consent](https://support.google.com/cloud/answer/15549945).
  It goes to "In production" (unverified).
- **"In production" does not remove the warning screen.** The `tasks` scope is sensitive, and an
  unverified app asking for a sensitive scope shows "Google hasn't verified this app" at consent.
  He clicks through *Advanced → Go to (unsafe)* once. This was checked on 29 November because the
  spec's wording could be read as promising otherwise; it is cosmetic and expected, and the
  hundred-user cap on unverified apps is irrelevant to an app with one user.
- **This is the first phase with `INTERNET`.** `CLAUDE.md` forbade it before Phase 4 and the
  manifest's comment says so.
- **`data/` must stay free of `android.*` and of the word `Context`.** `DataLayerIsPlatformFreeTest`
  enforces it on every unit-test run, so the whole sync engine is written under that rule and the
  Ktor engine is constructed outside it and injected.
- **There is no destructive-migration fallback and there must never be one.** Version 3 is what is
  on his phone with his 31 tasks. `MigrationTest` runs 3 → 4 against the committed version 3 schema
  before it is allowed near them.
- **`connectedDebugAndroidTest` uninstalls the app and takes his tasks with it.** Back up first,
  with `adb exec-out`, never `adb shell cat`. The phone must also be awake and not in his hands.

## Permissions

One new permission, and only one:

- **`android.permission.INTERNET`** — normal, granted at install, no dialog and no refusal path.

Nothing else. In particular: no `GET_ACCOUNTS` (Google's authorization client needs none), no
`ACCESS_NETWORK_STATE` (WorkManager's network constraint does not require the app to hold it), and
no account-picker permission. The notification permission Phase 3 asked for is reused by nothing
here — a sync failure does not post a notification.

## Approaches

Olda picked B on 29 November.

| Approach | What you get | Trade-off | Verdict |
| --- | --- | --- | --- |
| A. Google's own Android libraries (`play-services-auth` + the generated `google-api-services-tasks` client) | The least code to write today; typed task objects for free | `GoogleAccountCredential` takes a `Context`, which puts Android in the middle of the sync logic and breaks the Phase 8 promise that this code moves to Windows unchanged. The `google-api-client` stack is large and largely retired, and needs desugaring and packaging excludes on Android | Rejected |
| **B. Ktor for HTTP, Google's authorization client for sign-in** | Ktor compiles for Android *and* Windows, so Phase 8 inherits the networking. Sign-in is about thirty lines and stores no secret. The plumbing we do not write cannot be wrong | Six new artifacts, the longest addition to `libs.versions.toml` this project has made. Sign-in is Android-only — but `docs/design.md` already says Windows signs in through the browser, so that was always going to differ | **Picked** |
| C. No HTTP library: hand-written calls over `HttpURLConnection` | Three new artifacts instead of six, and nothing to go stale | About 120 lines of retries, 401 refresh, paging and error handling that I write and he owns, sitting exactly where "nothing lost or duplicated" is decided | Rejected by Olda, reasonably close |

His reason for B over C, in the conversation: Phase 8, and preferring tested plumbing to hand-rolled
plumbing. C was a real contender against the project's anti-goal about the codebase growing past
what he and an assistant can follow.

### New dependencies

Six artifacts and one Gradle plugin, all pinned in `gradle/libs.versions.toml` as this project
does everything:

- `io.ktor:ktor-client-core` — the multiplatform client.
- `io.ktor:ktor-client-okhttp` — its engine on Android. Built in `platform/` and injected, so
  `data/` never names it. The engine is the one piece Phase 8 swaps.
- `io.ktor:ktor-client-content-negotiation` and `io.ktor:ktor-serialization-kotlinx-json` — JSON
  in and out.
- `org.jetbrains.kotlinx:kotlinx-serialization-json` — already half-present: its version is pinned
  in `libs.versions.toml` today because `room-testing` and `lifecycle` disagreed about it.
- `com.google.android.gms:play-services-auth` — `AuthorizationClient` only.
- The `org.jetbrains.kotlin.plugin.serialization` Gradle plugin, which `@Serializable` needs.

`androidx.work:work-runtime-ktx` is a seventh, but WorkManager is named in `docs/design.md`'s Stack
section, so it is not a new choice — only a new line in the build file.

The four Ktor artifacts come in through **`io.ktor:ktor-bom`**, the way this project already takes
Compose and kotlinx-serialization, so their versions move together and only one of them appears in
`libs.versions.toml`. The current line is 3.6.x; the exact version is pinned at implementation time
against what Gradle actually resolves, rather than guessed here.

## How it works

### The shape of it

```
data/sync/                  pure Kotlin · no android.* · no Context · tested on the PC
  GoogleTasksApi.kt           the nine calls we need, as an interface
  KtorGoogleTasksApi.kt       that interface over Ktor; takes an HttpClient, builds none
  GoogleDtos.kt               @Serializable mirrors of Google's Task and TaskList
  TokenSource.kt              fun interface: suspend fun bearer(): String?
  NotesWithTime.kt            the  ⏰ HH:MM  line: written in, read back out
  TaskMapper.kt               local row  <->  Google task, both directions
  SyncShadow.kt               the agreed state: written, read, compared field by field
  SyncEngine.kt               pull, push, resolve; the one place a task could be lost
  SyncOutcome.kt              what one run did, for Settings to show

platform/                   Android only
  GoogleAuth.kt               AuthorizationClient -> TokenSource
  HttpClientFactory.kt        the Ktor OkHttp engine, built once
  SyncWorker.kt               WorkManager: on open, ~1 min after an edit, hourly
  SyncScheduling.kt           enqueues the three kinds of run

ui/settings/                the Google section: account, Sign in / out, last synced, last error
```

The division is the point. `SyncEngine` and `TaskMapper` hold every decision that could lose or
duplicate a task, and neither touches the network or Android: the engine talks to a
`GoogleTasksApi` interface, which a `FakeGoogleTasksApi` implements in memory for the tests. So the
interesting cases — a conflict, a deletion racing an edit, a tick on a repeat arriving from Google —
are JVM tests that run in seconds on the PC, not device tests needing his phone, his Google account
and a database backup.

### Signing in

`AuthorizationClient.authorize()` with one scope, `https://www.googleapis.com/auth/tasks`. It
returns either an access token straight away, or a resolution intent to launch — the consent screen,
shown once. Afterwards the same call returns a fresh token without showing anything, as long as he
has not revoked the grant.

That means **the app stores no refresh token and no client secret**. Google Play services holds the
grant; the app holds a short-lived token in memory and asks for another when it expires. There is
nothing in the app to leak and nothing to encrypt, which is a large part of why this route was
chosen over a hand-rolled OAuth flow.

`TokenSource` is a one-function interface in `data/sync/` so the engine never knows any of this
happened. In tests it is `{ "test-token" }`.

**On a 401** the cached token is dropped and one fresh one is requested; if that needs consent, the
run stops and Settings says "Sign in again". No retry loop around a dead grant.

### What he has to do himself, in order

This is his first time in Google Cloud, so these are exact. Steps 1 to 7 are done once, before
Task 1 of the plan can finish.

1. Open <https://console.cloud.google.com> and sign in with his **personal** Google account — the
   one whose tasks these are.
2. Top left, next to the Google Cloud logo, click the project picker → **New project**. Name it
   `Tasks`. Leave "Location" as "No organisation". Click **Create**, and wait for the notification
   that says it is ready, then pick it in the project picker.
3. **APIs & Services → Library**. Search `Google Tasks API`, open it, click **Enable**.
4. **APIs & Services → OAuth consent screen**. Choose **External**, click **Create**. Fill in: App
   name `Tasks`, User support email — his own address, Developer contact information — the same
   address. Save and continue.
5. On the **Scopes** step, click **Add or remove scopes**, filter for `tasks`, tick
   `https://www.googleapis.com/auth/tasks` (the one described as "Create, edit, organise and delete
   all your tasks" — *not* `tasks.readonly`). Update, then Save and continue through to the end.
6. Back on the OAuth consent screen's main page, under **Publishing status**, click
   **Publish app** and confirm. The status must read **In production**. This is the step that stops
   the sign-in expiring every seven days. It will *not* remove the "Google hasn't verified this app"
   screen, and that is fine.
7. **APIs & Services → Credentials → Create credentials → OAuth client ID**. Application type
   **Android**. Name `Tasks on the phone`. Package name `cz.olda.tasks`. Signing certificate
   fingerprint: the SHA-1 printed by running, in the project folder,
   `gradlew.bat signingReport` — take the SHA1 line under `Variant: debug`. Click **Create**.
   (The release build is signed with the same debug keystore, as `app/build.gradle.kts` explains,
   so one fingerprint covers both.)

Then, on the phone, once the app is installed: **Settings → Google → Sign in**, pick his account,
and on the warning screen tap **Advanced → Go to Tasks (unsafe)**, then **Allow**.

**Whether a client ID string also has to go into the app is verified in Task 1, not assumed.**
With an Android OAuth client, Play services is expected to match the app by package name and
signing fingerprint, with no identifier in the code. If it turns out one is needed, it goes into
`local.properties` and reaches the code through `BuildConfig` — `local.properties` is already
gitignored, and `CLAUDE.md` forbids committing API keys.

### What maps to what

| On the phone | In Google | Notes |
| --- | --- | --- |
| `title` | `title` | Truncated to 1024 chars on the way up; never truncated locally |
| `notes` | `notes` | With the `⏰ HH:MM` line added or removed — see below |
| `dueDate` (epoch day) | `due` | A plain local date both ways. Never an instant |
| `dueMinute` | — | Lives in the notes line. Google has nowhere to put it |
| `done` | `status` | `completed` / `needsAction` |
| `completedAt` | `completed` | Informational; the phone's value wins |
| `parentTaskId` | `parent` | Output-only in Google: `insert` then `move` |
| `deletedAt` | `deleted` | A soft delete here is a real delete there |
| `listId` | the task list | Each list is a Google task list |
| Inbox | `@default` | The Inbox adopts Google's own default list on the first sync |
| `priority`, tags, `headingId`, `durationMinutes`, `goalId`, `recurrence`, `snoozedUntil`, `position` | — | Never leave the phone |

### The time of day, in the notes

Google's notes field is the only place a time can go, and `docs/design.md` asks for it as a line
like `⏰ 15:30` so it is visible on the desktop. Two decisions make that work in both directions:

**It goes first.** The line is the first line of the notes, then a blank line, then whatever he
actually wrote:

```
⏰ 15:30

Ptát se na tu fakturu z října.
```

First and not last, because Calendar and Gmail's panel truncate notes, and a time he cannot see is
a time that might as well not be there.

**It is read back out.** On the way down, a first line matching `⏰` followed by `H:MM` or `HH:MM` is
stripped, along with the blank line after it, and becomes `dueMinute`. So editing that line on the
computer moves the time on the phone, and deleting the line clears the time. A line that does not
parse — `⏰ 25:99`, or `⏰ tomorrow` — is left alone as ordinary notes text and `dueMinute` is not
touched, because a typo in his notes must not silently move a reminder.

**The property that matters more than any other in this phase** is that the mapping round-trips
exactly: taking a local task up and bringing it back down must produce the identical local task. If
it does not, every sync sees a difference, marks the task changed, and writes again — forever, on
every task, with his reminders moving each time. It gets its own test suite, driven by the same real
tasks from his own list that the Phase 2 parser suite uses, and the cases that actually bite are
notes that are empty, notes that already begin with a blank line, notes that themselves contain a
`⏰` line further down, a time of exactly midnight (`⏰ 0:00`, which is a real time and not a missing
one), and notes long enough that adding the line crosses 8192 characters.

### How one sync run works: the shadow

Two columns carry the state, one of them new:

- `googleId` — which Google task this row is. Already exists; nothing has written it until now.
- **`syncShadow`** (new, `TEXT`) — **the last version of this task that the phone and Google
  agreed on**, stored as exactly the JSON that was sent or received for it.

The shadow is the whole mechanism, and it is worth being precise about why it is a shadow rather
than a pair of timestamps. An earlier draft of this design tracked "changed here" as *`updatedAt`
has moved since the last sync*. That is wrong, and wrong in a way that hits an anti-goal head-on:
`TaskDao.updateEditable` bumps `updatedAt` for **priority, heading and the repeat rule** too, and
so do `setSnooze` and `followParent`. So this would happen:

> He ticks a task off in Gmail at 09:00. At 09:05 he raises its priority on the phone. The 09:06
> run sees both sides changed, finds the local change newer, applies "the newer change wins" to the
> whole task — and pushes `needsAction` back up, un-ticking it in Gmail.

A priority change silently undoing a tick is exactly "a tick in Gmail does nothing". With a shadow,
the three questions are answered by comparing values instead of clocks:

- **Changed here?** The task's five synced fields, rendered, differ from the shadow.
- **Changed there?** What Google now holds differs from the shadow.
- **Which field changed?** Whichever ones differ. A priority change moves nothing in the shadow at
  all, so it is not a change as far as sync is concerned, and the tick above simply comes down.

**Resolution is per field, not per task.** For each of the five, local-only change → local wins;
remote-only change → Google wins; **both changed → the newer change wins**, which is the rule
`docs/design.md` asks for, now applied where it belongs. Per field and not whole-task because the
common collision is not two people editing one title: it is him retitling a task on the phone while
ticking it off in Gmail, and whole-task resolution throws one of those away for no reason.

The clocks are compared only in that last case, so a few seconds of skew between the phone and
Google can at worst pick the wrong side of a genuine same-field conflict. It can no longer cause a
storm of phantom edits, which is the failure that actually matters.

The shadow also disposes of two problems for free:

- **Truncation can never come back down.** A title over Google's 1024 characters is pushed
  truncated, and the shadow holds the truncated value — so the next pull sees Google matching the
  shadow, concludes nothing changed there, and leaves his full local title alone.
- **"Never synced" needs no flag.** A null shadow means this row has never been agreed on, which is
  true of all 31 of his tasks before the first run.

A run, per list:

1. **Make sure the lists line up.** A local list with no `googleListId` gets a Google task list
   created and the id stored; the Inbox resolves `@default` and stores **the real id that comes
   back**, not the alias, so the default list never looks like a list this app has not seen. A
   Google list this app has never seen becomes a new local list, taking the next preset colour and
   no group.
2. **Pull.** `tasks.list` with `updatedMin` set to the stored high-water mark minus one minute, and
   `showCompleted=true&showHidden=true&showDeleted=true`. Paged at 100. The minute of overlap is
   there to cover ordering races at the boundary, and it is only safe because **applying the same
   change twice must be harmless** — see the warning about completions below.
3. **Apply what came down**, task by task:
   - Unknown `googleId` and not deleted → a new local task in that list, with `titleNormalised` and
     `notesNormalised` written from the incoming text, so search keeps working on pulled tasks.
   - Known → field by field against the shadow, as above. A field Google wins is written locally;
     everything Google has never heard of is untouched, so a tag, a priority, a heading or a repeat
     rule cannot be collateral damage.
   - `deleted: true` → soft-deleted locally, so his undo still works and nothing vanishes for good.
   - `hidden: true` → nothing. It means completed and tidied away, which `status` already told us.
   - `parent` is resolved in a second pass over the batch, after every task in it exists, so a
     subtask that arrived before its parent still finds it.
4. **Push.** Rows whose five fields differ from their shadow: created (`insert`, then `move` if it
   is a subtask), patched (`PATCH`, never `PUT`), moved, or deleted. Parents before children,
   always.
5. **Record.** Each reconciled row's shadow is replaced with the state both sides now hold. The
   list's high-water mark becomes the largest `updated` actually seen. A run that fails part-way
   leaves the rows it did finish with fresh shadows and the rest untouched, so the next run picks up
   where it stopped rather than starting over.

### The first run

The first sync is a special case only in that no row has a shadow yet, so step 3 finds one unknown
Google task — Olda confirmed on 29 November that there is exactly one and he wants it kept — and
step 4 pushes 31 tasks up. **There is deliberately no title-matching to spot a task that exists on
both sides.** With one task it would buy nothing, and a rule that quietly merges two look-alike
tasks is a worse bug than the duplicate it prevents.

**It runs without asking, and there is no preview screen.** Olda chose that on 29 November against
the alternative of showing him the planned actions first. The reasoning that decided it: on the
first run the only thing coming *down* is a single task, so a mapping bug makes a mess in Google
Tasks — which he can clear out in Gmail — and not on the phone. The risk is bounded, and a screen
seen once was not worth the hour.

What protects the phone instead is not optional: **the database is copied off the phone before the
first run**, with `adb exec-out` as the project does before every device-test suite, and the copy's
size is checked. A rehearsal against a throwaway Google account was considered and dropped, because
the engine would push his 31 real tasks into the scratch account regardless, so the only thing it
would protect is the Google account that currently holds one task.

### Completions, repeats, and the two ways they duplicate

A completion arriving from Google goes through **`TaskRepository.setDone`**, the one door Phase 3
built, so a repeat ticked in Gmail creates its next occurrence on the phone. That new occurrence has
no `googleId` and is pushed up in step 4 of the same run.

That sentence hides two ways to end up with the same task twice, and both are closed by one new
column, **`rolledFromTaskId: Long?`** on `tasks`: the occurrence records which completion created
it.

- **Applying a completion twice.** The one-minute pull overlap means a completion can arrive in two
  consecutive runs. `TaskDao.markDone` is a no-op when the task is already done — but
  `completeAndCreateNext` inserts the successor *unconditionally*, so the second application would
  insert a second occurrence. With the column, the roll is skipped when an occurrence already
  records this completion. **This is the single most likely way this phase breaks the top
  anti-goal**, because the overlap exists on every single run.
- **Un-ticking in Gmail.** Phase 3 takes back the occurrence a tick created, but it finds it through
  `lastRoll`, a plain in-memory field on `TaskRepository` — and the `SyncWorker` process will not
  have it. So un-ticking in Gmail would reopen the task and leave its successor standing: two open
  copies, both repeating forever. With the column, the successor is found and removed whatever
  process is running, by exactly the hard delete Phase 3 already wrote.

As a side effect this also fixes a latent Phase 3 bug — a tick, a process restart, then an untick on
screen leaves the same duplicate today — which is a reason to be confident the column is the right
shape rather than a sync-only patch.

### Moving a task between lists

A task's `listId` changes locally in two ordinary ways: the list picker on task detail, and
`ListDao.deleteAndMoveTasksToInbox`, which moves every task of a deleted list to the Inbox. A
`PATCH` cannot move a task between Google lists.

Google's `move` method takes a **`destinationTasklist`** parameter for exactly this, so a move is
one call and **the task keeps its `googleId`**. That matters in both directions:

- **Phone → Google:** `POST .../move?destinationTasklist=<id>`, then patch anything else that
  changed. Deleting a local list therefore moves each of its tasks to `@default` first, then deletes
  the Google list — not a single list delete.
- **Google → phone:** a task he drags to another list in Gmail's panel comes back with the same
  `googleId` in a different list, so it is matched as the same task and its tags, priority, heading
  and repeat rule are untouched. The alternative — delete plus re-insert — would have minted a new
  id and stripped every local-only field, and is not used anywhere in this phase.

Google's reference notes that recurrent tasks cannot be moved between lists. That is Google's own
notion of recurrence, which this app never creates, so it does not bite.

### Restoring a task whose delete has already been pushed

`deletedAt` is both the soft delete and the undo record.

**Corrected on 29 November, after the whole-branch review.** This section originally said restoring
should clear `googleId` and the shadow. That is the wrong way round, because pushing a deletion
already clears both the moment Google is told. So:

- A soft-deleted row that **still has** a `googleId` is one whose deletion has **not** been pushed.
  Google still has that task, so restoring **keeps** the id — clearing it would orphan the task in
  Google while the next push inserted a second copy.
- Once the deletion **has** been pushed there is no id left, so the restored task is simply inserted
  afresh. Nothing special is needed.

The pull rule falls out of the same fact rather than needing to be written: a deletion this app
pushed cannot come back round and undo a restore, because the row no longer has an id for the pull
to match it against. A `deleted: true` arriving for a task that is live here therefore means Google
deleted it, and is obeyed.

### Signing out, and the wrong account

Nothing in the app ties a `googleId` to an account, and the account picker is a row of similar-looking
rows the first time through. Tapping the wrong one would push his 31 tasks into the wrong account
while every patch against the stored ids failed, and signing back into the right one would push them
again: duplicates on both sides, quietly.

So the signed-in address is stored in `settings`, and:

- **Signing in with a different address than the stored one resets all sync state first** — every
  `googleId`, `googleListId` and shadow cleared, every high-water mark dropped — so the new account
  starts from a clean push rather than from another account's ids. It gets its own DAO call and its
  own test, because it is a bulk write that must either happen completely or not at all.
- **Signing out keeps the state.** He stays able to sign back into the same account and resume,
  rather than re-uploading 31 tasks because of a stray tap. Sync simply does nothing while signed
  out.

### What gives way at Google's limits

- **A title over 1024 characters** is pushed truncated. The shadow holds the truncated value, so it
  never comes back down over his full one.
- **Notes plus the `⏰` line over 8192 characters:** the `⏰` line wins and his notes text is cut to
  fit. The line is nine characters and is the only way to set a due time from a desktop before
  Phase 8; losing it to make room for the tail of a very long note would be the wrong trade. Again
  the shadow keeps the cut from propagating back to the phone.

Neither case is reachable with a real task. They are specified because the mapper must not throw,
and because the round-trip suite cannot be written without knowing what the answer is.

### Lists, and the one place this is deliberately asymmetric

A list created, renamed or deleted on the phone does the same to its Google task list. A list
created in Google becomes a local list.

**A Google task list that disappears does not take the local list with it.** The local list keeps
its tasks, its `googleListId` is cleared, and the next push creates the list in Google again. That
is asymmetric on purpose: a list vanishing on the Google side — by accident, by a stray tap in
Gmail's panel, or because Google decided something — must not be able to delete a group of his
tasks. The cost is that lists can only be deleted from the phone, and that is the right way round
for an app whose phone is the source of truth.

The Inbox is never deleted on either side; Phase 1 already forbids it locally, and `@default`
cannot be deleted in Google.

### When it runs

Four triggers, exactly as `docs/design.md` asks:

- **When the app opens** — a one-off run enqueued from `MainActivity`.
- **About a minute after an edit** — a one-off run with a 60-second initial delay, enqueued on every
  write and replacing the one already queued, so a burst of typing produces one sync a minute after
  he stops rather than one per keystroke. The trigger is a `Flow` over the tables, the same shape
  Phase 3's `ReminderSync` uses to keep the alarm in step with the data. Phase 3's hard-won lesson
  applies here too: re-arming on every keystroke is what made its reminders late.
- **Periodically** — an hourly `PeriodicWorkRequest`, constrained to a connected network. The
  interval is explicitly left to the builder by `docs/design.md`; an hour is the starting value and
  easy to change.
- **On pull-to-refresh** — on Today, Upcoming, Inbox and a list's screen, with Material 3's
  `PullToRefreshBox`, which spins until the run finishes and is the only trigger that shows him
  anything.

A run while signed out does nothing at all, quietly. A run that fails returns WorkManager's
`retry()` and backs off; it never posts a notification. Failures surface in Settings and nowhere
else, because a sync that failed and will retry in a minute is not news.

**Expect the hourly run to be unreliable on this phone, and do not build on it.** Phase 3 measured
ColorOS deferring this app's alarms hard — `window=+2m23s` warm, `+1h` once closed, recorded in
`docs/design.md` under Reminders — and WorkManager is throttled by the same machinery, more so with
the app closed. So the load-bearing triggers are **app-open and pull-to-refresh**, which are the two
he will actually be present for, with the edit-debounced run catching the common case of a change
made and then the phone put down. The plan carries a step that measures whether the hourly run fires
overnight at all; "it mostly does not, and app-open plus pull-to-refresh cover it" is an acceptable
answer, and a useful thing to know rather than discover. What it must not do is make the week-long
"nothing lost" check meaningless, which it would if the only thing keeping the two sides level were
a background run that never happens.

### What Settings shows

A Google section above the existing colour section:

```
Google

  Signed in as oldrich.frydrych@gmail.com          [ Sign out ]
  Last synced at 09:42
  31 tasks in 4 lists

  ⚠ Couldn't reach Google. Trying again.           (only when the last run failed)
```

Signed out, it is one line and a **Sign in** button. The account's address comes from the
authorization result, not from a contacts permission.

### What changes in the database

Version 3 → 4, additive, the same pattern as 1 → 2 and 2 → 3:

- `tasks`: `syncShadow TEXT DEFAULT NULL` — the last state both sides agreed on.
- `tasks`: `rolledFromTaskId INTEGER DEFAULT NULL` — which completion created this occurrence.
- `lists`: `syncShadow TEXT DEFAULT NULL` — the same, for a list's title.

Three columns, and all three are load-bearing: the first is how a change is detected at all, the
second is how a repeat avoids being duplicated twice over, and the third is how a list rename is
told apart from a list this app has not seen.

Every existing row comes out with all three null, which reads as "never synced" — exactly right for
his 31 tasks on the first run. `MigrationTest` gets a case that writes a real task at version 3
(with a date, a time and a repeat rule, as the Phase 3 case does) and reads it back at version 4
unchanged, and the exported `app/schemas/.../4.json` is committed.

The high-water marks need no migration: the `settings` table from Phase 3 already stores strings,
so `SettingsRepository` gains `observeString` / `getString` / `setString` beside its boolean pair.
Three kinds of key live there — `sync.mark.<googleListId>` for a list's high-water mark,
`sync.account` for the signed-in address that guards against the wrong account, and
`sync.lastRunAt` and `sync.lastError` for what Settings shows.

### Strings

Every user-facing string goes in `res/values/strings.xml`, which has 131 of them today. The new ones
are the Settings section, its buttons and states, and the pull-to-refresh error. The interface is
English; there is no `values-cs`.

## What is left to the builder

- The exact versions of all six new artifacts, pinned against what Gradle resolves.
- The Ktor engine (`okhttp` is the assumption) and its timeouts, retry count and backoff.
- The hourly interval, which `docs/design.md` leaves open in so many words.
- The internal shape of `SyncEngine`: how many files, what the pull and push passes are called, how
  the batch is held between the two passes.
- Whether the one unknown Google task is reported to Olda in Settings after the first run, or simply
  appears in his Inbox.
- The wording of every string.
- Whether `KtorGoogleTasksApi` keeps one `HttpClient` for the process or one per run.
- How the Settings section is laid out within the existing screen's spacing.
- The exact shape of the shadow's JSON. It is read only by this app and compared only against
  itself, so it needs no stability guarantees; the obvious choice is the Google DTO the mapper
  already produces, serialised.
- R8 keep rules for `kotlinx.serialization`, which the release build will need.
- Whether `syncShadow` on `lists` is really needed or a plain `title` copy would do.

## The decisions Olda made (29 Nov)

1. **There is one old task in Google Tasks, and he wants it kept.** So the first sync adopts it
   rather than clearing the Google side, and no title-matching is built.
2. **Genuinely two-way, not a push with a safety net.** He will tick tasks off and add them in
   Gmail's panel, so pulling is first-class — which is what makes the `⏰` line readable rather than
   merely writable, makes a tick in Gmail create a repeat's next occurrence, and makes deletions
   come down.
3. **Route B: Ktor for HTTP, Google's authorization client for sign-in.** Over the leaner
   hand-written route, for Phase 8 and because untested plumbing is where "nothing lost" goes wrong.
4. **The first sync just runs**, with no screen showing what it is about to do, because the phone is
   not what is at risk on that run and the database is backed up beforehand anyway.

## Deliberately left out, cheap to add later

- Syncing the order of tasks within a list.
- A second Google account.
- Purging tombstones once Google has confirmed a delete.
- Title-matching on the first sync, for whoever runs this against a Google account that is not empty.
- A manual "sync now" button in Settings; pull-to-refresh covers it.
- Telling him *which* fields a conflict resolved in Google's favour.
- A screen that previews what a sync would do. The engine computes its actions before applying any
  of them, so showing them is cheap to add later if a sync ever misbehaves and a diagnostic is
  wanted.
- Reading Google's `assignmentInfo`, which marks a task created from Gmail or a Google Doc.
- Reading Google's `links` (a task created from a Gmail message carries a link back to it), which
  would be a nice touch on task detail and is output-only, so it costs nothing to ignore for now.
