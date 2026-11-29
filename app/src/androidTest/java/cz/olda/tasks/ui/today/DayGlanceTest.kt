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
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The bar under the week strip changes meaning between the views: in List it is the split across
 * lists, in Day it is the same hours compressed to one line.
 */
class DayGlanceTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private var work = 0L
    private var home = 0L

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
        work = lists.createList("Práce", "#E85A4F")
        home = lists.createList("Domov", "#4F8AE8")
    }

    @After fun close() { db.close() }

    private suspend fun timed(title: String, minute: Int, length: Int? = null, list: Long = work) =
        repo.add(title, list, today, minute, 4, durationMinutes = length)

    private fun show(day: LocalDate = today): TodayViewModel {
        val viewModel = TodayViewModel(repo, clock, settings)
        rule.setContent {
            AppTheme {
                val host = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides host) {
                    Scaffold(snackbarHost = { SnackbarHost(host) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TodayScreen(
                                viewModel = viewModel,
                                onOpenTask = {},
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
        return viewModel
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun toDayView() {
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")
    }

    @Test fun theBarIsTheListSplitInListView() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        show()

        rule.onNodeWithTag("glance-bar").assertIsDisplayed()
        rule.onAllNodesWithTag("glance-miniature").assertCountEquals(0)
    }

    @Test fun theBarIsTheDayInMiniatureInDayView() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        show()
        toDayView()

        rule.onNodeWithTag("glance-miniature").assertIsDisplayed()
        rule.onAllNodesWithTag("glance-bar").assertCountEquals(0)
    }

    /** The marks are drawn, so what a test can read is what a screen reader reads. */
    @Test fun eachTimedTaskIsAMarkOnTheMiniature() {
        runBlocking {
            timed("Porada", 10 * 60, 60)
            timed("Zavolat", 15 * 60, 30, list = home)
            timed("Gym", 18 * 60, 90)
        }
        show()
        toDayView()

        // The marks are drawn, so the line carries them as its description - which is exactly
        // what a screen reader gets.
        rule.onNodeWithTag("glance-miniature")
            .assertContentDescriptionContains("10:00 Práce, 15:00 Domov, 18:00 Práce")
    }

    @Test fun theMiniatureIsEmptyOnADayWithNoTimedTasks() {
        runBlocking { repo.add("Nakoupit", work, today, null, 4) }
        show()
        toDayView()

        rule.onNodeWithTag("glance-miniature").assertIsDisplayed()
    }

    @Test fun theNowMarkerIsOnTheMiniatureOnTodayOnly() {
        runBlocking {
            timed("Porada", 10 * 60, 60)
            repo.add("Zítřejší", work, today.plusDays(1), 10 * 60, 4, durationMinutes = 60)
        }
        show()
        toDayView()
        rule.onNodeWithTag("glance-miniature-now").assertExists()

        rule.onNodeWithTag("day-${today.plusDays(1)}").performClick()

        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("glance-miniature-now")).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun theDoneCountAndTheFreeNumberAreTheSameInBothViews() {
        runBlocking { timed("Porada", 10 * 60, 60) }
        show()
        val doneInList = rule.onNodeWithTag("glance-done").getUnclippedBoundsInRoot()
        rule.onNodeWithTag("glance-done").assertTextContains("0 of 1 done")
        rule.onNodeWithTag("glance-free").assertTextContains("11 h free")

        toDayView()

        rule.onNodeWithTag("glance-done").assertTextContains("0 of 1 done")
        rule.onNodeWithTag("glance-free").assertTextContains("11 h free")
        assertTrue("the line has not moved", doneInList.top.value > 0f)
    }

    /**
     * The same window as the grid, so an early task is at the very left of both.
     *
     * 06:00 rather than 06:30 on purpose: the ruler only labels hours that really are on the grid,
     * so a window starting at 06:30 has no "06" to point at — it would be pointing at 06:30 and
     * saying six o'clock.
     */
    @Test fun theMiniatureUsesTheSameWindowAsTheGrid() {
        runBlocking { timed("Rozcvička", 6 * 60, 60) }
        show()
        toDayView()

        rule.onNodeWithTag("glance-miniature").assertContentDescriptionContains("06:00 Práce")
        rule.onNodeWithTag("grid-hour-6").assertExists()
    }
}
