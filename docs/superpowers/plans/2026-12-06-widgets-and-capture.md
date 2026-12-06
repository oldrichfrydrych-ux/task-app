# Widgets and Capture From Anywhere Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Three doors into the quick-add sheet — a home-screen widget, Android's share sheet and a quick-settings tile — plus an Inbox widget that shows what is waiting.

**Architecture:** One intent opens `MainActivity` on the quick-add sheet, optionally seeded with a title, a note and a list; every door builds that one intent. Widgets are classic `RemoteViews`, each drawn by a top-level function a test can inflate, coloured from the chosen theme's half. Freshness comes from Room's own invalidation tracker, as `InboxNotifier` already does for Do-day, so there are no timers.

**Tech Stack:** Kotlin, Jetpack Compose (the sheet), `RemoteViews` + `AppWidgetProvider` + `TileService` (the doors), Room. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-06-widgets-and-capture-design.md`

## Global Constraints

- `minSdk 29`, `targetSdk 37`. Both the modern and the legacy branch are needed for widget previews (`previewLayout` is API 31+) and the tile's `startActivityAndCollapse` (`PendingIntent` overload is API 34+).
- **No new library.** Classic `RemoteViews`, not Glance. Nothing is added to `app/build.gradle.kts`.
- **No new permission.**
- **The core stays Windows-ready:** every new file lives in `cz.olda.tasks.widget`. Nothing is added to `data/` or the parser, and no `android.*` import or `Context` enters either.
- **The app's UI is English.** Every new user-facing string goes in `app/src/main/res/values/strings.xml`; code identifiers are English.
- **Test first:** write the failing test, run it, implement, run it again.
- **Device tests run with `am instrument`**, never `gradlew.bat connectedDebugAndroidTest` — that uninstalls the app and takes Olda's real tasks with it. `am instrument` exits 0 even when tests fail, so read the run's tail, never the exit code.
- Commit at the end of each task with a clear message, then push.

## Review Focus

Five things the spec implies, that a reasonable person will meet, and that no task's main tests would otherwise exercise. Each has its test added to the task that owns the code.

1. **A share with nothing usable in it** — `EXTRA_TEXT` absent, blank, or a URL with trailing whitespace. The sheet opens with an empty line waiting, never a task called `null`. (Task 2)
2. **A widget placed before the app has ever been opened** — no database file yet, so `onUpdate` opens Room, runs the seed callback and any migration inside `goAsync`. It must draw the empty state, not hang or crash the launcher. (Task 6)
3. **The Inbox list renamed or recoloured** — the widget's dot and heading follow the list, so a rename must reach it like any other change. (Task 7)
4. **A long title at the largest font scale in a 2×2 box** — words clipped mid-way, or the widget asking for more height than its cells. (Tasks 5 and 6)
5. **Two instances of the same widget on one home screen** — request codes must not collide, or a tap on one opens the other's intent; and the Inbox widget's two targets (body, `+`) must stay distinct. (Task 6)

---

## File Structure

**New package `cz.olda.tasks.widget`** — Android-only by design, so nothing here is shared with Phase 8's core:

| File | Responsibility |
| --- | --- |
| `WidgetIntents.kt` | The extras, the one intent builder every door uses, the readers `MainActivity` calls, and collision-free request codes |
| `SharedCapture.kt` | Pure: what a share's subject and text become (title, note) |
| `WidgetPalette.kt` | Pure: an `AppPalette` half → the `Int` colours `RemoteViews` needs |
| `WidgetTheme.kt` | Reads the stored theme and the system's night mode into one `WidgetPalette` |
| `QuickAddWidgetProvider.kt` | The 4×1 widget's provider and its `quickAddWidgetViews` |
| `InboxWidgetContent.kt` | Pure: an Inbox list → count, three titles, "+N more" |
| `InboxWidgetProvider.kt` | The 2×2 widget's provider and its `inboxWidgetViews` |
| `WidgetRefresh.kt` | The provider list, `refreshWidgets`, and the pure guard that says whether a settings change is visible |
| `WidgetNotifier.kt` | The invalidation-tracker observer that pokes the widgets |
| `CaptureTile.kt` | The quick-settings tile |

**Modified:** `MainActivity.kt`, `ui/AppShell.kt`, `TasksApplication.kt`, `AppContainer.kt`, `AndroidManifest.xml`, `res/values/strings.xml`.

**New resources:** `res/layout/widget_quick_add.xml`, `res/layout/widget_inbox.xml`, `res/drawable/widget_pill.xml`, `res/drawable/widget_circle.xml`, `res/xml/quick_add_widget_info.xml`, `res/xml/inbox_widget_info.xml`.

`QuickAddSheet` needs **no change**: its `viewModel` is already a parameter with a default, so `AppShell` can pass the instance it seeded.

---

## Task 1: The door

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/WidgetIntents.kt`
- Modify: `app/src/main/java/cz/olda/tasks/MainActivity.kt`, `app/src/main/java/cz/olda/tasks/ui/AppShell.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/widget/CaptureDoorTest.kt`

