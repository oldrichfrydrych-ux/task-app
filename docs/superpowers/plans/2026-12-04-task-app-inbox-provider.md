# The task app's Inbox provider — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The task app offers the content provider Do-day already reads and writes — dated tasks, Inbox items, standing goals and a version row — behind one signature permission.

**Architecture:** A new `goals` table and DAO beside the existing ones, two new nullable columns on `tasks` for the wish Do-day sends with a captured line, a pure SQL builder in `data/share/` that turns a contract request into one statement over the existing schema, and one Android-only `ContentProvider` in `platform/` that runs it and routes writes through `TaskRepository` so a tick from Do-day behaves exactly like a tick on screen. Change notification hangs off Room's own invalidation tracker, so a write from the Google Tasks sync reaches Do-day the same way a write from a screen does.

**Tech Stack:** Kotlin, Room (schema version 5 → 6), `ContentProvider`/`UriMatcher`/`ContentResolver` — all platform. **No new library and no new Android permission** (the one new permission is the app's own, declared rather than requested).

**Spec:** `docs/superpowers/specs/2026-12-04-inbox-sharing-design.md` — Olda approved it on 4 December. Do-day's half of it shipped the same day (`fa38550..19ede69`).

**Which repository:** every task but Task 6 is in **`oldrichfrydrych-ux/task-app`**. Task 6 is one line and one test in **this** repository (`oldrichfrydrych-ux/calendar`).

## Global Constraints

- Package `cz.olda.tasks`, minSdk 29, one `app` module. Kotlin, Compose, Gradle Kotlin DSL.
- **`data/` and the parser stay free of `android.*` imports and of `Context`** — the task app's CLAUDE.md, and `DataLayerIsPlatformFreeTest` holds the line. Everything Android-only goes in `platform/`.
- **Never `fallbackToDestructiveMigration`.** Olda's real tasks live only on his phone; every migration is additive, and `MigrationTest` runs it against the committed previous schema before it is allowed near them.
- Code identifiers in English; user-facing text only in `res/values/strings.xml`. This phase adds no user-facing text to the task app.
- Permission `cz.olda.tasks.permission.SHARE_INBOX`, `protectionLevel="signature"`. **The `<permission>` element is copy-pasted byte for byte from Do-day's manifest**, never retyped: two declarations that disagree fail the install.
- Provider `exported="true"`, `android:permission=` the above, `grantUriPermissions="false"`, authority `${applicationId}.provider`.
- Contract version 1 — and version 1 **includes goals**, because this phase ships them together. Do-day's `InboxContract.GOALS_FROM_VERSION` is already 1.
- Test first, every task: write the failing test, run it, implement, run it again. Commands on Windows use `gradlew.bat`.
- Commit at the end of each task with a clear message, then push.

## Review Focus

Five things the spec implies that no task's happy path exercises, most likely to bite first. Each has a test in the task that owns the code.

1. **A projection naming a column the contract has never heard of.** Do-day asks for what it understands; a newer Do-day against this provider would ask for more. An unknown name reaching SQLite throws across the binder, and the exception lands inside a flow Do-day collects — the one thing the spec says must never happen. Unknown names are dropped before the statement is built. (Tasks 2 and 3.)
2. **The first query arrives before the task app has ever run.** The query is what starts its process, and `ContentProvider.onCreate` runs *before* `Application.onCreate`. So `onCreate` must touch no database and need no notifier; everything is resolved lazily on the first call. (Task 3.)
3. **`from`/`to` that are not numbers, or the wrong way round.** They arrive as text in a URI. Junk is treated as absent, which the spec already defines (every dated task); a reversed window answers nothing. Neither throws. (Task 3.)
4. **An `update(…/tasks/#)` carrying anything besides `done`.** Refused with `UnsupportedOperationException` **and nothing written** — a half-applied write to a task is worse than a refusal, because Olda would never learn which half landed. (Task 4.)
5. **A goal insert missing a column, or a `period` nobody knows.** `period` is `WEEK` or `MONTH` and Do-day parses it back by name; a third value stored here would throw on Do-day's side later, far from the cause. Refused before any row exists. (Task 4.)

## Before Task 1

The task app's repository has neither this plan nor its spec, and the spec is the authority both halves are built from.

- [ ] Copy `docs/superpowers/specs/2026-12-04-inbox-sharing-design.md` and this file into the task app repository at the same two paths, and commit them there: `docs: the contract Do-day and this app share`.

---

### Task 1: The goals table, and a wish on an Inbox item

The data layer gains everything the contract needs it to hold. Goals are a table of their own; an Inbox item is an ordinary undated task in the Inbox list, plus the two columns that remember the day Olda's captured line mentioned.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/entity/GoalEntity.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/dao/GoalDao.kt`
- Modify: `app/src/main/java/cz/olda/tasks/data/entity/TaskEntity.kt` (two columns)
- Modify: `app/src/main/java/cz/olda/tasks/data/AppDatabase.kt` (`SCHEMA_VERSION` 5 → 6, the entity, `goalDao()`)
- Modify: `app/src/main/java/cz/olda/tasks/data/Migrations.kt` (`MIGRATION_5_6`)
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt` (`addMigrations(…, MIGRATION_5_6)`)
- Modify: `app/src/main/java/cz/olda/tasks/data/TaskRepository.kt` (`add` gains two parameters)
- Generated and committed: `app/schemas/cz.olda.tasks.data.AppDatabase/6.json`
- Test: `app/src/androidTest/java/cz/olda/tasks/data/GoalDaoTest.kt` (new)
- Test: `app/src/androidTest/java/cz/olda/tasks/data/MigrationTest.kt` (one more case)

**Interfaces:**
- Produces:
  - `GoalEntity(id: Long = 0, title: String, lengthMinutes: Int, timesPerPeriod: Int, period: String, deletedAt: Long? = null, updatedAt: Long = 0)`, `@Entity(tableName = "goals")`, `@PrimaryKey(autoGenerate = true)` on `id`.
  - `GoalDao`: `suspend fun allLive(): List<GoalEntity>`, `suspend fun goal(id: Long): GoalEntity?`, `suspend fun insert(goal: GoalEntity): Long`, `suspend fun edit(id: Long, title: String, lengthMinutes: Int, timesPerPeriod: Int, period: String, now: Long): Int`, `suspend fun markDeleted(id: Long, now: Long): Int`. Every read filters `deletedAt IS NULL`; `edit` and `markDeleted` are guarded on it too and return the number of rows they touched.
  - `TaskEntity.wishedForDate: Long?` (local epoch day) and `TaskEntity.wishedForMinute: Int?` (minutes since local midnight), both `= null`.
  - `TaskRepository.add(…, wishedForDate: LocalDate? = null, wishedForMinute: Int? = null)` — appended after `notes`, both defaulted, so no existing caller changes.
  - `AppDatabase.goalDao(): GoalDao`, `AppDatabase.SCHEMA_VERSION = 6`.

- [ ] **Step 1: Write the failing tests**

In `GoalDaoTest` (an in-memory `AppDatabase`, the pattern `TagRepositoryTest` already uses):

```kotlin
@Test fun aGoalComesBackWithEverythingItWasGiven()        // insert, then allLive(): title, lengthMinutes, timesPerPeriod, period, updatedAt
@Test fun aDeletedGoalIsGoneFromTheLiveList()             // markDeleted → allLive() empty, goal(id) null
@Test fun editingAGoalThatIsDeletedChangesNothing()       // markDeleted then edit → 0
@Test fun markingAGoalDeletedTwiceTouchesOneRowThenNone() // 1, then 0
```

In `MigrationTest`, the case that stands between this migration and Olda's real tasks — version 5 is what is on his phone:

```kotlin
@Test fun aTaskWrittenAtVersionFiveSurvivesWithNoWishAndNoGoals()
```

Write a task at version 5 with a duration, a goal link and a repeat (the shape the four cases above it use), run `runMigrationsAndValidate(DB, 6, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)`, then assert: every column it had is unchanged, `wishedForDate` and `wishedForMinute` are null, and `SELECT COUNT(*) FROM goals` is 0.

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.GoalDaoTest,cz.olda.tasks.data.MigrationTest`
Expected: FAIL — `GoalDao` does not exist, `MIGRATION_5_6` does not exist.

- [ ] **Step 3: Write the entity, the DAO and the two columns, and bump the schema**

`GoalEntity` and `GoalDao` as the Interfaces block gives them. `TaskEntity`'s two columns carry a KDoc line saying they are Do-day's wish for an Inbox item — a day his line mentioned, not a commitment — and that nothing in the task app acts on them yet. `AppDatabase` goes to version 6 with `GoalEntity::class` and `goalDao()`.

- [ ] **Step 4: Build once so Room exports the new schema**

Run: `gradlew.bat assembleDebug`
Expected: BUILD SUCCESSFUL, and `app/schemas/cz.olda.tasks.data.AppDatabase/6.json` now exists.

- [ ] **Step 5: Write `MIGRATION_5_6`**

Two `ALTER TABLE tasks ADD COLUMN` statements for the wish, and the `CREATE TABLE` for `goals` **copied verbatim from the `createSql` of the goals entity in the freshly exported `6.json`**, with `${TABLE_NAME}` filled in — the rule `MIGRATION_2_3`'s own comment records, because Room validates the schema it opens column by column and a hand-written variant fails. Register it in `AppContainer`.

- [ ] **Step 6: Run the tests and watch them pass**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.data.GoalDaoTest,cz.olda.tasks.data.MigrationTest`
Expected: PASS, all cases.

- [ ] **Step 7: Commit**

```bash
git add app/src/main app/src/androidTest app/schemas
git commit -m "feat: a table for standing goals, and a wish on an Inbox item"
```

---

### Task 2: The SQL the provider answers with

Pure Kotlin, no Android, unit-tested on the JVM: the whole read half of the contract as statements over the existing schema. Splitting it out is what makes the awkward parts — the window, the projection filter, a caller's own selection — testable in milliseconds instead of on a phone.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/data/share/InboxContract.kt`
- Create: `app/src/main/java/cz/olda/tasks/data/share/InboxQuery.kt`
- Test: `app/src/test/java/cz/olda/tasks/data/share/InboxQueryTest.kt`

**Interfaces:**
- Produces:
  - `object InboxContract` — the strings, identical to Do-day's copy and taken from the spec's column tables: `PERMISSION = "cz.olda.tasks.permission.SHARE_INBOX"`, `VERSION = 1`, `AUTHORITY_SUFFIX = ".provider"`; paths `PATH_TASKS = "tasks"`, `PATH_ITEMS = "items"`, `PATH_GOALS = "goals"`, `PATH_VERSION = "version"`; parameters `PARAM_FROM = "from"`, `PARAM_TO = "to"`; and the columns `COL_ID = "_id"`, `COL_TITLE`, `COL_DUE_DATE = "due_date"`, `COL_DUE_MINUTE`, `COL_DURATION_MINUTES`, `COL_DONE`, `COL_GOAL_ID`, `COL_LIST_COLOR = "list_color"`, `COL_LIST_NAME`, `COL_WISHED_FOR_DATE`, `COL_WISHED_FOR_MINUTE`, `COL_LENGTH_MINUTES`, `COL_TIMES_PER_PERIOD`, `COL_PERIOD`, `COL_UPDATED_AT`, `COL_VERSION`. No `Uri` building here — that is `android.net`, and it would put the whole file out of bounds for `data/`.
  - `data class InboxSql(val sql: String, val args: List<Any?>)`
  - `object InboxQuery` with `TASK_COLUMNS`, `ITEM_COLUMNS`, `GOAL_COLUMNS` (`List<String>`, contract order) and three builders:
    - `fun tasks(projection: List<String>?, from: Long?, to: Long?, rowId: Long?, selection: String?, selectionArgs: List<String>?, sortOrder: String?): InboxSql`
    - `fun items(projection: List<String>?, rowId: Long?, selection: String?, selectionArgs: List<String>?, sortOrder: String?): InboxSql`
    - `fun goals(projection: List<String>?, rowId: Long?, sortOrder: String?): InboxSql`

The shape each builder produces, which the tests below pin:

- Tasks select from `tasks LEFT JOIN lists ON lists.id = tasks.listId` — a **left** join, so a task whose list row has gone still arrives with a null colour rather than being dropped, which the spec calls the stale-task anti-goal wearing a different hat. Base clause `tasks.deletedAt IS NULL AND tasks.dueDate IS NOT NULL`. Done tasks are **not** filtered out: the `done` column is what Do-day draws a ticked capsule from.
- Items select from the same join, clause `tasks.deletedAt IS NULL AND tasks.done = 0 AND tasks.dueDate IS NULL AND tasks.parentTaskId IS NULL AND lists.isInbox = 1`.
- Goals select from `goals`, clause `goals.deletedAt IS NULL`.
- Columns are aliased to their contract names (`tasks.id AS _id`, `tasks.dueDate AS due_date`, `lists.colorHex AS list_color`, …).
- A projection is **filtered against the kind's column list** and anything else dropped; a projection that leaves nothing behaves as a null one and selects every column.
- Default order for tasks and items is the one the task app's own day queries use: `tasks.dueDate, tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id`. Goals default to `goals.id`. A caller's `sortOrder` replaces the default.
- A caller's `selection` is appended bracketed (`AND (…)`) and its arguments come after the window's.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun everyContractColumnIsSelectedWhenNothingIsAsked()
@Test fun aColumnOutsideTheContractIsNeverSentToSqlite()   // ["title", "nonsense"] → sql has title, has no "nonsense"
@Test fun aProjectionOfNothingButUnknownsFallsBackToEveryColumn()
@Test fun aWindowBecomesTwoBoundArguments()                // from=10, to=20 → args == listOf(10L, 20L)
@Test fun anOpenEndedWindowBindsOnlyTheEndItHas()          // from only → ">= ?"; to only → "<= ?"
@Test fun noWindowBindsNothing()
@Test fun aRowIdBecomesABoundArgumentOfItsOwn()
@Test fun theDefaultOrderIsTheOneTheTaskAppsOwnDayQueriesUse()
@Test fun aCallersOrderReplacesTheDefault()
@Test fun aCallersSelectionIsBracketedAndItsArgumentsComeLast()
@Test fun aTaskKeepsItsRowWhenItsListIsGone()              // the join is a LEFT JOIN
@Test fun itemsAreTheUndatedOpenTopLevelTasksOfTheInboxList()
@Test fun tasksAreNotFilteredByDone()
@Test fun goalsLeaveOutTheOnesMarkedDeleted()
```

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.data.share.InboxQueryTest"`
Expected: FAIL — unresolved reference `InboxQuery`.

- [ ] **Step 3: Write `InboxContract` and `InboxQuery`**

- [ ] **Step 4: Run them and watch them pass, and the whole JVM suite with them**

Run: `gradlew.bat testDebugUnitTest`
Expected: PASS — including `DataLayerIsPlatformFreeTest`, which is the test that says these two files were allowed in `data/` at all.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/data/share app/src/test/java/cz/olda/tasks/data/share
git commit -m "feat: the contract's read half as plain SQL"
```

---

### Task 3: The provider, reading

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/platform/InboxProvider.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/build.gradle.kts` (`versionCode` 17, `versionName` "0.17", with the house comment saying what this build is)
- Test: `app/src/androidTest/java/cz/olda/tasks/platform/InboxProviderReadTest.kt`

**Interfaces:**
- Consumes: `InboxContract`, `InboxQuery`, `InboxSql` (Task 2); `AppDatabase`, `GoalDao`, `TaskRepository` (Task 1).
- Produces:
  - `class InboxProvider : ContentProvider()` with `onCreate`, `getType` (null — Do-day never asks) and `query`.
  - `companion object`: `fun authority(context: Context): String = context.packageName + InboxContract.AUTHORITY_SUFFIX`, and the test seam `@VisibleForTesting var testParts: Parts?` with a private `parts()` that resolves it, where `class Parts(val database: AppDatabase, val tasks: TaskRepository, val clock: Clock)`. With `testParts` null, `parts()` resolves them once, lazily, from `(context.applicationContext as TasksApplication).container`.
  - Task 4 and Task 5 write through the same `Parts`.

How it reads: `parts().database.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql, args.toTypedArray()))`, then `setNotificationUri(context.contentResolver, uri)` on the cursor before returning it. A real SQLite cursor rather than a copy into a `MatrixCursor`, so a window of tasks does not cross the process boundary as one allocation. `…/version` is the exception: one `MatrixCursor` holding `InboxContract.VERSION`. An address the matcher does not know answers null.

**`onCreate` returns `true` and touches nothing** — Review Focus 2: it runs before `Application.onCreate`, so the container may not exist yet, and the query that started the process is what builds it.

The manifest gains the permission pair copy-pasted from Do-day's manifest, comment included, and inside `<application>`:

```xml
<provider
    android:name=".platform.InboxProvider"
    android:authorities="${applicationId}.provider"
    android:exported="true"
    android:grantUriPermissions="false"
    android:permission="cz.olda.tasks.permission.SHARE_INBOX" />
```

- [ ] **Step 1: Write the failing tests**

`InboxProviderReadTest` builds an in-memory `AppDatabase` with `.addCallback(AppDatabase.seedInbox("Inbox"))`, hands it to `InboxProvider.testParts` in `@Before`, clears it and closes the database in `@After`, and goes through `context.contentResolver` at `content://cz.olda.tasks.provider/…`. The provider is declared in the app's own manifest, so it lives in the process instrumentation runs in and the seam is visible to it — unlike a provider declared in a test APK, which Android hosts in a second process where statics a test has set do not exist.

```kotlin
@Test fun theVersionRowSaysOne()
@Test fun aDatedTaskArrivesWithItsListColourAndName()
@Test fun aTaskWhoseListIsGoneStillArrivesWithNoColour()
@Test fun aDoneTaskStillArrivesWithDoneSetToOne()
@Test fun theWindowLeavesOutATaskOutsideIt()
@Test fun aJunkWindowIsTreatedAsNoWindow()                 // ?from=zitra → every dated task
@Test fun aReversedWindowAnswersNothing()                  // from=20, to=10 → empty, no throw
@Test fun anUndatedInboxTaskIsAnItemAndADatedOneIsNot()
@Test fun aTaskOfAnotherListIsNotAnItem()
@Test fun aProjectionNamingAColumnTheContractHasNeverHeardOfDoesNotThrow()
@Test fun goalsComeBackInTheContractsOwnColumns()
@Test fun oneRowCanBeAskedForByItsOwnAddress()             // …/items/<id>
@Test fun anAddressTheContractDoesNotHaveAnswersNull()
@Test fun onCreateTouchesNothing()                         // InboxProvider().onCreate() is true, no context attached, no throw
```

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.InboxProviderReadTest`
Expected: FAIL — `InboxProvider` does not exist.

- [ ] **Step 3: Write `InboxProvider`'s read half and declare it**

A `UriMatcher` for `tasks`, `tasks/#`, `items`, `items/#`, `goals`, `goals/#` and `version`, built lazily rather than in `onCreate`, since it needs the context's package name and `onCreate` touches nothing.

- [ ] **Step 4: Run them and watch them pass**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.InboxProviderReadTest`
Expected: PASS, all cases.

- [ ] **Step 5: Commit**

```bash
git add app/src/main app/src/androidTest app/build.gradle.kts
git commit -m "feat: Do-day can read this app's tasks, Inbox and goals"
```

---

### Task 4: The provider, writing

Five writes, and a refusal for everything else. A tick goes through `TaskRepository.setDone` — the one door every completion in the app already goes through — so the completion stamp, the repeat's next occurrence and the sync that follows all happen without the provider knowing about any of them.

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/platform/InboxProvider.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/platform/InboxProviderWriteTest.kt`

**Interfaces:**
- Consumes: `Parts` (Task 3); `TaskRepository.add`, `setDone`, `softDelete`, `getTask`; `GoalDao.insert`, `edit`, `markDeleted`; `ListDao.inboxId()`.
- Produces: `insert`, `update` and `delete` on `InboxProvider`. The provider is called on a binder thread, so each wraps its suspend call in `runBlocking`.

What each does:

- `insert(…/items, values)` — `title` required and not blank; `duration_minutes`, `wished_for_date`, `wished_for_minute` optional. Calls `tasks.add(title, listId = inboxId(), dueDate = null, dueMinute = null, priority = 4, durationMinutes = …, wishedForDate = …, wishedForMinute = …)` and returns `…/items/<new id>`.
- `insert(…/goals, values)` — `title`, `length_minutes`, `times_per_period` and `period` all required, `period` one of `WEEK`, `MONTH`. `GoalDao.insert` with `updatedAt = clock.millis()`; returns `…/goals/<new id>`.
- `update(…/tasks/#, values)` — `done` and nothing else; `tasks.setDone(id, done != 0)`; returns 1, or 0 when there is no such live task.
- `update(…/goals/#, values)` — all four goal columns; `GoalDao.edit(…)`; returns what it touched.
- `delete(…/items/#)` — `tasks.softDelete(id)` when the row is a live task, returning 1; 0 when it is already gone.
- `delete(…/goals/#)` — `GoalDao.markDeleted`, returns what it touched.
- **Anything else throws `UnsupportedOperationException`** before touching the database: a write to a read-only address, and a `ContentValues` carrying a key that is not writable for that address. A missing or unusable required value throws `IllegalArgumentException`, also before any row exists. Both are Do-day's bug, not Olda's screen to break, and Do-day's `ProviderInbox` already swallows them.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun anItemInsertedByDoDayLandsInTheInboxWithItsWish()
@Test fun anItemWithNoTitleIsRefusedAndNothingIsWritten()
@Test fun aColumnThatIsNotTheContractsIsRefused()
@Test fun deletingAnItemTakesItOutOfTheItemsAnswer()
@Test fun deletingAnItemThatIsAlreadyGoneAnswersZero()
@Test fun tickingATaskGoesThroughTheDoorEveryCompletionUses()
@Test fun untickingATaskReopensIt()
@Test fun anUpdateCarryingAnythingButDoneIsRefusedAndTheTaskIsUntouched()
@Test fun aGoalInsertedComesBackFromTheGoalsAddress()
@Test fun aGoalWithAPeriodNobodyKnowsIsRefusedAndNoRowIsWritten()
@Test fun aGoalInsertMissingAColumnIsRefused()
@Test fun updatingAndDeletingAGoalAnswerTheRowsTheyTouched()
@Test fun writingToAReadOnlyAddressIsRefused()             // insert on …/tasks, update on …/items, delete on …/goals
```

The tick test seeds a task with `recurrence = "FREQ=DAILY"` and asserts a second open task exists afterwards — the proof that the write went through the repository and not straight at the table. `RecurringCompletionTest` is the pattern.

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.InboxProviderWriteTest`
Expected: FAIL — `UnsupportedOperationException` from `ContentProvider`'s own `insert`/`update`/`delete`, or wrong counts.

- [ ] **Step 3: Write the three write methods**

- [ ] **Step 4: Run them and watch them pass**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.InboxProviderWriteTest`
Expected: PASS, all cases.

- [ ] **Step 5: Commit**

```bash
git add app/src/main app/src/androidTest
git commit -m "feat: Do-day can capture, tick and keep goals through the provider"
```

---

### Task 5: Change within a second

Olda's own acceptance for this phase. Room already knows every table that has just been written, including by the Google Tasks sync running in a worker — so the notification hangs off that rather than off a list of call sites that would have to stay complete for ever.

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/platform/InboxNotifier.kt`
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt` (`val inboxNotifier: InboxNotifier by lazy { … }`)
- Modify: `app/src/main/java/cz/olda/tasks/TasksApplication.kt` (`container.inboxNotifier.start()`, beside `reminderSync.start()`)
- Modify: `app/src/main/java/cz/olda/tasks/platform/InboxProvider.kt` (notify after its own writes)
- Test: `app/src/androidTest/java/cz/olda/tasks/platform/InboxNotifierTest.kt`

**Interfaces:**
- Consumes: `AppDatabase` (Task 1), `InboxProvider.authority` (Task 3).
- Produces: `class InboxNotifier(context: Context, database: AppDatabase)` with `fun start()`.

`start()` adds one `InvalidationTracker.Observer(arrayOf("tasks", "lists", "goals"))`. Which address each table tells:

- `tasks` → `…/tasks` **and** `…/items`, because an Inbox item is a task.
- `lists` → `…/tasks` and `…/items`: a rename or a recolour changes `list_color` and `list_name` on every row of that list.
- `goals` → `…/goals`.

`notifyChange(uri, null)` reaches observers registered with `notifyForDescendants = true`, which is how Do-day registers.

The provider **also** notifies directly after each of its own writes. The tracker's refresh is asynchronous, and the write Do-day cares about most is its own — a captured line should be on its Inbox screen on the next frame, not on the next refresh tick. A doubled notification costs nothing: the observers coalesce.

- [ ] **Step 1: Write the failing tests**

Each registers a `ContentObserver` on the resolver for one address, makes the change, and waits on a `CountDownLatch` for up to two seconds.

```kotlin
@Test fun aTickedTaskTellsTheTasksAddress()
@Test fun aRenamedListTellsTheTasksAddress()
@Test fun aNewGoalTellsTheGoalsAddress()
@Test fun anItemInsertedThroughTheProviderTellsTheItemsAddressWithoutWaitingForTheTracker()
```

The last one starts no notifier at all: it proves the provider's own direct notification, not the tracker's.

- [ ] **Step 2: Run them and watch them fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.InboxNotifierTest`
Expected: FAIL — `InboxNotifier` does not exist; the last case times out.

- [ ] **Step 3: Write `InboxNotifier`, wire it up, and notify from the provider's writes**

- [ ] **Step 4: Run them and watch them pass, then both whole suites**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.tasks.platform.InboxNotifierTest`
Expected: PASS.
Run: `gradlew.bat testDebugUnitTest` and then `gradlew.bat connectedDebugAndroidTest`
Expected: both green — this is the task that touches `TasksApplication`, so the whole device suite is the gate.

- [ ] **Step 5: Commit**

```bash
git add app/src/main app/src/androidTest
git commit -m "feat: a change here reaches Do-day within a second"
```

---

### Task 6: The authority Do-day actually dials

**In this repository (`oldrichfrydrych-ux/calendar`), not the task app.**

The spec says the task app's debug build is `cz.olda.tasks.debug`, and Do-day's debug build was written to match. The task app has no `applicationIdSuffix`: its debug build **is** `cz.olda.tasks`, and that is the app holding Olda's real tasks on his phone. So debug Do-day is dialling an authority that does not exist, and the pair would never work on the one phone it exists for.

Giving the task app a `.debug` suffix instead would rename the package his tasks live in — a second, empty app on the phone and his tasks stranded in the old one, recoverable only through a backup file and his own hands. The one line moves in Do-day.

**Files:**
- Modify: `app/build.gradle.kts` (debug `TASK_APP_ID`)
- Modify: `docs/superpowers/specs/2026-12-04-inbox-sharing-design.md` (the two places that say the debug authority carries `.debug`)
- Test: `app/src/androidTest/java/cz/olda/doday/data/InboxContractTest.kt` (one more case)

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun theDebugBuildDialsTheOnlyTaskAppOnThePhone() {
    assertEquals("cz.olda.tasks.provider", InboxContract.DEFAULT_AUTHORITY)
}
```

A device test, because `DEFAULT_AUTHORITY` is read through `BuildConfig` in the debug build — which is the build this has to be right in.

- [ ] **Step 2: Run it and watch it fail**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.doday.data.InboxContractTest`
Expected: FAIL — `expected:<cz.olda.tasks.provider> but was:<cz.olda.tasks.debug.provider>`.

- [ ] **Step 3: Point the debug build at `cz.olda.tasks`**

`buildConfigField("String", "TASK_APP_ID", "\"cz.olda.tasks\"")` in the `debug` block, with a comment saying the task app has one package name for both its build types, so a debug Do-day and a release one dial the same provider — and that `<queries>` already names both ids, so nothing there changes. Correct the spec's two sentences in the same commit.

- [ ] **Step 4: Run it and watch it pass**

Run: `gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=cz.olda.doday.data.InboxContractTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/build.gradle.kts app/src/androidTest docs/superpowers/specs
git commit -m "fix: debug Do-day dials the task app that is actually installed"
```

---

### Task 7: One key for the pair

**In the task app.** A `signature` permission is granted only to an app carrying the *same* signing certificate. The task app signs its release build with the debug keystore and says in a comment that it has no release key to protect; Do-day now reads a git-ignored `keystore.properties`, and `docs/signing.md` describes one key, alias `olda`, for both repositories. Until the task app reads the same file, the sharing works on the debug pair and nowhere else.

This is build configuration, so its gate is a build rather than a test — the key itself does not exist yet, and making it is Olda's to do: he generates it and types its password, and it never passes through a chat or any file but the git-ignored one.

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `.gitignore` (`keystore.properties`, if it is not there already)

- [ ] **Step 1: Mirror Do-day's signing block**

Copy the `keystore.properties` reader, the `require()` guards that name the missing or wrong line before anything is built, the `signingConfigs { if (hasReleaseKey) create("release") … }` and the release `signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")` from Do-day's `app/build.gradle.kts`. Remove the `localDebugKey` config it replaces, and the comment about there being no release key.

- [ ] **Step 2: Verify the fallback still builds**

Run: `gradlew.bat assembleRelease` (with no `keystore.properties` present)
Expected: BUILD SUCCESSFUL, the APK signed with the debug key — unchanged behaviour on his PC today.

- [ ] **Step 3: Verify the guard speaks**

Write a `keystore.properties` holding only `storeFile=nowhere.jks`, run `gradlew.bat assembleRelease`, then delete the file again.
Expected: the build stops with `keystore.properties has no storePassword, keyAlias, keyPassword — see docs/signing.md`.

- [ ] **Step 4: Commit**

```bash
git add app/build.gradle.kts .gitignore
git commit -m "build: the release build takes the key both apps share"
```

---

## Calls made in this plan

Settled here rather than asked, because a sensible builder would settle them the same way. Worth a glance while reading.

1. **The debug authority moves in Do-day, not in the task app** (Task 6) — the alternative renames the package Olda's real tasks live in.
2. **An Inbox item is an undated, open, top-level task of the Inbox list.** An undated task in another list is not an item: the spec's non-goals leave lists to the task app, and a shopping-list line turning up in Do-day's *Někdy* would be noise.
3. **The wish gets two columns on `tasks`** rather than being dropped or mapped onto `dueDate`. Mapping it onto a due date would make a captured line a dated task in both apps, which is not what Olda asked for; dropping it would lose the day his quick-add line mentioned. The task app itself does nothing with the two columns yet.
4. **Goals are soft-deleted** like every other table here, so the sync that will eventually carry them has a tombstone to push. They carry **no** `googleId` or `syncShadow`: nothing carries them to Google Tasks in this phase, and unused sync columns are a migration's worth of guessing. How a goal would look to Google is the task app's own later decision, and the spec says the contract never sees it.
5. **No goals screen in the task app.** The provider is the only thing that reads the table; goals stay something Olda sees in Do-day, exactly as today. A goals UI here is Phase 7's business.
6. **No `GoalRepository`.** The provider is its only caller and there is no logic to put in one.
7. **Reads go straight at the database** through `openHelper.readableDatabase`, not through a Room DAO. A provider hands back a cursor, and a raw statement is what lets one SQL builder serve every address and every projection.
8. **Writes go through `TaskRepository`**, never at the table: that is where the completion stamp, the repeat roll and the sync trigger live.
9. **A refused write throws** (`UnsupportedOperationException`, `IllegalArgumentException`) rather than answering 0. Do-day never sends one, and its `ProviderInbox` already swallows both.
