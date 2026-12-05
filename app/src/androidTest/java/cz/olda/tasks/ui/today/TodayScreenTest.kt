package cz.olda.tasks.ui.today

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.DaySections
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TodayScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private var inbox = 0L

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 11, 23)
    private val clock = Clock.fixed(today.atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        inbox = ListRepository(db.listDao(), db.groupDao(), db.headingDao()).inboxId()
    }

    @After fun close() { db.close() }

    private suspend fun add(title: String, due: LocalDate?, minute: Int? = null) =
        repo.add(title, inbox, due, minute, 4)

    private fun show() {
        val viewModel = TodayViewModel(repo, clock, SettingsRepository(db.settingDao()))
        rule.setContent {
            AppTheme {
                val host = SnackbarHostState()
                val hostState = androidx.compose.runtime.remember { host }
                CompositionLocalProvider(LocalSnackbarHostState provides hostState) {
                    Scaffold(snackbarHost = { SnackbarHost(hostState) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TodayScreen(viewModel = viewModel, onOpenTask = {})
                        }
                    }
                }
            }
        }
        // Like the sibling screens: wait for the first load, so the assertions never run against a screen that has not loaded.
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("today-empty")).fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodes(hasContentDescription("Complete task")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitGoneTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()
    }

    private fun awaitShownTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun awaitGone(text: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isEmpty()
    }

    private fun top(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top

    /** The shown day comes back from the database asynchronously, so wait for it instead of racing it. */
    private fun awaitSelected(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag) and isSelected()).fetchSemanticsNodes().isNotEmpty()
    }

    private fun pickDay(tag: String) {
        rule.onNodeWithTag(tag).performClick()
        awaitSelected(tag)
    }

    /**
     * Today's List view builds only the rows it can show. `onAllNodesWithTag` matches exactly and
     * a row's tag carries its id - `task-time-<id>` and `task-list-<id>` start the same way and
     * are not rows - hence the digits-only tail.
     */
    @Test fun aTodayOfTwoHundredComposesOnlyWhatFits() {
        runBlocking { repeat(200) { add("Task $it", today.minusDays(1)) } }
        show()
        val composed = rule.onAllNodes(
            SemanticsMatcher("test tag matches task-<digits>") { node ->
                node.config.getOrNull(SemanticsProperties.TestTag)?.matches(Regex("""task-\d+""")) == true
            },
        ).fetchSemanticsNodes().size
        assertTrue("$composed of 200 rows were composed", composed in 1..40)
    }

    @Test fun showsOverdueThenTimedThenAnytime() {
        val ids = runBlocking {
            listOf(
                add("anytime one", today),
                add("timed one", today, 9 * 60),
                add("late one", today.minusDays(1)),
            )
        }
        show()
        val (anytime, timed, late) = ids
        rule.onNodeWithTag("task-$late").assertIsDisplayed()
        assertTrue(top("task-$late") < top("task-$timed"))
        assertTrue(top("task-$timed") < top("task-$anytime"))
    }

    @Test fun tappingADayInTheStripShowsThatDay() {
        runBlocking {
            add("today task", today)
            add("late one", today.minusDays(1))
            add("wednesday task", today.plusDays(2))
        }
        show()
        rule.onNodeWithText("today task").assertIsDisplayed()
        rule.onNodeWithTag("day-2026-11-23").assertIsSelected()

        pickDay("day-2026-11-25")

        rule.onNodeWithTag("day-2026-11-25").assertIsSelected()
        rule.onNodeWithText("wednesday task").assertIsDisplayed()
        rule.onNodeWithText("late one").assertDoesNotExist()
    }

    @Test fun theTomorrowRowOnlyShowsOnToday() {
        runBlocking { add("for tomorrow", today.plusDays(1)) }
        show()
        rule.onNodeWithTag("tomorrow-row").assertIsDisplayed()
        // Unmerged: the row is one clickable node, so its parts are only separately findable there.
        rule.onNodeWithTag("tomorrow-count", useUnmergedTree = true).assertTextEquals("1 task")
        // Tomorrow is one row now, not a second list of tasks under today's.
        rule.onNodeWithText("for tomorrow").assertDoesNotExist()

        pickDay("day-2026-11-25")
        rule.onNodeWithTag("tomorrow-row").assertDoesNotExist()
    }

    @Test fun tappingTheTomorrowRowShowsTomorrow() {
        runBlocking { add("for tomorrow", today.plusDays(1)) }
        show()
        rule.onNodeWithTag("tomorrow-row").performClick()
        awaitSelected("day-2026-11-24")
        rule.onNodeWithText("for tomorrow").assertIsDisplayed()
    }

    /**
     * The switch opens on List, which is what the app has always opened as. Phase 1's version of
     * this test asserted Day was *disabled*, which it was until the grid arrived; `DayGridTest`
     * now owns what tapping it does.
     */
    @Test fun theViewSwitchOpensOnListWithDayReachable() {
        show()
        rule.onNodeWithTag("view-switch").assertIsDisplayed()
        rule.onNodeWithTag("view-list").assertIsDisplayed()
        rule.onNodeWithTag("view-day").assertIsDisplayed()
        rule.onAllNodes(hasTestTag("day-grid")).assertCountEquals(0)
    }

    @Test fun theGlanceLineCountsTheDayAndFollowsACompletion() {
        val id = runBlocking {
            add("one", today, 9 * 60)
            add("two", today)
        }
        show()
        rule.onNodeWithTag("glance-done").assertTextEquals("0 of 2 done")

        rule.onNode(hasContentDescription("Complete task") and hasAnyAncestor(hasTestTag("task-$id")))
            .performClick()

        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("1 of 2 done")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun completingARowRemovesItWithAnUndo() {
        val id = runBlocking { add("finish me", today) }
        show()
        val row = rule.onNodeWithTag("task-$id")
        row.assertIsDisplayed()

        rule.onNode(hasContentDescription("Complete task") and hasAnyAncestor(hasTestTag("task-$id")))
            .performClick()

        awaitGone("finish me")
        rule.onNodeWithText("finish me").assertDoesNotExist()
        rule.onNodeWithText("Task completed").assertIsDisplayed()
        rule.onNodeWithText("Undo").assertIsDisplayed().performClick()
        awaitShownTag("task-$id")
        rule.onNodeWithTag("task-$id").assertIsDisplayed()
    }

    @Test fun undoingACompletedParentReopensItsSubtasks() {
        val parent = runBlocking { add("parent", today) }
        val child = runBlocking { repo.add("child", inbox, today, null, 4, parentTaskId = parent) }
        show()
        rule.onNode(hasContentDescription("Complete task") and hasAnyAncestor(hasTestTag("task-$parent")))
            .performClick()
        awaitGoneTag("task-$child")
        rule.onNodeWithTag("task-$child").assertDoesNotExist()

        rule.onNodeWithText("Undo").performClick()
        awaitShownTag("task-$parent")
        awaitShownTag("task-$child")
        rule.onNodeWithTag("task-$parent").assertIsDisplayed()
        rule.onNodeWithTag("task-$child").assertIsDisplayed()
    }

    @Test fun anEmptyDayHasAnEmptyStateWithWordingForTodayAndForOtherDays() {
        show()
        rule.onNodeWithText("Nothing due today").assertIsDisplayed()
        pickDay("day-2026-11-25")
        rule.onNodeWithText("Nothing planned for this day").assertIsDisplayed()
        rule.onNodeWithText("Nothing due today").assertDoesNotExist()
    }

    @Test fun aDayWithNothingOfItsOwnButSomethingTomorrowStillShowsTheEmptyState() {
        runBlocking { add("for tomorrow", today.plusDays(1)) }
        show()
        // Control: the Tomorrow row really is on screen, so this is the case under test.
        rule.onNodeWithTag("tomorrow-row").assertIsDisplayed()
        rule.onNodeWithTag("today-empty").assertIsDisplayed()
        rule.onNodeWithText("Nothing due today").assertIsDisplayed()
    }

    @Test fun noEmptyTextBeforeTheFirstEmission() {
        val placeholder = TodayState(
            shownDay = today, isToday = true,
            sections = DaySections(emptyList(), emptyList(), emptyList(), emptyList()),
            dots = emptyMap(), weekStart = today, isLoaded = false,
        )
        rule.setContent { AppTheme { TodayContent(placeholder, {}, {}, {}, {}) } }
        rule.onNodeWithText("Nothing due today").assertDoesNotExist()
        rule.onNodeWithTag("today-empty").assertDoesNotExist()
    }

    @Test fun emptyTextShowsOnceLoadedEmpty() {
        val loaded = TodayState(
            shownDay = today, isToday = true,
            sections = DaySections(emptyList(), emptyList(), emptyList(), emptyList()),
            dots = emptyMap(), weekStart = today,
        )
        rule.setContent { AppTheme { TodayContent(loaded, {}, {}, {}, {}) } }
        rule.onNodeWithText("Nothing due today").assertIsDisplayed()
    }

    @Test fun aDayWithTasksHasNoEmptyState() {
        runBlocking { add("something", today) }
        show()
        rule.onNodeWithText("something").assertIsDisplayed()
        rule.onNodeWithTag("today-empty").assertDoesNotExist()
    }

    private fun row(id: Long, title: String, minute: Int?) = TaskWithList(
        task = TaskEntity(
            id = id, title = title, titleNormalised = title, notesNormalised = "", listId = 1,
            dueDate = today.toEpochDay(), dueMinute = minute,
        ),
        listName = "Inbox",
        listColorHex = "#3D6BE0",
    )

    private fun timedDay(isToday: Boolean) = TodayState(
        shownDay = today, isToday = isToday,
        sections = DaySections(emptyList(), listOf(row(1, "morning", 9 * 60), row(2, "evening", 18 * 60)), emptyList(), emptyList()),
        dots = emptyMap(), weekStart = today,
    )

    /**
     * The rail is painted into a box as big as the whole list, so `assertIsDisplayed` on its node
     * is true whatever it draws - it would be true if the line were absent, the wrong colour, or
     * in the wrong place. This asks the pixels instead.
     *
     * The invariant: the line starts [RailInset] below the top of the body's content, and the
     * first section's heading *is* that top. Drawn any higher the line runs up through the
     * heading, which is what a lazy item's own leading gap made it do.
     */
    @Test fun theRailStartsOneInsetBelowTheBodysFirstHeading() {
        var railColour = Color.Unspecified
        rule.setContent {
            AppTheme {
                railColour = MaterialTheme.colorScheme.outlineVariant
                TodayContent(
                    TodayState(
                        shownDay = today, isToday = true,
                        sections = DaySections(
                            overdue = listOf(row(1, "zaplatit najem", null), row(2, "umyt auto", null)),
                            timed = emptyList(), anytime = emptyList(), tomorrow = emptyList(),
                        ),
                        dots = emptyMap(), weekStart = today,
                    ),
                    {}, {}, {}, {}, now = LocalTime.of(14, 10),
                )
            }
        }
        val screen = rule.onNodeWithTag("screen-Today")
        val screenTop = screen.getUnclippedBoundsInRoot().top
        val heading = rule.onNodeWithText("Overdue").getUnclippedBoundsInRoot().top
        val pixels = screen.captureToImage().toPixelMap()
        // From a little above the heading, so nothing in the week strip above can answer, and
        // across the left-hand band the rail lives in rather than at a computed x.
        val from = with(rule.density) { (heading - screenTop - 10.dp).roundToPx() }.coerceAtLeast(0)
        val band = with(rule.density) { 60.dp.roundToPx() }.coerceAtMost(pixels.width)
        val railTop = (from until pixels.height).firstOrNull { y ->
            (0 until band).any { x -> pixels[x, y] == railColour }
        }
        assertTrue("no rail was painted at all, scanning from y=$from", railTop != null)
        val below = with(rule.density) { (railTop!! - (heading - screenTop).roundToPx()).toDp() }
        // `RailInset` is measured from the top of the body's content, and the heading's text sits
        // 4.dp inside its own item (`TaskListSection`'s header padding) - so 18.dp, not 22.
        val expected = RailInset - 4.dp
        assertEquals(
            "the rail starts ${below.value} dp below the heading, not ${expected.value}",
            expected.value, below.value, 3f,
        )
    }

    /** The point of the now line: it says which of the day's tasks are still ahead. */
    @Test fun theNowRowSitsBetweenTheTasksTheTimeFallsBetween() {
        rule.setContent {
            AppTheme { TodayContent(timedDay(isToday = true), {}, {}, {}, {}, now = LocalTime.of(14, 10)) }
        }
        rule.onNodeWithTag("today-rail").assertIsDisplayed()
        assertTrue(top("task-1") < top("now-row"))
        assertTrue(top("now-row") < top("task-2"))
    }

    @Test fun thereIsNoNowRowOnADayThatIsNotToday() {
        rule.setContent {
            AppTheme { TodayContent(timedDay(isToday = false), {}, {}, {}, {}, now = LocalTime.of(14, 10)) }
        }
        rule.onNodeWithTag("now-row").assertDoesNotExist()
    }

    @Test fun backToTodayOnlyShowsOnOtherDaysAndReturns() {
        show()
        rule.onNodeWithTag("back-to-today").assertDoesNotExist()
        pickDay("day-2026-11-25")
        rule.onNodeWithTag("day-2026-11-25").assertIsSelected()
        rule.onNodeWithTag("back-to-today").performClick()
        awaitSelected("day-2026-11-23")
        rule.onNodeWithTag("day-2026-11-23").assertIsSelected()
        rule.onNodeWithTag("back-to-today").assertDoesNotExist()
    }

    // ---- Phase 3: hiding repeats ----

    private suspend fun addRepeating(title: String, due: LocalDate?, minute: Int? = null) =
        repo.add(title, inbox, due, minute, 4, recurrence = "FREQ=DAILY")

    private fun awaitShownText(text: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun hideRepeats() {
        rule.onNodeWithTag("repeats-chip").performClick()
        awaitShownTag("folded-repeats")
    }

    @Test fun theChipSaysWhatItWillDo() {
        runBlocking { add("Zavolat", today, 15 * 60) }
        show()
        awaitShownTag("repeats-chip")
        rule.onNodeWithTag("repeats-chip").assertTextContains("Hide repeats", substring = true)
    }

    @Test fun hidingRepeatsTakesThemOffTheDayAndCountsThem() {
        runBlocking {
            addRepeating("Vynest kose", today, 9 * 60)
            addRepeating("Protahnout se", today)
            add("Zavolat", today, 15 * 60)
        }
        show()
        awaitShownText("Vynest kose")

        hideRepeats()

        rule.onNodeWithTag("repeats-chip").assertTextContains("Repeats hidden", substring = true)
        rule.onNodeWithTag("folded-repeats").assertTextContains("2", substring = true)
        rule.onAllNodesWithText("Vynest kose").assertCountEquals(0)
        rule.onAllNodesWithText("Protahnout se").assertCountEquals(0)
        rule.onNodeWithText("Zavolat").assertIsDisplayed()
    }

    /** A peek: one tap shows them, the chip stays on, and leaving the screen undoes it. */
    @Test fun tappingTheFoldedRowShowsThemAndLeavesTheChipOn() {
        runBlocking {
            addRepeating("Vynest kose", today, 9 * 60)
            add("Zavolat", today, 15 * 60)
        }
        show()
        awaitShownText("Vynest kose")
        hideRepeats()

        rule.onNodeWithTag("folded-repeats").performClick()

        awaitShownText("Vynest kose")
        rule.onNodeWithText("Vynest kose").assertIsDisplayed()
        rule.onNodeWithTag("repeats-chip").assertTextContains("Repeats hidden", substring = true)
    }

    /** The chip changes which rows are listed and nothing that counts a day. */
    @Test fun theGlanceLineStillCountsHiddenRepeats() {
        runBlocking {
            addRepeating("Vynest kose", today, 9 * 60)
            add("Zavolat", today, 15 * 60)
        }
        show()
        awaitShownTag("glance-done")
        rule.onNodeWithTag("glance-done").assertTextContains("0 of 2 done")

        hideRepeats()

        rule.onNodeWithTag("glance-done").assertTextContains("0 of 2 done")
    }

    /**
     * The second number the mockups asked for. The window is 08:00-20:00, so one hour-long task
     * leaves eleven: "11 h free".
     */
    @Test fun theGlanceLineSaysHowMuchOfTheDayIsFree() {
        runBlocking { repo.add("Porada", inbox, today, 10 * 60, 4, durationMinutes = 60) }
        show()
        awaitShownTag("glance-free")
        rule.onNodeWithTag("glance-free").assertTextContains("11 h free")
    }

    /** Most of his tasks have no time, and one of those cannot occupy a span of the day. */
    @Test fun aTaskWithNoTimeDoesNotTakeUpTheDay() {
        runBlocking { repo.add("Zavolat", inbox, today, null, 4, durationMinutes = 120) }
        show()
        awaitShownTag("glance-free")
        rule.onNodeWithTag("glance-free").assertTextContains("12 h free")
    }

    /** An hour spent this morning is not free time this afternoon. */
    @Test fun aDoneTaskStillTakesItsHour() {
        val id = runBlocking { repo.add("Porada", inbox, today, 10 * 60, 4, durationMinutes = 60) }
        show()
        awaitShownTag("glance-free")
        rule.onNodeWithTag("glance-free").assertTextContains("11 h free")

        runBlocking { repo.setDone(id, true) }

        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasText("1 of 1 done", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("glance-free").assertTextContains("11 h free")
    }

    /** And a hidden repeat still occupies its block, so the chip cannot move the free time. */
    @Test fun aHiddenRepeatStillTakesItsHour() {
        runBlocking {
            repo.add("Vynest kose", inbox, today, 9 * 60, 4, recurrence = "FREQ=DAILY", durationMinutes = 60)
            repo.add("Zavolat", inbox, today, 15 * 60, 4, durationMinutes = 60)
        }
        show()
        awaitShownTag("glance-free")
        rule.onNodeWithTag("glance-free").assertTextContains("10 h free")

        hideRepeats()

        rule.onNodeWithTag("glance-free").assertTextContains("10 h free")
    }

    @Test fun theDoneCountIsUnchangedByLengths() {
        runBlocking {
            repo.add("Porada", inbox, today, 10 * 60, 4, durationMinutes = 60)
            add("Zavolat", today)
        }
        show()
        awaitShownTag("glance-done")
        rule.onNodeWithTag("glance-done").assertTextContains("0 of 2 done")
    }

    /** Review Focus 4: the day must not call itself empty while the folded row is under it. */
    @Test fun nothingDueTodayDoesNotShowAboveAFoldedRow() {
        runBlocking { addRepeating("Vynest kose", today, 9 * 60) }
        show()
        awaitShownText("Vynest kose")

        hideRepeats()

        rule.onAllNodes(hasTestTag("today-empty")).assertCountEquals(0)
        rule.onNodeWithTag("folded-repeats").assertIsDisplayed()
    }

    @Test fun anOverdueRepeatIsStillOnScreenWithRepeatsHidden() {
        runBlocking {
            addRepeating("Napsat na ekonomku", today.minusDays(1), 9 * 60)
            addRepeating("Vynest kose", today, 9 * 60)
        }
        show()
        awaitShownText("Napsat na ekonomku")

        hideRepeats()

        rule.onNodeWithText("Napsat na ekonomku").assertIsDisplayed()
        rule.onNodeWithTag("folded-repeats").assertTextContains("1", substring = true)
    }
}