**Interfaces:**
- Consumes: `QuickAddViewModel.setInput(String)`, `.setNote(String)`, `.setList(Long)`, `.draftInput`, `.draftNote`; `AppShell(openTaskId, onTaskOpened)`; `Destination.ofName(String)`.
- Produces:
  - `const val EXTRA_OPEN_QUICK_ADD = "cz.olda.tasks.extra.OPEN_QUICK_ADD"`, `EXTRA_CAPTURE_TITLE`, `EXTRA_CAPTURE_NOTE`, `EXTRA_PIN_LIST`, `EXTRA_OPEN_TAB` (same dotted style)
  - `fun quickAddIntent(context: Context, title: String? = null, note: String? = null, pinList: Long? = null): Intent`
  - `fun tabIntent(context: Context, tab: Destination): Intent`
  - `fun Intent.opensQuickAdd(): Boolean`, `fun Intent.captureTitle(): String?`, `fun Intent.captureNote(): String?`, `fun Intent.pinnedList(): Long?`, `fun Intent.opensTab(): Destination?`
  - `internal enum class WidgetKind { QUICK_ADD, INBOX_BODY, INBOX_ADD }` and `internal fun widgetRequestCode(kind: WidgetKind, appWidgetId: Int): Int`

- [ ] **Step 1: Write the failing test**

`CaptureDoorTest`, driving `MainActivity` with `ActivityScenario` and `createEmptyComposeRule`:

```kotlin
@Test fun theQuickAddIntentOpensTheSheetWithTheFieldFocused()
// launch MainActivity with quickAddIntent(context)
// rule.onNodeWithTag("quick-add-field").assertIsFocused()

@Test fun aSeededTitleAndNoteArriveInTheSheet()
// quickAddIntent(context, title = "Zavolat na úřad", note = "https://example.com/x")
// field contains the title; the note row contains the note

@Test fun aDoorNeverOverwritesWhatIsAlreadyTyped()
// type "Koupit mléko", dismiss with Back, then launch quickAddIntent(title = "Nový")
// assertTextContains("Koupit mléko"); the note now ends with "Nový"

@Test fun theExtraIsConsumedSoARecreateDoesNotReopenTheSheet()
// launch with quickAddIntent, dismiss the sheet, scenario.recreate()
// onAllNodesWithTag("quick-add-field").fetchSemanticsNodes() is empty

@Test fun anUnknownTabNameLandsOnTodayRatherThanThrowing()
// Intent with EXTRA_OPEN_TAB = "Nonsense"; the shell shows Today
```

- [ ] **Step 2: Run it and watch it fail**

```
gradlew.bat assembleDebug assembleDebugAndroidTest
adb -s "<serial>" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "<serial>" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "<serial>" shell am instrument -w -r -e class cz.olda.tasks.widget.CaptureDoorTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: the run's tail shows failures — `WidgetIntents.kt` does not exist, so the test will not even compile until Step 3's file is stubbed; write the file with the signatures and empty bodies first if the compiler blocks the RED run, then the failures are assertion failures, not compilation.

- [ ] **Step 3: Implement `WidgetIntents.kt`**

The intent targets `MainActivity` with `FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP`. Readers return null for an absent extra; `opensTab()` resolves through `Destination.entries.firstOrNull { it.name == name }`, so an unknown name is null and never an exception. `widgetRequestCode` is `((kind.ordinal + 1) shl 20) or (appWidgetId and 0xF_FFFF)`, append-only — the ordinal is part of the key.

- [ ] **Step 4: Implement the activity and shell side**

- `MainActivity`: read the five extras in `onCreate` and `onNewIntent`, hold them in `mutableStateOf` beside the existing `openTask`, and **consume** them by calling `setIntent(Intent(intent).apply { removeExtra(...) })` once read, so Android's redelivery after process death does not reopen the sheet.
- `AppShell`: new parameters `quickAdd: QuickAddRequest?` and `onQuickAddConsumed: () -> Unit`, plus `openTab: Destination?`. It owns the view model — `quickAddViewModel: QuickAddViewModel = viewModel(factory = AppViewModelProvider.Factory)` — and passes it to `QuickAddSheet`, so the instance it seeds is the instance the sheet reads.
- Seeding, in a `LaunchedEffect(quickAdd)`, obeys the spec's rule: the title is set only when `draftInput` is blank; otherwise the incoming title is appended to `draftNote` on a new line. A pinned list is always set.

- [ ] **Step 5: Run the test and watch it pass**

Same command as Step 2. Expected: `OK (5 tests)` in the tail.

- [ ] **Step 6: Run the whole unit suite, so the shell's change is not a regression**

```
gradlew.bat testDebugUnitTest
```
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget/WidgetIntents.kt app/src/main/java/cz/olda/tasks/MainActivity.kt app/src/main/java/cz/olda/tasks/ui/AppShell.kt app/src/androidTest/java/cz/olda/tasks/widget/CaptureDoorTest.kt
git commit -m "feat: one intent opens the app on the quick-add sheet"
```

