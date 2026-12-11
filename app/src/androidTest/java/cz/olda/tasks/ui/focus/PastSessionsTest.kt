package cz.olda.tasks.ui.focus

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.theme.AppTheme
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The record he can put right by hand: the list of what is over, the editor behind each row, and
 * the Add button for what was never timed. The first test draws the list from values alone; the rest
 * run the real focus screen on an in-memory database, because what matters about a correction is the
 * row it leaves behind.
 */
@RunWith(AndroidJUnit4::class)
class PastSessionsTest {

    @get:Rule
    val compose = createComposeRule()

    private val minute = 60_000L
    private val zone = ZoneOffset.UTC

    /** Thursday 10 December 2026, 18:00 UTC: the moment every test believes it is. */
    private val now = at(10, 18, 0)

    private fun at(day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(2026, 12, day, hour, minute).toInstant(zone).toEpochMilli()

    private fun text(id: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    /** What the snackbar says about [count] discarded sessions, in that count's own plural form. */
    private fun discardedMessage(count: Int): String = InstrumentationRegistry.getInstrumentation()
        .targetContext.resources.getQuantityString(R.plurals.focus_past_discarded, count, count)

    private lateinit var db: AppDatabase
    private lateinit var focus: FocusRepository
    private lateinit var viewModel: FocusViewModel

    private object NoBell : BellBooking {
        override fun book(atMillis: Long) = Unit
        override fun cancel() = Unit
    }

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        val clock = Clock.fixed(Instant.ofEpochMilli(now), zone)
        val settings = SettingsRepository(db.settingDao())
        focus = FocusRepository(db.focusSessionDao(), settings, NoBell, clock)
        viewModel = FocusViewModel(focus, TaskRepository(db.taskDao(), clock, focus), settings, clock)
    }

    @After fun close() {
        // The ViewModel's scope is still reading when the test ends; see FocusViewModelTest.
        viewModel.viewModelScope.cancel()
        db.close()
    }

    private suspend fun newTask(title: String): Long = db.taskDao().insert(
        TaskEntity(title = title, titleNormalised = title.lowercase(), notesNormalised = "", listId = 1),
    )

    private suspend fun closedSession(
        startedAt: Long,
        endedAt: Long,
        taskId: Long? = null,
        pausedMillis: Long = 0,
    ): Long = db.focusSessionDao().insert(
        FocusSessionEntity(
            taskId = taskId, startedAt = startedAt, endedAt = endedAt, pausedAt = null,
            pausedMillis = pausedMillis, mode = FocusMode.STOPWATCH, plannedMillis = null,
        ),
    )

    /**
     * An **open** session, paused, old enough that the forgotten panel offers its three ways out.
     * Forgotten and paused at once is reachable: `isForgotten` reads elapsed time, so eleven hours
     * less a two-hour pause is still well past the threshold.
     */
    private suspend fun forgottenPausedSession(
        startedAt: Long,
        pausedAt: Long,
        pausedMillis: Long,
    ): Long = db.focusSessionDao().insert(
        FocusSessionEntity(
            taskId = null, startedAt = startedAt, endedAt = null, pausedAt = pausedAt,
            pausedMillis = pausedMillis, mode = FocusMode.STOPWATCH, plannedMillis = null,
        ),
    )

    private suspend fun rows() = db.focusSessionDao().observeBetween(0, Long.MAX_VALUE).first()

    /** Flipped by a test to take the screen out of composition, as a rotation does. */
    private val onScreen = mutableStateOf(true)

    /** The shell's one snackbar host, which the discard's Undo is shown in. */
    private val snackbars = SnackbarHostState()

    /** The screen with that host beside it. */
    private fun showContent() {
        compose.setContent {
            AppTheme {
                CompositionLocalProvider(LocalSnackbarHostState provides snackbars) {
                    Box {
                        if (onScreen.value) FocusScreen(viewModel)
                        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
    }

    private fun showFocusScreen() {
        showContent()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun typeInto(tag: String, value: String) {
        compose.onNodeWithTag(tag).performTextReplacement(value)
    }

    // --- the list ---

    @Test fun thePastSessionsListGroupsByDayAndShowsEachLength() {
        val sessions = listOf(
            PastSession(1, at(10, 13, 10), at(10, 14, 30), taskTitle = null, listColorHex = null),
            PastSession(2, at(10, 9, 0), at(10, 9, 45), taskTitle = "Write report", listColorHex = "#E07B39"),
            PastSession(3, at(9, 20, 0), at(9, 20, 25), taskTitle = "Call Pavel", listColorHex = null),
            // Worked 40 of its 55 minutes: the list says what the statistics count.
            PastSession(4, at(3, 10, 0), at(3, 10, 55), taskTitle = null, listColorHex = null, pausedMillis = 15 * minute),
        )
        compose.setContent {
            AppTheme {
                PastSessions(
                    sessions = sessions, onEdit = {}, onDiscard = {}, onAdd = {},
                    zone = zone, today = LocalDate.of(2026, 12, 10),
                )
            }
        }
        compose.onNodeWithTag("focus-past").assertIsDisplayed()

        compose.onNodeWithText(text(R.string.today)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.focus_past_yesterday)).assertIsDisplayed()
        compose.onNodeWithText(LocalDate.of(2026, 12, 3).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
            .assertIsDisplayed()

        compose.onNodeWithTag("focus-past-length-1").assertTextEquals("1 h 20")
        compose.onNodeWithTag("focus-past-length-2").assertTextEquals("45 min")
        compose.onNodeWithTag("focus-past-length-3").assertTextEquals("25 min")
        compose.onNodeWithTag("focus-past-length-4").assertTextEquals("40 min")
        compose.onNodeWithText(text(R.string.focus_past_range, "09:00", "09:45")).assertIsDisplayed()
        compose.onNodeWithText("Write report").assertIsDisplayed()

        // Day headings are the only three: two sessions on the 10th share one.
        compose.onAllNodesWithTag("focus-past-day").assertCountEquals(3)
        // A control a thumb has to hit is never smaller than 44 dp, on a row nor on Add.
        compose.onNodeWithTag("focus-past-discard-1").assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        compose.onNodeWithTag("focus-past-row-1").assertHeightIsAtLeast(44.dp)
        compose.onNodeWithTag("focus-past-add").assertHeightIsAtLeast(44.dp)
    }

    // --- correcting ---

    /**
     * A corrected span keeps the pauses the row really took, and the editor says it has them: he
     * types a span, never a worked time, and a figure he cannot check must not grow on its own.
     */
    @Test fun aSessionsStartAndEndCanBeCorrectedAndItsPausesSurvive() = runBlocking<Unit> {
        val task = newTask("Write report")
        val id = closedSession(at(10, 9, 0), at(10, 9, 45), taskId = task, pausedMillis = 5 * minute)
        showFocusScreen()

        compose.onNodeWithTag("focus-past-length-$id").assertTextEquals("40 min")
        compose.onNodeWithTag("focus-past-row-$id").performClick()
        compose.onNodeWithTag("focus-editor-pauses")
            .assertTextEquals(text(R.string.focus_editor_pauses_kept, "5 min"))
        typeInto("focus-editor-start", "2026-12-10 08:30")
        typeInto("focus-editor-end", "2026-12-10 09:50")
        compose.onNodeWithTag("focus-editor-save").performClick()

        compose.waitUntil(5_000) { runBlocking { rows().single().startedAt } == at(10, 8, 30) }
        val row = rows().single()
        assertEquals(at(10, 9, 50), row.endedAt)
        assertEquals("the task came along", task, row.taskId)
        assertEquals("the pause he took is not his to lose", 5 * minute, row.pausedMillis)
        compose.onNodeWithTag("focus-past-length-$id").assertTextEquals("1 h 15")
        compose.onAllNodesWithTag("focus-editor-save").assertCountEquals(0)
    }

    /**
     * **"Type when it ended" must name the pause it is really going to keep.**
     *
     * `typeTheEnd` showed `session.pausedMillis`, which leaves out the pause still **open**, while
     * `correct` folds that open stretch in. So the dialog said "2 h" over a record that was about to
     * keep 2 h 10 m. The saved figure was right either way - it is the number shown to him that was
     * short, and a screen that disagrees with itself is how he learns not to trust the totals.
     */
    @Test fun typingTheEndOfAPausedSessionNamesThePauseItWillReallyKeep() = runBlocking<Unit> {
        // Eleven hours old, two of them already paused, and paused again ten minutes ago.
        forgottenPausedSession(at(10, 7, 0), pausedAt = at(10, 17, 50), pausedMillis = 2 * 60 * minute)
        showContent()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("focus-forgotten").fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithTag("focus-fix-${FocusFix.TypeTheEnd.name}").performClick()

        compose.onNodeWithTag("focus-editor-pauses")
            .assertTextEquals(text(R.string.focus_editor_pauses_kept, "2 h 10"))
    }

    /** The one case where the pauses cannot be kept is the one case the editor has to warn about. */
    @Test fun aSpanTypedShorterThanThePausesWarnsBeforeSaving() = runBlocking<Unit> {
        val id = closedSession(at(10, 9, 0), at(10, 9, 45), pausedMillis = 30 * minute)
        showFocusScreen()

        compose.onNodeWithTag("focus-past-row-$id").performClick()
        typeInto("focus-editor-end", "2026-12-10 09:20")

        compose.onNodeWithTag("focus-editor-pauses")
            .assertTextEquals(text(R.string.focus_editor_pauses_dropped, "30 min"))
    }

    @Test fun anEndBeforeItsStartIsRefusedWithAReason() = runBlocking<Unit> {
        val id = closedSession(at(10, 9, 0), at(10, 9, 45))
        val before = rows().single()
        showFocusScreen()

        compose.onNodeWithTag("focus-past-row-$id").performClick()
        typeInto("focus-editor-end", "2026-12-10 08:00")
        compose.onNodeWithTag("focus-editor-save").performClick()

        compose.onNodeWithTag("focus-editor-error").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.focus_editor_end_before_start)).assertIsDisplayed()
        // The editor is still open for him to put it right, and nothing was written.
        compose.onNodeWithTag("focus-editor-save").assertIsDisplayed()
        assertEquals(before, rows().single())
    }

    // --- adding ---

    @Test fun aForgottenSessionCanBeAddedByHandForATask() = runBlocking<Unit> {
        val task = newTask("Write report")
        newTask("Water the plants")
        showFocusScreen()

        compose.onNodeWithTag("focus-past-add").performClick()
        compose.onNodeWithTag("focus-editor-task-search").performTextInput("report")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("focus-editor-task-$task").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithTag("focus-editor-task-${task + 1}").assertCountEquals(0)
        compose.onNodeWithTag("focus-editor-task-$task").performClick()
        typeInto("focus-editor-start", "2026-12-10 10:00")
        typeInto("focus-editor-end", "2026-12-10 10:40")
        compose.onNodeWithTag("focus-editor-save").performClick()

        compose.waitUntil(5_000) { runBlocking { rows().size } == 1 }
        val row = rows().single()
        assertEquals(task, row.taskId)
        assertEquals(at(10, 10, 0), row.startedAt)
        assertEquals(at(10, 10, 40), row.endedAt)
        assertEquals(40 * minute, db.focusSessionDao().closedMillisForTask(task))
        compose.onNodeWithTag("focus-past-length-${row.id}").assertTextEquals("40 min")
    }

    // --- discarding ---

    @Test fun discardingASessionRemovesItFromTheTotals() = runBlocking<Unit> {
        val task = newTask("Write report")
        val keep = closedSession(at(10, 9, 0), at(10, 9, 45), taskId = task)
        val drop = closedSession(at(10, 11, 0), at(10, 11, 30), taskId = task)
        assertEquals(75 * minute, db.focusSessionDao().closedMillisForTask(task))
        showFocusScreen()

        compose.onNodeWithTag("focus-past-discard-$drop").performClick()

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("focus-past-row-$drop").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(listOf(keep), rows().map { it.id })
        assertEquals(45 * minute, db.focusSessionDao().closedMillisForTask(task))
        compose.onNodeWithTag("focus-past-row-$keep").assertIsDisplayed()
    }

    // --- what a correction must not do, and what discarding must allow back ---

    /** He opens a row to fix a name; the 40 minutes it is worth must not become 45. */
    @Test fun changingOnlyTheTaskKeepsThePauseAndTheWorkedTime() = runBlocking<Unit> {
        val first = newTask("Write report")
        val second = newTask("Call Pavel")
        val id = closedSession(at(10, 9, 0), at(10, 9, 45), taskId = first, pausedMillis = 5 * minute)
        showFocusScreen()

        compose.onNodeWithTag("focus-past-row-$id").performClick()
        compose.onNodeWithTag("focus-editor-task-search").performTextInput("pavel")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("focus-editor-task-$second").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("focus-editor-task-$second").performClick()
        compose.onNodeWithTag("focus-editor-save").performClick()

        compose.waitUntil(5_000) { runBlocking { rows().single().taskId } == second }
        val row = rows().single()
        assertEquals(at(10, 9, 0), row.startedAt)
        assertEquals(at(10, 9, 45), row.endedAt)
        assertEquals("the pause was thrown away", 5 * minute, row.pausedMillis)
        assertEquals(40 * minute, db.focusSessionDao().closedMillisForTask(second))
        compose.onNodeWithTag("focus-past-length-$id").assertTextEquals("40 min")
    }

    @Test fun aDiscardedSessionComesBackWithItsPauseWhenUndoIsTapped() = runBlocking<Unit> {
        val task = newTask("Write report")
        val id = closedSession(at(10, 9, 0), at(10, 9, 45), taskId = task, pausedMillis = 5 * minute)
        val before = rows().single()
        showFocusScreen()

        compose.onNodeWithTag("focus-past-discard-$id").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(discardedMessage(1)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text(R.string.undo)).performClick()

        compose.waitUntil(5_000) { runBlocking { rows().size } == 1 }
        assertEquals("not the row it was", before, rows().single())
        compose.onNodeWithTag("focus-past-length-$id").assertTextEquals("40 min")
    }

    /**
     * The row is gone from the table the moment the bin is tapped, so the way back must not hang on
     * the screen staying up: a tab switch or a rotation inside the window costs the message, not the record.
     */
    @Test fun anUndoOutlivesTheScreenLeavingAndComingBack() = runBlocking<Unit> {
        val id = closedSession(at(10, 9, 0), at(10, 9, 45), pausedMillis = 5 * minute)
        val before = rows().single()
        showFocusScreen()

        compose.onNodeWithTag("focus-past-discard-$id").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text(R.string.undo)).fetchSemanticsNodes().isNotEmpty() }
        onScreen.value = false
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isEmpty() }
        onScreen.value = true
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text(R.string.undo)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.undo)).performClick()

