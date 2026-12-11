package cz.olda.tasks.ui.task

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.data.focus.TaskRun
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.theme.AppTheme
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * What task detail says about focus: the time already recorded, whether a session on the task is
 * open, and the button that starts one.
 */
class TaskDetailFocusTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var tags: TagRepository
    private lateinit var focus: FocusRepository
    private var shown: TaskDetailViewModel? = null
    private var focusedTask: Long? = null

    private val minute = 60_000L
    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(LocalDate.of(2026, 12, 9).atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        tags = TagRepository(db.tagDao())
        val noBells = object : BellBooking {
            override fun book(atMillis: Long) = Unit
            override fun cancel() = Unit
        }
        focus = FocusRepository(db.focusSessionDao(), SettingsRepository(db.settingDao()), noBells, clock)
    }

    @After fun close() {
        shown?.viewModelScope?.cancel()
        db.close()
    }

    private suspend fun session(taskId: Long, start: Long, end: Long?) = db.focusSessionDao().insert(
        FocusSessionEntity(
            taskId = taskId, startedAt = start, endedAt = end, pausedAt = null,
            mode = FocusMode.STOPWATCH, plannedMillis = null,
        ),
    )

    private fun showScreen(taskId: Long) {
        val viewModel = TaskDetailViewModel(taskId, repo, lists, tags, focus.observeTaskFocus(taskId))
            .also { shown = it }
        rule.setContent {
            AppTheme {
                val hostState = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides hostState) {
                    Scaffold(snackbarHost = { SnackbarHost(hostState) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TaskDetailScreen(
                                viewModel = viewModel,
                                onBack = {},
                                onOpenTask = {},
                                onFocus = { focusedTask = it },
                            )
                        }
                    }
                }
            }
        }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("task-title-field")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun showCard(focus: TaskFocus, onFocus: () -> Unit = {}) {
        rule.setContent { AppTheme { TaskFocusCard(focus = focus, onFocus = onFocus) } }
    }

    @Test fun taskDetailShowsTheTotalAndTheRunningSessionSeparately() {
        val id = runBlocking {
            val task = repo.add("Write the report", lists.inboxId(), null, null, 4)
            session(task, clock.millis() - 3 * 60 * minute, clock.millis() - 3 * 60 * minute + 45 * minute)
            session(task, clock.millis() - 20 * minute, end = null)
            task
        }

        showScreen(id)

        rule.onNodeWithTag("task-focus-total").performScrollTo().assertTextContains("45 min", substring = true)
        rule.onNodeWithTag("task-focus-running").performScrollTo().assertIsDisplayed()
    }

    @Test fun aTaskWithNoSessionsSaysNothingIsTrackedAndHasNoRunningLine() {
        showCard(TaskFocus.None)

        rule.onNodeWithTag("task-focus-total").assertTextContains("Nothing tracked yet")
        rule.onNodeWithTag("task-focus-running").assertDoesNotExist()
    }

    @Test fun aPausedSessionSaysSoAndLeavesTheTotalAlone() {
        showCard(TaskFocus(90 * minute, TaskRun.Paused))

        rule.onNodeWithTag("task-focus-total").assertTextContains("1 h 30", substring = true)
        rule.onNodeWithTag("task-focus-running").assertTextContains("paused", substring = true, ignoreCase = true)
    }

    @Test fun theFocusButtonOpensFocusOnThisTaskAndIsBigEnoughToHit() {
        val id = runBlocking { repo.add("Write the report", lists.inboxId(), null, null, 4) }
        showScreen(id)

        rule.onNodeWithTag("task-focus-button").performScrollTo().assertHeightIsAtLeast(44.dp).performClick()

        assertEquals(id, focusedTask)
    }
}