---

## Task 2: Share into a task

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/SharedCapture.kt`
- Modify: `app/src/main/java/cz/olda/tasks/MainActivity.kt`, `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/java/cz/olda/tasks/widget/SharedCaptureTest.kt`, `app/src/androidTest/java/cz/olda/tasks/widget/CaptureDoorTest.kt` (one case added)

**Interfaces:**
- Consumes: Task 1's `quickAddIntent`.
- Produces: `data class SharedCapture(val title: String, val note: String)` and `fun sharedCapture(subject: String?, text: String?): SharedCapture`.

Pure on purpose: this is where the rule lives, and the rule is the part that was wrong in the design's first draft.

- [ ] **Step 1: Write the failing unit test**

```kotlin
@Test fun selectedTextWinsTheTitle() =
    assertEquals(
        SharedCapture("Dva roky bez cukru", "Jak jsem přestal"),
        sharedCapture(subject = "Jak jsem přestal", text = "Dva roky bez cukru"),
    )

@Test fun aBareUrlGoesToTheNoteAndTheSubjectTakesTheTitle() =
    assertEquals(
        SharedCapture("Jak jsem přestal", "https://example.com/cukr"),
        sharedCapture(subject = "Jak jsem přestal", text = "https://example.com/cukr"),
    )

@Test fun aBareUrlWithNoSubjectLeavesTheTitleEmpty()
// sharedCapture(null, "https://example.com/cukr") -> SharedCapture("", "https://example.com/cukr")

@Test fun aSentenceWithATrailingUrlSplitsAtTheUrl()
// "Dva roky bez cukru https://example.com/cukr" -> title "Dva roky bez cukru", note the URL

@Test fun nothingUsableIsAnEmptyCapture()
// sharedCapture(null, null), sharedCapture(null, "   "), sharedCapture("", "\n") all -> SharedCapture("", "")

@Test fun aUrlWithTrailingWhitespaceIsStillAUrl()
// "https://example.com/cukr\n" -> note is the trimmed URL, title ""
```

- [ ] **Step 2: Run it and watch it fail**

```
gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.widget.SharedCaptureTest"
```
Expected: FAIL — unresolved reference `sharedCapture`.

- [ ] **Step 3: Implement `sharedCapture`**

Trim both inputs. "Bare URL" means the whole trimmed text is one token that `android.util.Patterns`-free matching recognises — use a Kotlin `Regex` over `https?://\S+` anchored to the whole string, so this file stays Android-free and unit-testable. A trailing URL inside a longer text is split off into the note and the rest is the title.

- [ ] **Step 4: Run it and watch it pass**

Same command. Expected: PASS, 6 tests.

- [ ] **Step 5: Wire the share sheet**

- `AndroidManifest.xml`: a second `intent-filter` on `MainActivity` — `android.intent.action.SEND`, `android.intent.category.DEFAULT`, `android:mimeType="text/plain"`.
- `MainActivity`: when the intent's action is `ACTION_SEND`, build the request from `sharedCapture(getStringExtra(EXTRA_SUBJECT), getStringExtra(EXTRA_TEXT))` and open the sheet by the same path as Task 1.

- [ ] **Step 6: Add the device case and run it**