        compose.waitUntil(5_000) { runBlocking { rows().size } == 1 }
        assertEquals(before, rows().single())
    }

    /** Clearing two junk rows in a row is the obvious gesture; the second must not eat the first's undo. */
    @Test fun twoDiscardsInARowCanBothBeUndone() = runBlocking<Unit> {
        val first = closedSession(at(10, 9, 0), at(10, 9, 45))
        val second = closedSession(at(10, 11, 0), at(10, 11, 30))
        val before = rows()
        showFocusScreen()

        compose.onNodeWithTag("focus-past-discard-$first").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("focus-past-row-$first").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("focus-past-discard-$second").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("focus-past-row-$second").fetchSemanticsNodes().isEmpty() }
        // And the one message says so in the plural, rather than still claiming one session.
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(discardedMessage(2)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text(R.string.undo)).performClick()

        compose.waitUntil(5_000) { runBlocking { rows().size } == 2 }
        assertEquals(before, rows())
    }

    /**
     * The host serves one message at a time, so a snackbar already up elsewhere used to be able to
     * keep the offer queued until the hold ran out - and then it was never shown at all: the row
     * gone, and nothing ever said about it. Nothing on this screen is more urgent than this offer.
     */
    @Test fun theOfferIsShownEvenWithAnotherSnackbarAlreadyUp() = runBlocking<Unit> {
        val id = closedSession(at(10, 9, 0), at(10, 9, 45), pausedMillis = 5 * minute)
        val before = rows().single()
        showFocusScreen()
        val busy = MainScope()
        busy.launch { snackbars.showSnackbar("Busy", duration = SnackbarDuration.Indefinite) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Busy").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithTag("focus-past-discard-$id").performClick()

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(discardedMessage(1)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text(R.string.undo)).performClick()
        compose.waitUntil(5_000) { runBlocking { rows().size } == 1 }
        assertEquals("not the row it was", before, rows().single())
        busy.cancel()
    }

    // --- the forgotten session's third way out ---

    @Test fun typingTheEndOfAForgottenSessionClosesItAtThatTime() = runBlocking<Unit> {
        val task = newTask("Write report")
        val id = db.focusSessionDao().insert(
            FocusSessionEntity(
                taskId = task, startedAt = at(10, 8, 0), endedAt = null, pausedAt = null,
                mode = FocusMode.STOPWATCH, plannedMillis = null,
            ),
        )
        showContent()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("focus-forgotten").fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithTag("focus-fix-TypeTheEnd").performClick()
        typeInto("focus-editor-end", "2026-12-10 12:15")
        compose.onNodeWithTag("focus-editor-save").performClick()

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty()
        }
        val row = rows().single()
        assertEquals(id, row.id)
        assertEquals(at(10, 12, 15), row.endedAt)
        assertEquals(task, row.taskId)
        assertNull(db.focusSessionDao().observeRunning().first())
        assertEquals(255 * minute, db.focusSessionDao().closedMillisForTask(task))
    }
}
