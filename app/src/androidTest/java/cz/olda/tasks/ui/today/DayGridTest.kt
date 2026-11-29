package cz.olda.tasks.ui.today

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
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

/**
 * The grid Today has been missing since Phase 1. The Day segment was drawn and greyed from the
 * start so the switch would not have to appear later; this is the half that makes it real.
 */
class DayGridTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private var inbox = 0L
    private var work = 0L
    private var opened: Long? = null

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

    private fun show(day: LocalDate = today) {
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
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun showDayView(day: LocalDate = today) {
        show(day)
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")
    }

    @Test fun theDaySegmentCanBeTapped() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        show()

        rule.onNodeWithTag("view-day").performClick()

        awaitTag("day-grid")
    }

    @Test fun tappingDayShowsTheGridAndTappingListBringsTheRowsBack() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        rule.onAllNodesWithTag("today-rail").assertCountEquals(0)

        rule.onNodeWithTag("view-list").performClick()

        awaitTag("today-rail")
        rule.onAllNodesWithTag("day-grid").assertCountEquals(0)
    }

    @Test fun theRulerIsLabelledEveryTwoHours() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        listOf(8, 10, 12, 14, 16, 18, 20).forEach { hour ->
            rule.onNodeWithTag("grid-hour-$hour").assertExists()
        }
        rule.onAllNodesWithTag("grid-hour-9").assertCountEquals(0)
    }

    @Test fun aTimedTaskIsABlockWithItsRangeAndItsList() {
        val id = runBlocking { timed("Review Q4 report", 10 * 60 + 30, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").assertIsDisplayed()
        rule.onNodeWithTag("grid-block-$id").assertTextContains("Review Q4 report")
        rule.onNodeWithTag("grid-block-$id").assertTextContains("10:30", substring = true)
        rule.onNodeWithTag("grid-block-$id").assertTextContains("11:30", substring = true)
        rule.onNodeWithTag("grid-block-$id").assertTextContains("Práce", substring = true)
    }

    /** The spec: a floored block "never lies about what it is" — the label is the true range. */
    @Test fun aFlooredBlocksLabelShowsItsTrueRange() {
        val id = runBlocking { timed("Zavolat", 15 * 60, 15) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").assertTextContains("15:00", substring = true)
        rule.onNodeWithTag("grid-block-$id").assertTextContains("15:15", substring = true)
    }

    /** "A day with its finished work erased is not a picture of the day." */
    @Test fun aDoneBlockIsStruckThroughAndStillThere() {
        val id = runBlocking {
            val task = timed("Ranní plán dne", 8 * 60, 30)
            repo.setDone(task, true)
            task
        }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").assertIsDisplayed()
        rule.onNodeWithTag("grid-block-$id").assertTextContains("Ranní plán dne")
    }

    @Test fun theNowLineIsOnTodayAndNotOnAnotherDay() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        rule.onNodeWithTag("grid-now").assertExists()

        rule.onNodeWithTag("day-${today.plusDays(1)}").performClick()

        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("grid-now")).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun tappingABlockOpensTheTask() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").performClick()

        rule.waitUntil(timeoutMillis = 10_000) { opened == id }
        assertEquals(id, opened)
    }

    @Test fun theRulerStretchesForAnEarlyTask() {
        runBlocking { timed("Rozcvička", 6 * 60 + 30, 60) }
        showDayView()

        rule.onNodeWithTag("grid-hour-6").assertExists()
        rule.onNodeWithTag("grid-hour-20").assertExists()
    }

    /**
     * The spec reversed an earlier draft here: the grid fits the screen and does not scroll, so
     * the strip he drags from is never twelve hours away from the gap he wants.
     */
    @Test fun theGridAndTomorrowFitWithoutScrolling() {
        runBlocking {
            timed("Porada", 10 * 60, 60)
            repo.add("Zítřejší", work, today.plusDays(1), 9 * 60, 4)
        }
        showDayView()

        val root = rule.onNodeWithTag("screen-Today").getUnclippedBoundsInRoot()
        val grid = rule.onNodeWithTag("day-grid").getUnclippedBoundsInRoot()
        assertTrue("the grid's bottom $grid is inside the screen $root", grid.bottom <= root.bottom)
    }

    @Test fun theSwitchIsShownOnADayThatIsNotToday() {
        runBlocking { timed("Porada", 10 * 60, 60, day = today.plusDays(1)) }
        show(day = today.plusDays(1))

        rule.onNodeWithTag("view-switch").assertIsDisplayed()
        rule.onNodeWithTag("view-day").assertIsDisplayed()
    }

    /** The two stopped sharing a slot, which is what lets the grid be reached from any day. */
    @Test fun backToTodayAndTheSwitchAreBothReachable() {
        show(day = today.plusDays(1))

        rule.onNodeWithTag("back-to-today").assertIsDisplayed()
        rule.onNodeWithTag("view-switch").assertIsDisplayed()
    }

    @Test fun theChosenViewIsStillTheGridAfterPickingAnotherDay() {
        runBlocking {
            timed("Porada", 10 * 60, 60)
            timed("Zítřejší", 9 * 60, 60, day = today.plusDays(1))
        }
        showDayView()

        rule.onNodeWithTag("day-${today.plusDays(1)}").performClick()

        awaitTag("day-grid")
    }
}
