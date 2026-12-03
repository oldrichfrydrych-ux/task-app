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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.sound.SoundCue
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * One cue per tick, not one per row the tick touches.
 *
 * Completing a parent completes its subtasks too - the cascade lives in `TaskRepository.setDone` -
 * and the design is explicit that this is one completion to the ear, however many rows the
 * database rewrites. The cascade is in the repository and the sound is in the screen, which is
 * exactly what makes that true; this test is what would notice if a later change moved the cue
 * nearer the data.
 */
class TaskDetailSoundTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var tags: TagRepository
    private var work = 0L
    private var shown: TaskDetailViewModel? = null

    private val played = mutableListOf<Cue>()
    private val recorder = object : SoundCue {
        override fun play(cue: Cue) {
            played += cue
        }
    }

    private val zone = ZoneId.of("Europe/Prague")
    private val clock =
        Clock.fixed(LocalDate.of(2026, 12, 3).atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        tags = TagRepository(db.tagDao())
        work = lists.createList("Work", "#E85A4F")
    }

    @After fun close() {
        shown?.viewModelScope?.cancel()
        db.close()
    }

    private fun show(taskId: Long) {
        val viewModel = TaskDetailViewModel(taskId, repo, lists, tags).also { shown = it }
        rule.setContent {
            AppTheme {
                val hostState = remember { SnackbarHostState() }
                CompositionLocalProvider(
                    LocalSnackbarHostState provides hostState,
                    LocalSoundCue provides recorder,
                ) {
                    Scaffold(snackbarHost = { SnackbarHost(hostState) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TaskDetailScreen(viewModel = viewModel, onBack = {}, onOpenTask = {})
                        }
                    }
                }
            }
        }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("task-title-field")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun tickingAParentWithSubtasksPlaysDoneOnce() {
        val parent = runBlocking { repo.add("Parent", work, null, null, 4) }
        runBlocking { repo.add("First step", work, null, null, 4, parentTaskId = parent) }
        runBlocking { repo.add("Second step", work, null, null, 4, parentTaskId = parent) }
        show(parent)

        rule.onNodeWithTag("task-done").performClick()

        // The write is what proves the cascade ran: both subtasks are done, and the ear heard one
        // Hotovo, not three.
        rule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { repo.observeSubtasks(parent).first() }.all { it.done }
        }
        rule.runOnIdle { assertEquals(listOf(Cue.Done), played.toList()) }
    }
}
