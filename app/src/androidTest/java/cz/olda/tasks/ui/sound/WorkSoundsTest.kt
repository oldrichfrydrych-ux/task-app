package cz.olda.tasks.ui.sound

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.components.ConfirmDeleteDialog
import cz.olda.tasks.ui.quickadd.QuickAddSheet
import cz.olda.tasks.ui.quickadd.QuickAddViewModel
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.today.TodayScreen
import cz.olda.tasks.ui.today.TodayViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The three sounds that are not a completion: Přidáno when a task is saved, Smazáno when a delete
 * is confirmed, and the block's landing when one is dropped in the Day grid.
 *
 * Also what stays silent, which is the harder half: a cancelled delete, and a resize. The design
 * gives the grid one sound, not two — a block landing somewhere new is a decision, while making
 * one longer is an adjustment — and a dialog that was dismissed did nothing at all.
 */
class WorkSoundsTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var tasks: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var tags: TagRepository
    private lateinit var settings: SettingsRepository
    private var work = 0L

    private val played = mutableListOf<Cue>()
    private val recorder = object : SoundCue {
        override fun play(cue: Cue) {
            played += cue
        }
    }

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 11, 23)
    private val clock = Clock.fixed(today.atTime(14, 10).atZone(zone).toInstant(), zone)

    private val host = SnackbarHostState()
    private var shown: TodayViewModel? = null

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        tasks = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        tags = TagRepository(db.tagDao())
        settings = SettingsRepository(db.settingDao())
        work = lists.createList("Práce", "#E85A4F")
    }

    /** The same teardown order the Day view's own tests need; see DayDragTest for why. */
    @After fun close() {
        host.currentSnackbarData?.dismiss()
        shown?.viewModelScope?.cancel()
        Thread.sleep(300)
        db.close()
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    // --- Přidáno -------------------------------------------------------------------------------

    @Test fun savingFromQuickAddPlaysAdd() {
        val viewModel = QuickAddViewModel(tasks, lists, tags, clock)
        rule.setContent {
            AppTheme {
                CompositionLocalProvider(LocalSoundCue provides recorder) {
                    QuickAddSheet(onDismiss = {}, viewModel = viewModel)
                }
            }
        }
        rule.waitUntil(timeoutMillis = 30_000) { viewModel.state.value.lists.isNotEmpty() }

        rule.onNodeWithTag("quick-add-field").performTextInput("Zalít kytky")
        rule.onNodeWithTag("quick-add-save").performClick()

        rule.waitUntil(timeoutMillis = 10_000) { played.isNotEmpty() }
        assertEquals(listOf(Cue.Add), played.toList())
    }

    // --- Smazáno -------------------------------------------------------------------------------

    private fun showDeleteDialog(): BooleanArray {
        val answered = booleanArrayOf(false, false)
        rule.setContent {
            AppTheme {
                CompositionLocalProvider(LocalSoundCue provides recorder) {
                    ConfirmDeleteDialog(
                        title = "Smazat úkol?",
                        message = "Zmizí i s podúkoly.",
                        onConfirm = { answered[0] = true },
                        onDismiss = { answered[1] = true },
                    )
                }
            }
        }
        awaitTag("delete-confirm")
        return answered
    }

    @Test fun confirmingADeleteDialogPlaysDelete() {
        val answered = showDeleteDialog()

        rule.onNodeWithTag("delete-confirm").performClick()

        rule.runOnIdle {
            assertEquals("the delete itself still ran", true, answered[0])
            assertEquals(listOf(Cue.Delete), played.toList())
        }
    }

    @Test fun cancellingADeleteDialogPlaysNothing() {
        val answered = showDeleteDialog()

        rule.onNodeWithTag("delete-cancel").performClick()

        rule.runOnIdle {
            assertEquals("the dialog was dismissed", true, answered[1])
            assertEquals(emptyList<Cue>(), played.toList())
        }
    }

    // --- Dopad bloku ---------------------------------------------------------------------------

    private fun showDayView() {
        val viewModel = TodayViewModel(tasks, clock, settings).also { shown = it }
        rule.setContent {
            AppTheme {
                CompositionLocalProvider(
                    LocalSnackbarHostState provides host,
                    LocalSoundCue provides recorder,
                ) {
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
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")
    }

    private fun timed(title: String, minute: Int, length: Int? = null) =
        runBlocking { tasks.add(title, work, today, minute, 4, durationMinutes = length) }

    /** The grid's own drag: lift past the long press, travel, let go. See DayDragTest. */
    private fun dragTo(tag: String, minute: Int) {
        val body = rule.onNodeWithTag("grid-body").getUnclippedBoundsInRoot()
        val from = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        val hourDp = (body.bottom - body.top) / ((20 * 60 - 8 * 60) / 60f)
        val wantedDp = body.top + hourDp * ((minute - 8 * 60) / 60f)
        val travelPx = with(rule.density) { (wantedDp - from.top).toPx() }
        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX, 2f))
            moveBy(Offset(0f, 1f), delayMillis = 700)
            moveBy(Offset(0f, travelPx))
            up()
        }
    }

    @Test fun droppingABlockInTheGridPlaysDrop() {
        val id = timed("Porada", 10 * 60, 60)
        showDayView()

        dragTo("grid-block-$id", 15 * 60)

        rule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { tasks.getTask(id) }?.dueMinute == 15 * 60
        }
        assertEquals(listOf(Cue.Drop), played.toList())
    }

    /** The lower edge dragged, with no pause first - a pause would lift the block instead. */
    @Test fun resizingABlockPlaysNothing() {
        val id = timed("Porada", 10 * 60, 60)
        showDayView()

        val body = rule.onNodeWithTag("grid-body").getUnclippedBoundsInRoot()
        val edge = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot().bottom
        val hourDp = (body.bottom - body.top) / ((20 * 60 - 8 * 60) / 60f)
        val wantedDp = body.top + hourDp * ((12 * 60 - 8 * 60) / 60f)
        val travelPx = with(rule.density) { (wantedDp - edge).toPx() }
        rule.onNodeWithTag("grid-block-$id-resize").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, travelPx / 4f)) }
            up()
        }

        // The exact landing minute depends on the phone's screen, so the write is what is waited
        // for, not a particular length - the same assertion DayResizeTest makes.
        rule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { tasks.getTask(id) }?.durationMinutes != 60
        }
        assertEquals(emptyList<Cue>(), played.toList())
    }
}