```kotlin
@Test fun aSharedSentenceArrivesAsTheTitle()
// ACTION_SEND intent, text/plain, EXTRA_SUBJECT + EXTRA_TEXT; field holds the text, note holds the subject
```
Run `CaptureDoorTest` as in Task 1 Step 2. Expected: `OK (6 tests)`.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget/SharedCapture.kt app/src/main/java/cz/olda/tasks/MainActivity.kt app/src/main/AndroidManifest.xml app/src/test/java/cz/olda/tasks/widget/SharedCaptureTest.kt app/src/androidTest/java/cz/olda/tasks/widget/CaptureDoorTest.kt
git commit -m "feat: sharing text from another app opens a task with it"
```

---

## Task 3: The quick-settings tile

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/CaptureTile.kt`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/widget/CaptureTileTest.kt`

**Interfaces:**
- Consumes: Task 1's `quickAddIntent`.
- Produces: nothing other tasks use.

- [ ] **Step 1: Write the failing test**

A `TileService` cannot be driven from a test, so the test asserts the two things that can be wrong:

```kotlin
@Test fun theTileIsDeclaredWithTheSystemOnlyPermission()
// PackageManager.queryIntentServices(Intent("android.service.quicksettings.action.QS_TILE"), 0)
// contains cz.olda.tasks/.widget.CaptureTile, and its permission is
// "android.permission.BIND_QUICK_SETTINGS_TILE"

@Test fun theTileOpensTheSameDoorAsTheWidget()
// captureIntent(context) has opensQuickAdd() == true, no title, no note, no pinned list
```

- [ ] **Step 2: Run it and watch it fail**

`am instrument -e class cz.olda.tasks.widget.CaptureTileTest …`. Expected: the service is not declared.

- [ ] **Step 3: Implement the tile**

`class CaptureTile : TileService()` with `onClick()` calling `startActivityAndCollapse(PendingIntent)` on API 34+ and the deprecated `Intent` overload below, both from `internal fun captureIntent(context: Context): Intent = quickAddIntent(context)`. Declared in the manifest with `android:exported="true"`, the `BIND_QUICK_SETTINGS_TILE` permission, the `QS_TILE` intent filter, `android:icon="@mipmap/ic_launcher"` and `android:label="@string/tile_add_task"`. **No `showWhenLocked` on `MainActivity`** — the spec's §5 decision: he unlocks first.

New string: `<string name="tile_add_task">Add task</string>`.

- [ ] **Step 4: Run it and watch it pass**

Expected: `OK (2 tests)`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget/CaptureTile.kt app/src/main/AndroidManifest.xml app/src/main/res/values/strings.xml app/src/androidTest/java/cz/olda/tasks/widget/CaptureTileTest.kt
git commit -m "feat: a quick-settings tile opens the quick-add sheet"
```

---

## Task 4: The widgets' colours

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/WidgetPalette.kt`, `app/src/main/java/cz/olda/tasks/widget/WidgetTheme.kt`
- Test: `app/src/test/java/cz/olda/tasks/widget/WidgetPaletteTest.kt`

**Interfaces:**
- Consumes: `AppPalette` (`paper`, `card`, `ink`, `quietInk`, `lines`, `accent`, `darkHalf`), `themeFrom(Map<String, String>)`, `ThemeCatalog`'s six themes, `contrastRatio(Color, Color)`, `SettingsRepository.readTheme()`.
- Produces:
  - `data class WidgetPalette(val ground: Int, val pill: Int, val onPill: Int, val accent: Int, val quietInk: Int, val lines: Int, val darkHalf: Boolean)`
  - `fun widgetPaletteOf(palette: AppPalette): WidgetPalette`
  - `suspend fun widgetPalette(context: Context): WidgetPalette`

- [ ] **Step 1: Write the failing unit test**

`AppPalette`'s colours are `androidx.compose.ui.graphics.Color`, a value class, and `contrastRatio` is pure — so all of this runs without a phone.

```kotlin
@Test fun thePartsMapToTheRolesTheSpecNames()
// widgetPaletteOf(ThemeCatalog.paper.light): ground == paper.toArgb(), pill == ink.toArgb(),
// onPill == paper.toArgb(), accent == accent.toArgb()

@Test fun theWordsInThePillAreReadableInEverySixThemeAndBothHalves()
// for each of the six themes, for light and dark: contrastRatio(onPill, pill) >= 4.5

@Test fun theQuietInkIsReadableOnTheGround()
// same sweep: contrastRatio(quietInk, ground) >= 4.5

@Test fun aHalfWhoseOwnPaperIsDarkReportsDarkHalfWhateverTheSystemSays()
// ThemeCatalog's Carbon light half: widgetPaletteOf(...).darkHalf is true
```

- [ ] **Step 2: Run it and watch it fail**

```
gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.widget.WidgetPaletteTest"
```
Expected: FAIL — unresolved reference `widgetPaletteOf`.

- [ ] **Step 3: Implement both files**

`widgetPaletteOf` is the role table from the spec's §7 plus `darkHalf` taken from the palette, never from the system. `widgetPalette(context)` reads `SettingsRepository.readTheme()`, builds `themeFrom(stored)`, and picks the half with the system's night mode from `context.resources.configuration` — then everything else comes off that half.

If a theme's pair fails a contrast assertion, that is a finding about the theme, not a licence to lower the threshold: report it rather than weakening the test.

- [ ] **Step 4: Run it and watch it pass**

Same command. Expected: PASS, 4 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget/WidgetPalette.kt app/src/main/java/cz/olda/tasks/widget/WidgetTheme.kt app/src/test/java/cz/olda/tasks/widget/WidgetPaletteTest.kt
git commit -m "feat: the widgets' colours come from the chosen theme's half"
```

