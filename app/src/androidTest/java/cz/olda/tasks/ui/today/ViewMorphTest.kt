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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import kotlinx.coroutines.cancel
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
 * `docs/design.md` asks for a morph rather than a cut: each row becomes its block. What a test can
 * hold the morph to is that it ends in the right view and that a task is never off screen on the
 * way — the spring itself is a look, not a behaviour.
 */
class ViewMorphTest {
    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or every assertion in this class that advances the
     * clock by hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private var work = 0L
    private var shown: TodayViewModel? = null
    private var opened: Long? = null
    private val host = SnackbarHostState()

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
        work = ListRepository(db.listDao(), db.groupDao(), db.headingDao()).createList("Práce", "#E85A4F")
    }

    @After fun close() {
        host.currentSnackbarData?.dismiss()
        shown?.viewModelScope?.cancel()
        db.close()
    }

    private fun show(animations: Boolean = true) {
        val viewModel = TodayViewModel(repo, clock, settings).also { shown = it }
        rule.setContent {
            AppTheme {
                val snackbars = remember { host }
                CompositionLocalProvider(
                    LocalSnackbarHostState provides snackbars,
                    LocalAnimationsEnabled provides animations,
                ) {
                    Scaffold(snackbarHost = { SnackbarHost(snackbars) }) { padding ->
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
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun gone(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()
    }

    @Test fun switchingToDayEndsWithTheGridShown() {
        runBlocking { repo.add("Porada", work, today, 10 * 60, 4, durationMinutes = 60) }
        show()

        rule.onNodeWithTag("view-day").performClick()

        awaitTag("day-grid")
        gone("today-rail")
    }

    @Test fun switchingBackEndsWithTheRowsShown() {
        val id = runBlocking { repo.add("Porada", work, today, 10 * 60, 4, durationMinutes = 60) }
        show()
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")

        rule.onNodeWithTag("view-list").performClick()

        awaitTag("task-$id")
        gone("day-grid")
    }

    /** The point of a morph rather than a cut: the task never leaves the screen. */
    @Test fun aTaskIsOnScreenThroughoutTheSwitch() {
        val id = runBlocking { repo.add("Porada", work, today, 10 * 60, 4, durationMinutes = 60) }
        show()
        awaitTag("task-$id")

        rule.onNodeWithTag("view-day").performClick()

        // Either its row or its block answers at every point; it is never neither.
        repeat(8) {
            val present = rule.onAllNodes(hasTestTag("task-$id")).fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodes(hasTestTag("grid-block-$id")).fetchSemanticsNodes().isNotEmpty()
            assertTrue("the task vanished mid-morph", present)
            rule.mainClock.advanceTimeBy(40L)
        }
        awaitTag("grid-block-$id")
    }

    /** The project's standing rule: with animations off, everything still works. */
    @Test fun withAnimationsOffTheSwitchStillChangesTheView() {
        runBlocking { repo.add("Porada", work, today, 10 * 60, 4, durationMinutes = 60) }
        show(animations = false)

        rule.onNodeWithTag("view-day").performClick()

        awaitTag("day-grid")
        gone("today-rail")
    }

    /**
     * The plan asked for this one and it was missed. A body fading in is drawn at a low alpha but
     * is otherwise an ordinary, tappable thing — so without a gate a tap during the switch lands
     * on a view the eye has not been given time to read.
     */
    @Test fun theArrivingBodyDoesNotTakeTapsWhileItIsInvisible() {
        val id = runBlocking { repo.add("Porada", work, today, 10 * 60, 4, durationMinutes = 60) }
        show()
        awaitTag("task-$id")
        rule.mainClock.autoAdvance = false

        rule.onNodeWithTag("view-day").performClick()
        // One frame in: the grid is composed but still fading.
        rule.mainClock.advanceTimeBy(16L)
        runCatching { rule.onNodeWithTag("grid-block-$id").performClick() }

        rule.mainClock.autoAdvance = true
        awaitTag("day-grid")
        assertTrue("a tap during the fade opened the task", opened == null)
    }

    @Test fun switchingTwiceQuicklyLandsOnTheSecondChoice() {
        runBlocking { repo.add("Porada", work, today, 10 * 60, 4, durationMinutes = 60) }
        show()

        rule.onNodeWithTag("view-day").performClick()
        rule.onNodeWithTag("view-list").performClick()

        awaitTag("today-rail")
        gone("day-grid")
    }
}
