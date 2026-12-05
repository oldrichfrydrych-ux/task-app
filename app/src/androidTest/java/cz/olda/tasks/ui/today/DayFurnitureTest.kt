package cz.olda.tasks.ui.today

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.components.SyncRefreshBox
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Everything the mockups show around the grid that is not a block. */
class DayFurnitureTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private var inbox = 0L
    private var work = 0L
    private var opened: Long? = null

    /** How many times a pull asked for a sync, counted by [showDayViewInACountingBox]. */
    private var asks = 0

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 11, 23)
    private val clock = Clock.fixed(today.atTime(14, 10).atZone(zone).toInstant(), zone)

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        settings = SettingsRepository(db.settingDao())
        val lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        inbox = lists.inboxId()
        work = lists.createList("Práce", "#E85A4F")
    }

    @After fun close() { db.close() }

    private suspend fun timed(title: String, minute: Int, length: Int? = null, day: LocalDate = today) =
        repo.add(title, work, day, minute, 4, durationMinutes = length)

    private suspend fun untimed(title: String, day: LocalDate = today) =
        repo.add(title, work, day, null, 4)

    /**
     * [settled] is what the test waits for to know Day view has arrived. The grid answers for
     * every day that fits on one screen; a day whose overdue strip is longer than the screen is
     * the one case where the grid is below the fold and never composed at all, which is the point
     * of the test that passes something else.
     */
    private fun showDayView(day: LocalDate = today, settled: String = "day-grid") {
        val viewModel = TodayViewModel(repo, clock, settings)
        rule.setContent {
            AppTheme {
                val host = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides host) {
                    Scaffold(snackbarHost = { SnackbarHost(host) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TodayScreen(
                                viewModel = viewModel,
                                onOpenTask = { opened = it },
                                now = LocalTime.of(14, 10),
                            )
                        }
                    }
                }
            }
        }
        awaitTag("view-switch")
        if (day != today) {
            rule.runOnUiThread { viewModel.showDay(day) }
            awaitTag("back-to-today")
        }
        rule.onNodeWithTag("view-day").performClick()
        awaitTag(settled)
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * Day view in the box the real screen wraps it in, but with a countable `onRefresh` in place
     * of `SyncScheduling.enqueueNow` — the way `SyncRefreshBoxTest.pullingDownAsksForASync` pins
     * it. [TodayScreen] holds the real box and asks WorkManager, which a test cannot count, and
     * nesting a second box inside it would be the inner one that answered the pull.
     */
    private fun showDayViewInACountingBox() {
        val viewModel = TodayViewModel(repo, clock, settings)
        rule.setContent {
            AppTheme {
                val host = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides host) {
                    Scaffold(snackbarHost = { SnackbarHost(host) }) { padding ->
                        val state by viewModel.state.collectAsStateWithLifecycle()
                        SyncRefreshBox(
                            refreshing = false,
                            onRefresh = { asks++ },
                            modifier = Modifier.padding(padding),
                        ) {
                            TodayContent(
                                state = state,
                                onToggleDone = {},
                                onOpenTask = { opened = it },
                                onPickDay = viewModel::showDay,
                                onBackToToday = viewModel::showToday,
                                onShowDay = viewModel::setDayShown,
                                now = LocalTime.of(14, 10),
                            )
                        }
                    }
                }
            }
        }
        awaitTag("view-switch")
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")
    }

    /**
     * A `Column` with `verticalScroll` reports itself scrollable whatever it holds, so the pull
     * gesture always had something to travel through. A `LazyColumn` whose items all fit may not,
     * and Day view is where that happens: one task, and the grid and the strip are all there is.
     */
    @Test fun dayViewStillPullsToRefreshWhenNothingScrolls() {
        // One timed task and no overdue, so the day fits and the lazy list has nothing to scroll.
        runBlocking { timed("Porada", 10 * 60, 60) }
        showDayViewInACountingBox()

        rule.onNodeWithTag("screen-Today").performTouchInput { swipeDown() }
        rule.waitForIdle()

        assertEquals("a pull must ask for one sync", 1, asks)
    }

    /**
     * The overdue strip's rows. There is no banner node to look for any more - the strip is its
     * rows, each painting its own share of the tint - so "the strip is there" is a question about
     * the first row, and "the strip clears the grid" one about the last.
     */
    private fun strip() = rule.onAllNodesWithTag("grid-overdue-row")

    /**
     * The overdue strip builds only the rows it can show. It is the one place in Day view that can
     * grow without limit - the day's own blocks are bounded by the grid - so it is the one that
     * has to be lazy.
     */
    @Test fun aDayOfTwoHundredOverdueComposesOnlyWhatFits() {
        runBlocking { repeat(200) { repo.add("Task $it", work, today.minusDays(1), null, 4) } }
        // Not the grid: two hundred overdue rows are longer than the screen, so the grid below
        // them is never built. That is the whole claim, and waiting for it would hang.
        showDayView(settled = "grid-overdue-row")
        val composed = rule.onAllNodes(
            SemanticsMatcher("test tag matches task-<digits>") { node ->
                node.config.getOrNull(SemanticsProperties.TestTag)?.matches(Regex("""task-\d+""")) == true
            },
        ).fetchSemanticsNodes().size
        assertTrue("$composed of 200 rows were composed", composed in 1..40)
    }

    @Test fun aGapIsADashedSlotSayingHowLongItIs() {
        // 09:00-10:00 busy, so 10:00-20:00 is a ten-hour gap.
        runBlocking { timed("Porada", 9 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-slot-600").assertIsDisplayed()
        rule.onNodeWithTag("grid-slot-600").assertTextContains("10 h", substring = true)
        rule.onNodeWithTag("grid-slot-600").assertTextContains("drop a task here", substring = true)
    }

    @Test fun aGapShorterThanFifteenMinutesIsPlainSpace() {
        // 09:00-10:00 and 10:10-11:00: the ten minutes between are not worth offering.
        runBlocking {
            timed("Porada", 9 * 60, 60)
            timed("Druhá", 10 * 60 + 10, 50)
        }
        showDayView()

        rule.onAllNodesWithTag("grid-slot-600").assertCountEquals(0)
        rule.onNodeWithTag("grid-slot-660").assertIsDisplayed()
    }

    /** Review Focus 1: a day whose tasks are all untimed still has a grid and one whole gap. */
    @Test fun aDayOfUntimedTasksStillDrawsTheGrid() {
        runBlocking {
            untimed("Nakoupit na víkend")
            untimed("Přečíst kapitolu 4")
        }
        showDayView()

        rule.onNodeWithTag("grid-ruler").assertExists()
        rule.onNodeWithTag("grid-slot-480").assertIsDisplayed()
        rule.onNodeWithTag("grid-slot-480").assertTextContains("12 h", substring = true)
        rule.onAllNodesWithTag("grid-block-1").assertCountEquals(0)
    }

    @Test fun theDaysUntimedTasksAreChipsUnderTheGrid() {
        val a = runBlocking { untimed("Nakoupit na víkend") }
        val b = runBlocking { untimed("Přečíst kapitolu 4") }
        showDayView()

        rule.onNodeWithTag("anytime-strip").assertIsDisplayed()
        rule.onNodeWithTag("anytime-chip-$a").assertTextContains("Nakoupit na víkend")
        rule.onNodeWithTag("anytime-chip-$b").assertTextContains("Přečíst kapitolu 4")
        val grid = rule.onNodeWithTag("day-grid").getUnclippedBoundsInRoot()
        val strip = rule.onNodeWithTag("anytime-strip").getUnclippedBoundsInRoot()
        assertTrue("the strip is under the grid", strip.top >= grid.top)
    }

    /**
     * The spec's call: these are this day's untimed tasks, not every undated task in the app —
     * otherwise the Day view would show rows the List view does not, and most of the Inbox would
     * pour into a strip with no natural end.
     */
    @Test fun anUntimedTaskFromAnotherDayIsNotInTheStrip() {
        val here = runBlocking { untimed("Dnešní") }
        val elsewhere = runBlocking { untimed("Zítřejší", day = today.plusDays(1)) }
        val undated = runBlocking { repo.add("Někdy", work, null, null, 4) }
        showDayView()

        rule.onNodeWithTag("anytime-chip-$here").assertIsDisplayed()
        rule.onAllNodesWithTag("anytime-chip-$elsewhere").assertCountEquals(0)
        rule.onAllNodesWithTag("anytime-chip-$undated").assertCountEquals(0)
    }

    @Test fun tappingAnAnytimeChipOpensTheTask() {
        val id = runBlocking { untimed("Nakoupit") }
        showDayView()

        rule.onNodeWithTag("anytime-chip-$id").performClick()

        rule.waitUntil(timeoutMillis = 10_000) { opened == id }
        assertEquals(id, opened)
    }

    /** Overdue has no place on today's clock, and burying it is what Phase 3 was careful not to do. */
    @Test fun overdueSitsAboveTheGridAndNotInIt() {
        val id = runBlocking {
            val overdue = repo.add("Zaplatit nájem", work, today.minusDays(1), null, 4)
            timed("Porada", 10 * 60, 60)
            overdue
        }
        showDayView()

        // There is no banner node to ask any more: the strip is its rows, each painting its own
        // share of the tint, so the question "is the strip there" is asked of the first row.
        strip().assertCountEquals(1)
        strip()[0].assertIsDisplayed()
        // The row keeps its own tag and its own tick box, so it is asserted as a row rather than
        // as text on a container: each row is still tickable.
        rule.onNodeWithTag("task-$id").assertIsDisplayed()
        // The *last* row is the bottom of the strip, which is what must clear the grid.
        val bottom = strip()[strip().fetchSemanticsNodes().lastIndex].getUnclippedBoundsInRoot()
        val grid = rule.onNodeWithTag("day-grid").getUnclippedBoundsInRoot()
        assertTrue("$bottom is above $grid", bottom.bottom <= grid.top)
    }

    /**
     * The strip is the only other place in the app that draws a task row, so it carries the
     * gesture too. Swiped right with the default mapping, the task is completed and the row goes.
     */
    @Test fun aRowInTheOverdueStripSwipesToo() {
        val id = runBlocking { repo.add("Zaplatit nájem", work, today.minusDays(1), null, 4) }
        showDayView()
        strip()[0].assertIsDisplayed()

        rule.onNodeWithTag("task-$id").performTouchInput { swipeRight() }

        rule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { repo.getTask(id)?.done } == true
        }
        assertTrue("the swipe has to complete the task", runBlocking { repo.getTask(id)!!.done })
    }

    /**
     * The strip has no fold: its list simply shortens, and the row below moves up into the slot
     * the swiped one was drawn in. The gesture's state is remembered per slot, so without a key
     * per task that row inherits a settled-at-dismissed state and is drawn off the screen edge,
     * with the pill still in its place - a task that is still there and cannot be seen.
     */
    @Test fun aSwipeInTheOverdueStripLeavesTheRowBelowWhereItIs() {
        val first = runBlocking { repo.add("Zaplatit nájem", work, today.minusDays(2), null, 4) }
        val second = runBlocking { repo.add("Odvézt papír", work, today.minusDays(1), null, 4) }
        showDayView()
        strip()[0].assertIsDisplayed()

        val topOf = { id: Long -> rule.onNodeWithTag("task-$id").getUnclippedBoundsInRoot().top.value }
        val upper = if (topOf(first) <= topOf(second)) first else second
        val lower = if (upper == first) second else first

        rule.onNodeWithTag("task-$upper").performTouchInput { swipeRight() }
        rule.waitUntil(timeoutMillis = 10_000) { runBlocking { repo.getTask(upper)?.done } == true }
        rule.waitForIdle()

        rule.onAllNodesWithTag("swipe-pill").assertCountEquals(0)
        rule.onNodeWithTag("task-$lower").assertIsDisplayed()
    }

    @Test fun overdueIsAbsentOnADayThatIsNotToday() {
        runBlocking {
            repo.add("Zaplatit nájem", work, today.minusDays(1), null, 4)
            timed("Zítřejší", 10 * 60, 60, day = today.plusDays(1))
        }
        showDayView()
        // The control: the strip is drawn on today, so its absence below means something.
        strip()[0].assertIsDisplayed()

        rule.onNodeWithTag("day-${today.plusDays(1)}").performClick()

        rule.waitUntil(timeoutMillis = 10_000) {
            strip().fetchSemanticsNodes().isEmpty()
        }
    }

    /**
     * Phase 3 promised that hiding repeats never makes anything disappear silently, and in a grid
     * a hidden block would leave a hole that reads as free time.
     */
    @Test fun aHiddenRepeatKeepsItsBlockAndLeavesNoSlotThere() {
        val repeat = runBlocking {
            repo.add("Vynést koše", work, today, 9 * 60, 4, recurrence = "FREQ=DAILY", durationMinutes = 60)
        }
        showDayView()
        rule.onNodeWithTag("grid-block-$repeat").assertIsDisplayed()

        rule.onNodeWithTag("repeats-chip").performClick()

        awaitTag("folded-repeats")
        rule.onNodeWithTag("grid-block-$repeat").assertIsDisplayed()
        // The control: slots are being drawn at all, so the absence below means something.
        rule.onNodeWithTag("grid-slot-480").assertIsDisplayed()
        rule.onAllNodesWithTag("grid-slot-540").assertCountEquals(0)
    }

    @Test fun theFoldedRepeatsRowSitsBesideTheStrip() {
        runBlocking {
            repo.add("Vynést koše", work, today, 9 * 60, 4, recurrence = "FREQ=DAILY", durationMinutes = 60)
            untimed("Nakoupit")
        }
        showDayView()
        rule.onNodeWithTag("repeats-chip").performClick()
        awaitTag("folded-repeats")

        // The spec: it "moves down beside the Anytime strip", so the strip has to be what it sits
        // with — which also makes the strip the control for this assertion meaning anything.
        val folded = rule.onNodeWithTag("folded-repeats").getUnclippedBoundsInRoot()
        val strip = rule.onNodeWithTag("anytime-strip").getUnclippedBoundsInRoot()
        val grid = rule.onNodeWithTag("day-grid").getUnclippedBoundsInRoot()
        assertTrue("the folded row is below the grid", folded.top >= grid.bottom)
        assertTrue("and sits with the strip, not up in the grid", folded.top >= strip.top)
    }

    /** A guard, not a new behaviour: the folded row already worked and must go on working here. */
    @Test fun theFoldedRowStillCountsAndStillOpens() {
        val repeat = runBlocking {
            repo.add("Vynést koše", work, today, 9 * 60, 4, recurrence = "FREQ=DAILY", durationMinutes = 60)
        }
        showDayView()
        rule.onNodeWithTag("repeats-chip").performClick()
        awaitTag("folded-repeats")

        rule.onNodeWithTag("folded-repeats").performClick()

        rule.onNodeWithTag("task-$repeat").assertExists()
    }
}