---

## Task 5: The quick-add widget, 4×1

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/QuickAddWidgetProvider.kt`, `app/src/main/res/layout/widget_quick_add.xml`, `app/src/main/res/drawable/widget_pill.xml`, `app/src/main/res/drawable/widget_circle.xml`, `app/src/main/res/xml/quick_add_widget_info.xml`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/cz/olda/tasks/widget/QuickAddWidgetTest.kt`

**Interfaces:**
- Consumes: Task 1's `quickAddIntent` and `widgetRequestCode`; Task 4's `widgetPalette`/`WidgetPalette`.
- Produces: `internal fun quickAddWidgetViews(context: Context, appWidgetId: Int, palette: WidgetPalette): RemoteViews`.

The drawing is a top-level function so a test can inflate exactly what a launcher receives. Shapes are white drawables in `ImageView`s, tinted with `views.setInt(id, "setColorFilter", colour)` — the pattern Do-day's `AddWidgetProvider` settled.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun thePillCarriesTheAppsOwnHint()
// inflate into a FrameLayout; the placeholder TextView's text is "What needs doing?"

@Test fun thePillAndThePlusBothOpenTheSheet()
// both tap-target ids have a click listener after apply()

@Test fun theWordsSurviveTheLargestFontScale()
// fontScale 2f, laid out at 372 x 40 dp: the placeholder's layout has one line and
// getLineRight(0) - getLineLeft(0) <= its measured width  [Review Focus 4]

@Test fun theWidgetDrawsTheDarkHalfWhenTheHalfIsDark()
// inflate with a dark WidgetPalette; the ground ImageView's colour filter is that ground
```

- [ ] **Step 2: Run it and watch it fail**

`am instrument -e class cz.olda.tasks.widget.QuickAddWidgetTest …`. Expected: failures.

- [ ] **Step 3: Build the layout and the provider**

The layout is the 3 December design: a card, a dark pill holding the hint and a faded sample sentence, and the accent circle with a `+`. 22 dp corners. The provider's `onUpdate` wraps its work in `goAsync()` on `Dispatchers.Default` with `withTimeoutOrNull(8_000)`, falling back to the system's night mode if the settings read does not finish — the ANR rule.

`quick_add_widget_info.xml`: `targetCellWidth="4"`, `targetCellHeight="1"`, `minWidth="250dp"`, `minHeight="40dp"`, `previewLayout` the real layout, `previewImage="@mipmap/ic_launcher"` for 29–30, `updatePeriodMillis="0"`, `resizeMode="horizontal"`.

New string: `<string name="widget_quick_add_description">Write a task down</string>`.

- [ ] **Step 4: Run the test and watch it pass**

Expected: `OK (4 tests)`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget/QuickAddWidgetProvider.kt app/src/main/res app/src/main/AndroidManifest.xml app/src/androidTest/java/cz/olda/tasks/widget/QuickAddWidgetTest.kt
git commit -m "feat: a 4x1 quick-add widget on the home screen"
```

---

## Task 6: The Inbox widget, 2×2

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/InboxWidgetContent.kt`, `app/src/main/java/cz/olda/tasks/widget/InboxWidgetProvider.kt`, `app/src/main/res/layout/widget_inbox.xml`, `app/src/main/res/xml/inbox_widget_info.xml`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/cz/olda/tasks/widget/InboxWidgetContentTest.kt`, `app/src/androidTest/java/cz/olda/tasks/widget/InboxWidgetTest.kt`

**Interfaces:**
- Consumes: Task 1's `quickAddIntent(pinList = …)`, `tabIntent`, `widgetRequestCode`; Task 4's `widgetPalette`; `TaskDao.observeInList(listId)`; `ListRepository.inboxId()`.
- Produces:
  - `data class InboxWidgetContent(val count: Int, val titles: List<String>, val more: Int)`
  - `fun inboxWidgetContent(titles: List<String>, shown: Int = 3): InboxWidgetContent`
  - `internal fun inboxWidgetViews(context: Context, appWidgetId: Int, content: InboxWidgetContent, inboxListId: Long, palette: WidgetPalette): RemoteViews`

- [ ] **Step 1: Write the failing unit test for the content**

