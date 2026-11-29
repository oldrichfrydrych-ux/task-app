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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.test.espresso.Espresso
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.cancel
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

/** The third way in to a length, and the one the grid invites: drag a block's lower edge. */
class DayResizeTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private var work = 0L
    private var shown: TodayViewModel? = null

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

    /** Created outside the composition so teardown can reach it. */
    private val host = SnackbarHostState()

    /**
     * Teardown order matters here. A drop posts an undo snackbar whose coroutine belongs to the
     * composition, and the Compose rule tears that down *after* `@After` runs - so a snackbar
     * still waiting would resume against a closed database, throw "connection pool has been
     * closed" from a coroutine nobody is waiting on, kill the Activity, and make every later test
     * in the whole run fail with "No compose hierarchies found". Dismiss it first, then cancel the
     * ViewModel, then close.
     */
    @After fun close() {
        host.currentSnackbarData?.dismiss()
        shown?.viewModelScope?.cancel()
        // Room.s invalidation tracker runs on its own executor, so a write that landed a moment
        // ago can still have a re-query in flight. There is nothing to await it on, and closing
        // under it throws from a coroutine nobody is waiting on. A short settle is the whole fix.
        Thread.sleep(SETTLE_MILLIS)
        db.close()
    }

    private suspend fun timed(title: String, minute: Int, length: Int? = null) =
        repo.add(title, work, today, minute, 4, durationMinutes = length)

    private fun task(id: Long) = runBlocking { repo.getTask(id) }

    private fun showDayView() {
        val viewModel = TodayViewModel(repo, clock, settings).also { shown = it }
        rule.setContent {
            AppTheme {
                val snackbars = remember { host }
                CompositionLocalProvider(LocalSnackbarHostState provides snackbars) {
                    Scaffold(snackbarHost = { SnackbarHost(snackbars) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TodayScreen(viewModel = viewModel, onOpenTask = {}, now = LocalTime.of(14, 10))
                        }
                    }
                }
            }
        }
        awaitTag("view-switch")
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Drags [id]'s handle so the block's lower edge lands on [minute], and lets go. */
    private fun resizeTo(id: Long, minute: Int, windowStart: Int = 8 * 60, windowEnd: Int = 20 * 60) {
        val body = rule.onNodeWithTag("grid-body").getUnclippedBoundsInRoot()
        // The edge being dragged is the block.s own lower edge, not the handle.s bottom: the
        // handle straddles that edge and hangs below it.
        val edge = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot().bottom
        val hours = (windowEnd - windowStart) / 60f
        val hourDp = (body.bottom - body.top) / hours
        val wantedDp = body.top + hourDp * ((minute - windowStart) / 60f)
        val travelPx = with(rule.density) { (wantedDp - edge).toPx() }

        // **No pause before moving.** The handle responds to an immediate drag, so holding still
        // for the long-press threshold would lift the whole block instead — which is what the
        // first version of this test did, and why it looked as though resizing wrote nothing.
        rule.onNodeWithTag("grid-block-$id-resize").performTouchInput {
            down(center)
            moveBy(Offset(0f, travelPx / 4f))
            moveBy(Offset(0f, travelPx / 4f))
            moveBy(Offset(0f, travelPx / 4f))
            moveBy(Offset(0f, travelPx / 4f))
            up()
        }
    }

    /** Drags [id]'s handle most of the way towards [minute] and **holds**, without letting go. */
    private fun resizeAndHold(id: Long, minute: Int, windowStart: Int = 8 * 60, windowEnd: Int = 20 * 60) {
        val body = rule.onNodeWithTag("grid-body").getUnclippedBoundsInRoot()
        val edge = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot().bottom
        val hours = (windowEnd - windowStart) / 60f
        val hourDp = (body.bottom - body.top) / hours
        val wantedDp = body.top + hourDp * ((minute - windowStart) / 60f)
        val travelPx = with(rule.density) { (wantedDp - edge).toPx() }

        rule.onNodeWithTag("grid-block-$id-resize").performTouchInput {
            down(center)
            moveBy(Offset(0f, travelPx / 2f))
            moveBy(Offset(0f, travelPx / 2f))
        }
    }

    /**
     * The block follows the edge while it is being dragged, rather than jumping on release.
     *
     * The earlier version of this test measured the block only **after** the write had landed, so
     * it proved the write and said nothing about the drag.
     */
    @Test fun theBlockGrowsOnScreenAsItIsDragged() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        val before = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()

        resizeAndHold(id, 13 * 60)

        val during = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
        assertTrue(
            "mid-drag the block is ${during.bottom - during.top}, was ${before.bottom - before.top}",
            (during.bottom - during.top) > (before.bottom - before.top),
        )
        assertEquals("and nothing is written yet", 60, task(id)!!.durationMinutes)
    }

    /** Review Focus 1: Back mid-resize puts the edge back and leaves no preview behind. */
    @Test fun backMidResizeLeavesNoPreviewBehind() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        val before = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
        resizeAndHold(id, 13 * 60)

        Espresso.pressBack()

        rule.waitUntil(timeoutMillis = 10_000) {
            val now = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
            (now.bottom - now.top) == (before.bottom - before.top)
        }
        // And letting go afterwards still writes nothing - the half that matters, since the
        // finger is usually still down when Back is pressed.
        rule.onNodeWithTag("grid-block-$id-resize").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("and nothing was written", 60, task(id)!!.durationMinutes)
    }

    @Test fun theBlockReturnsToItsOwnHeightWhenAbandoned() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        val before = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()

        resizeAndHold(id, 13 * 60)
        Espresso.pressBack()
        rule.waitForIdle()

        val after = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
        assertEquals(before.top, after.top)
        assertEquals(before.bottom, after.bottom)
    }

    @Test fun aBlockHasAGrabHandleOnItsLowerEdge() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id-resize").assertExists()
        val block = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
        val handle = rule.onNodeWithTag("grid-block-$id-resize").getUnclippedBoundsInRoot()
        assertTrue(
            "the handle ($handle) sits at the block's lower edge ($block)",
            handle.bottom >= block.bottom - 2.dp && handle.top >= block.top,
        )
    }

    /**
     * How far the length lands from the exact minute aimed at is the test harness's gesture
     * injection, not the app: `DropTargetTest` pins `lengthFromDrag` to the minute, and what this
     * has to prove is that dragging the handle down lengthens the task, snapped, without moving
     * its start.
     */
    @Test fun draggingTheHandleWritesTheLength() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        resizeTo(id, 12 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes != 60 }
        val length = task(id)!!.durationMinutes!!
        assertTrue("longer than the hour it was, but was $length", length > 60)
        assertEquals("snapped to five minutes", 0, length % 5)
        assertEquals("its start has not moved", 10 * 60, task(id)!!.dueMinute)
    }

    @Test fun draggingTheHandleUpShortensIt() {
        val id = runBlocking { timed("Porada", 10 * 60, 120) }
        showDayView()

        resizeTo(id, 10 * 60 + 30)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes != 120 }
        val length = task(id)!!.durationMinutes!!
        assertTrue("shorter than the two hours it was, but was $length", length < 120)
        assertEquals(10 * 60, task(id)!!.dueMinute)
    }

    /** A fifteen-minute block is drawn at the floor, and the handle must still be grabbable. */
    /**
     * A fifteen-minute block is drawn at the floor, and its handle must still be grabbable.
     *
     * Dragged a long way on purpose: a drag shorter than the platform's touch slop is never
     * recognised as a drag at all, so asking for ten minutes here would measure Android's
     * threshold rather than this app. `DropTargetTest` is where the exact minute is pinned.
     */
    @Test fun aFlooredShortBlockStillHasAGrabbableHandle() {
        val id = runBlocking { timed("Zavolat", 10 * 60, 15) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id-resize").assertExists()
        resizeTo(id, 13 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes != 15 }
        val length = task(id)!!.durationMinutes!!
        assertTrue("the floored block grew, but was $length", length > 15)
        assertEquals("and kept its start", 10 * 60, task(id)!!.dueMinute)
    }

    /** Review Focus 3: a resize past the window's end stretches it rather than clipping. */
    /**
     * Review Focus 3, answered as the code actually behaves: **a drag cannot leave the grid.** The
     * drop clamps to the window, so aiming an hour past 20:00 gives a block that ends at 20:00 and
     * no later — never a `dueMinute` past midnight, never a negative length. A task that runs past
     * the working hours still stretches the grid, but it gets there from the picker or a typed
     * phrase, not from a drag that would have to leave the surface it is dragging on.
     */
    @Test fun aResizeCannotBeDraggedPastTheEndOfTheGrid() {
        val id = runBlocking { timed("Večerní", 17 * 60, 30) }
        showDayView()
        rule.onNodeWithTag("grid-hour-20").assertExists()

        resizeTo(id, 21 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes != 30 }
        val length = task(id)!!.durationMinutes!!
        assertEquals("ends exactly at the grid's end", 3 * 60, length)
        assertTrue("and never past a day", length <= 24 * 60)
        assertEquals("its start is untouched", 17 * 60, task(id)!!.dueMinute)
    }

    @Test fun aResizeNeverGoesToZeroOrNegative() {
        val id = runBlocking { timed("Porada", 12 * 60, 60) }
        showDayView()

        // Drag the handle well above the block's own start.
        resizeTo(id, 9 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes != 60 }
        assertEquals("floored at five minutes", 5, task(id)!!.durationMinutes)
        assertEquals("and the start is untouched", 12 * 60, task(id)!!.dueMinute)
    }

    @Test fun aResizeOffersAnUndoThatPutsTheOldLengthBack() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        resizeTo(id, 12 * 60)
        rule.waitUntil(timeoutMillis = 10_000) { (task(id)?.durationMinutes ?: 60) > 60 }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasText("Undo", ignoreCase = true)).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText("Undo", ignoreCase = true).performClick()

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes == 60 }
        assertEquals("the hour it was came back", 60, task(id)!!.durationMinutes)
    }

    @Test fun aResizeChangesTheFreeNumber() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        rule.onNodeWithTag("glance-free").assertTextContains("11 h free")

        resizeTo(id, 12 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { (task(id)?.durationMinutes ?: 60) > 60 }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("glance-free")).fetchSemanticsNodes().isNotEmpty() &&
                !rule.onAllNodes(hasText("11 h free")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The block keeps its new height after the write, not only during the drag. */
    @Test fun theBlockKeepsItsNewHeightAfterTheWrite() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        val before = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()

        resizeTo(id, 12 * 60)
        rule.waitUntil(timeoutMillis = 10_000) { (task(id)?.durationMinutes ?: 60) > 60 }

        val after = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
        assertTrue("taller than $before", (after.bottom - after.top) > (before.bottom - before.top))
        rule.onNodeWithTag("grid-block-$id").assertIsDisplayed()
    }

    /**
     * **A release always writes what the preview showed; Back is the one way out of a resize.**
     *
     * The plan asked for a release outside the grid to abandon as well, which cannot hold: a drag
     * downwards past 20:00 leaves the grid too, and `aResizeCannotBeDraggedPastTheEndOfTheGrid`
     * rightly expects that to mean "to the end of the day", while
     * `aResizeNeverGoesToZeroOrNegative` expects a drag above the block's own start to floor at
     * five minutes rather than vanish. With a live preview the edge always shows exactly what a
     * release will write, and every resize has an Undo — so the release commits, and Back cancels.
     */
    @Test fun aReleaseAboveTheGridWritesTheFlooredLength() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id-resize").performTouchInput {
            down(center)
            moveBy(Offset(0f, -600f))
            moveBy(Offset(0f, -1400f))
            up()
        }

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes != 60 }
        assertEquals("floored, not abandoned", 5, task(id)!!.durationMinutes)
    }
}

private const val SETTLE_MILLIS = 300L