```kotlin
@Test fun anEmptyInboxIsZeroAndNoTitles()      // emptyList() -> count 0, titles [], more 0
@Test fun oneTaskIsOneTitle()                   // 1 -> count 1, one title, more 0
@Test fun threeTasksFillTheRowsExactly()        // 3 -> three titles, more 0
@Test fun aFourthTaskBecomesPlusOne()           // 4 -> three titles, more 1
@Test fun fortyTasksBecomePlusThirtySeven()     // 40 -> three titles, more 37
```

- [ ] **Step 2: Run it and watch it fail**

```
gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.widget.InboxWidgetContentTest"
```
Expected: FAIL — unresolved reference.

- [ ] **Step 3: Implement `inboxWidgetContent`, then run it green**

Same command. Expected: PASS, 5 tests.

- [ ] **Step 4: Write the failing device test**

```kotlin
@Test fun theCountAndTheFirstThreeTitlesAreDrawn()
// inflate with inboxWidgetContent(listOf("A","B","C","D")); the count reads "4", "+1" is shown

@Test fun anEmptyInboxSaysSo()
// content from emptyList(); the widget shows "Inbox is empty"  [Review Focus 2]

@Test fun theBodyOpensTheInboxTabAndThePlusPinsTheInboxList()
// the body's intent opensTab() == Destination.Inbox;
// the +'s intent has pinnedList() == the Inbox id and opensQuickAdd()  [the spec's §1 decision]

@Test fun twoInstancesDoNotShareARequestCode()
// widgetRequestCode(INBOX_BODY, 1) != widgetRequestCode(INBOX_BODY, 2) and
// != widgetRequestCode(INBOX_ADD, 1)  [Review Focus 5]

@Test fun aLongTitleIsNotClippedMidWordAtTheLargestFontScale()
// fontScale 2f in a 2x2 box: each title TextView is ellipsized, not cut, and the widget's
// measured height is still the box's  [Review Focus 4]

@Test fun theWidgetDrawsBeforeTheAppHasEverBeenOpened()
// delete the database file, then run the provider's own read path; it yields the empty content
// rather than throwing  [Review Focus 2]
```

- [ ] **Step 5: Run it and watch it fail, then implement the provider and run it green**

`am instrument -e class cz.olda.tasks.widget.InboxWidgetTest …`.

The provider reads once — `observeInList(inboxId()).first()` — inside `goAsync()` with a timeout, never a live collection: a widget has no lifecycle to end one. The `+` is drawn with `quietInk` on the ground, not `accent`: one coral `+` per home screen, which is the spec's §3 decision.

`inbox_widget_info.xml`: `targetCellWidth="2"`, `targetCellHeight="2"`, `minWidth="110dp"`, `minHeight="110dp"`, `updatePeriodMillis="0"`.

New string: `<string name="widget_inbox_description">What is waiting in the Inbox</string>`.

Expected after implementing: `OK (6 tests)`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget app/src/main/res app/src/main/AndroidManifest.xml app/src/test/java/cz/olda/tasks/widget/InboxWidgetContentTest.kt app/src/androidTest/java/cz/olda/tasks/widget/InboxWidgetTest.kt
git commit -m "feat: a 2x2 Inbox widget showing what is waiting"
```

---

## Task 7: Staying fresh

**Files:**
- Create: `app/src/main/java/cz/olda/tasks/widget/WidgetRefresh.kt`, `app/src/main/java/cz/olda/tasks/widget/WidgetNotifier.kt`
- Modify: `app/src/main/java/cz/olda/tasks/TasksApplication.kt`, `app/src/main/java/cz/olda/tasks/AppContainer.kt`
- Test: `app/src/test/java/cz/olda/tasks/widget/WidgetNeedsRefreshTest.kt`, `app/src/androidTest/java/cz/olda/tasks/widget/WidgetNotifierTest.kt`, `app/src/androidTest/java/cz/olda/tasks/widget/WidgetRefreshTargetsTest.kt`

**Interfaces:**
- Consumes: `AppDatabase.invalidationTracker`, `SettingsRepository.THEME_PREFIX`, `AppContainer.restoreOnStart`, the two providers from Tasks 5 and 6.
- Produces:
  - `internal val WIDGET_PROVIDERS: List<Class<out AppWidgetProvider>>`
  - `fun refreshWidgets(context: Context)`
  - `fun widgetNeedsRefresh(before: Map<String, String>, after: Map<String, String>): Boolean`
  - `class WidgetNotifier(database: AppDatabase, onChange: () -> Unit) { fun start() }`

- [ ] **Step 1: Write the failing unit test for the guard**

```kotlin
@Test fun aThemeChangeIsVisible()
// mapOf("theme.id" to "paper") vs mapOf("theme.id" to "carbon") -> true

@Test fun aCustomThemeColourIsVisible()
// "theme.custom.light.ink" differing -> true

@Test fun aSyncRowIsNotVisible()
// maps differing only in "sync.lastRunAt" -> false   [the review's §6 finding]

@Test fun nothingChangedIsNotVisible()   // identical maps -> false
```

- [ ] **Step 2: Run it and watch it fail, then implement `widgetNeedsRefresh` and run it green**

```
gradlew.bat testDebugUnitTest --tests "cz.olda.tasks.widget.WidgetNeedsRefreshTest"
```
It compares only keys starting with `SettingsRepository.THEME_PREFIX`. Pure, so no phone.

- [ ] **Step 3: Write the failing device tests**

```kotlin
// WidgetNotifierTest, on an in-memory AppDatabase, with onChange counting calls
@Test fun addingATaskPokesTheWidgets()
@Test fun renamingTheInboxListPokesTheWidgets()        // [Review Focus 3]
@Test fun aSyncOnlySettingsWriteDoesNotPokeTheWidgets()

// WidgetRefreshTargetsTest
@Test fun everyWidgetDeclaredInTheManifestIsInTheProviderList()
// PackageManager.queryBroadcastReceivers(ACTION_APPWIDGET_UPDATE) for this package,
// compared with WIDGET_PROVIDERS — a widget left out of the list is invisibly stale
```

- [ ] **Step 4: Run them, watch them fail, implement, run them green**

`WidgetNotifier` is an `InvalidationTracker.Observer` over `tasks`, `lists` and `settings`, taking `onChange` as a constructor parameter so the test needs no launcher. For `settings` it reads the theme rows and calls `widgetNeedsRefresh` against the last ones it saw. `refreshWidgets` asks `AppWidgetManager` for each provider's placed ids and broadcasts `ACTION_APPWIDGET_UPDATE` to those only, so an unplaced widget costs nothing.

Wire it in: `AppContainer` gains `val widgetNotifier: WidgetNotifier by lazy { WidgetNotifier(database) { refreshWidgets(appContext) } }`, and `TasksApplication.onCreate` starts it beside `inboxNotifier.start()`. Immediately after, **poke once if a restore was applied** — `if (container.restoreOnStart == AppContainer.RestoreOnStart.Done) refreshWidgets(this)` — because the swap happens before Room opens and no tracker ever sees it.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/widget/WidgetRefresh.kt app/src/main/java/cz/olda/tasks/widget/WidgetNotifier.kt app/src/main/java/cz/olda/tasks/TasksApplication.kt app/src/main/java/cz/olda/tasks/AppContainer.kt app/src/test/java/cz/olda/tasks/widget/WidgetNeedsRefreshTest.kt app/src/androidTest/java/cz/olda/tasks/widget/WidgetNotifierTest.kt app/src/androidTest/java/cz/olda/tasks/widget/WidgetRefreshTargetsTest.kt
git commit -m "feat: the widgets follow the database instead of a timer"
```

---

## Task 8: What a widget costs the app's start-up

**Files:**
- Modify: `app/src/main/java/cz/olda/tasks/AppContainer.kt`, `app/src/main/java/cz/olda/tasks/TasksApplication.kt`, `app/src/main/java/cz/olda/tasks/MainActivity.kt`
- Test: `app/src/androidTest/java/cz/olda/tasks/SoundPrewarmTest.kt`

**Interfaces:**
- Consumes: `AppContainer.soundCue`.
- Produces: `fun AppContainer.prewarmSounds()` and `val AppContainer.soundsPrewarmed: Boolean`.

Why: `TasksApplication.onCreate` runs on **every** process start, a widget broadcast included, and touching `container.soundCue` there builds a `SoundPool` and issues eleven `load` calls before `onUpdate` is ever reached — the deadline `goAsync()` was supposed to protect is already spent.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun aFreshContainerHasNotBuiltThePlayer()
// AppContainer(context, dbName = "prewarm-test.db").soundsPrewarmed is false

@Test fun prewarmingBuildsIt()
// after prewarmSounds(), soundsPrewarmed is true

@Test fun openingTheAppPrewarmsTheSounds()
// launch MainActivity; the application's container reports soundsPrewarmed
```

- [ ] **Step 2: Run it and watch it fail**

`am instrument -e class cz.olda.tasks.SoundPrewarmTest …`. Expected: the third case passes by accident today (the Application does it) and the first two do not compile — add the members as stubs, watch the first two fail, then implement.

- [ ] **Step 3: Move the pre-warm**

Add the two members to `AppContainer`, backed by a private flag set when `soundCue` is first touched through `prewarmSounds()`. Delete the `container.soundCue` line from `TasksApplication.onCreate` and call `container.prewarmSounds()` from `MainActivity.onCreate`, after `setContent`, so it stays off the first frame's path — which is the reason the line existed.

- [ ] **Step 4: Run the test green, then the sound suite, then the whole unit suite**

```
adb -s "<serial>" shell am instrument -w -r -e class cz.olda.tasks.SoundPrewarmTest cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
adb -s "<serial>" shell am instrument -w -r -e package cz.olda.tasks.sound cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
gradlew.bat testDebugUnitTest
```
Expected: `OK` in both tails, BUILD SUCCESSFUL for the unit suite.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/cz/olda/tasks/AppContainer.kt app/src/main/java/cz/olda/tasks/TasksApplication.kt app/src/main/java/cz/olda/tasks/MainActivity.kt app/src/androidTest/java/cz/olda/tasks/SoundPrewarmTest.kt
git commit -m "perf: a process started by a widget no longer loads eleven sounds first"
```

---

## Task 9: Write it down and hand it to Olda

**Files:**
- Modify: `docs/design.md`, `docs/superpowers/specs/2026-11-30-theming-design.md`, `app/build.gradle.kts`

- [ ] **Step 1: Run the whole suite, with the foreground watched**

Sample the foreground beside the run, because `cz.olda.doday` holding the screen ruins a suite in a way that looks exactly like a regression:

```
adb -s "<serial>" shell am instrument -w -r cz.olda.tasks.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: the tail reports `OK` with no failures. Keep the foreground sample as the evidence the run was uncontended.

- [ ] **Step 2: Write what shipped into `docs/design.md`**

A *Widgets and capture* section in the spec's own voice: the three doors, the two widgets, what the share rule does with a subject and a URL, and that the tile needs an unlocked phone. Add the hand-measured figure once Olda has it.

- [ ] **Step 3: Correct the theming spec's non-goal**

`2026-11-30-theming-design.md` rules the widget out of theming. One line saying that 6 December reversed it, and why: Do-day switches its widgets with the theme and a permanently light one beside them reads as a bug.

- [ ] **Step 4: Bump the version**

`versionCode` and `versionName` in `app/build.gradle.kts`, with a note in the newest-first comment block saying what this release is. **Do not cut a GitHub release or tag it** — that is Olda's call, in words.

- [ ] **Step 5: Commit and push**

```bash
git add docs app/build.gradle.kts
git commit -m "docs: the widgets and the three doors, as built"
git push
```

- [ ] **Step 6: Tell Olda what to do with his hands**

Long-press the home screen and add the two widgets; drag *Add task* into the quick-settings shade; then share a sentence out of an article and check it arrives as the title with the link in the note. The share target needs nothing added — it is in the share sheet on its own.

---

## Self-review

**Spec coverage.** Intent and goals 1–5: Tasks 1–6. §1 one door: Task 1. §2 quick-add widget: Task 5. §3 Inbox widget: Task 6. §4 share: Task 2. §5 tile: Task 3. §6 staying fresh, both holes: Task 7. §7 light and dark, with the Carbon trap and the contrast sweep: Task 4. §8 start-up: Task 8. Testing section: the unit/device split is per task, and `am instrument` is in the Global Constraints. "What Olda has to do by hand": Task 9 Step 6. No spec section is left without a task.

**Review Focus coverage.** (1) Task 2 Step 1, last two cases. (2) Task 6 Step 4, `anEmptyInboxSaysSo` and `theWidgetDrawsBeforeTheAppHasEverBeenOpened`. (3) Task 7 Step 3, `renamingTheInboxListPokesTheWidgets`. (4) Task 5 Step 1 and Task 6 Step 4, both at `fontScale 2f`. (5) Task 6 Step 4, `twoInstancesDoNotShareARequestCode`.

**Type consistency.** `WidgetPalette` is produced in Task 4 and consumed by name in Tasks 5 and 6; `quickAddIntent`/`tabIntent`/`widgetRequestCode`/`WidgetKind` are produced in Task 1 and consumed in Tasks 3, 5 and 6; `InboxWidgetContent` is produced and consumed inside Task 6; `refreshWidgets` is produced in Task 7 and used there and in Task 7's restore poke. `WidgetKind`'s three entries match the three tap targets the plan actually builds.

**Proportion.** Nine tasks over about 380 lines against a 348-line spec. The code blocks are test names with their assertions, not function bodies; the only prescribed values are the ones the spec or the platform fixes (cell sizes, the request-code formula, the role table, the string values).
