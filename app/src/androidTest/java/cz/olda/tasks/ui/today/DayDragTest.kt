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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.viewModelScope
import androidx.test.espresso.Espresso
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The gesture the whole view is for: long-press to lift, drop to set a time, and an undo — because
 * this is the one screen in the app where a slip of the thumb rewrites data.
 */
class DayDragTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var settings: SettingsRepository
    private var work = 0L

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

    private var shown: TodayViewModel? = null
    private var opened: Long? = null

    /**
     * The drop writes from the ViewModel's own scope, so a write can still be in flight when the
     * test body ends. Closing the database under it throws "connection pool has been closed" from
     * a coroutine nobody is waiting on, which kills the Activity and takes every later test in
     * this class with it. Cancel the scope first — the same guard `TaskDetailScreenTest` needs.
     */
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

    private suspend fun timed(title: String, minute: Int, length: Int? = null, day: LocalDate = today) =
        repo.add(title, work, day, minute, 4, durationMinutes = length)

    private fun task(id: Long) = runBlocking { repo.getTask(id) }

    private fun showDayView(day: LocalDate = today) {
        val viewModel = TodayViewModel(repo, clock, settings).also { shown = it }
        rule.setContent {
            AppTheme {
                val snackbars = remember { host }
                CompositionLocalProvider(LocalSnackbarHostState provides snackbars) {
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
        if (day != today) {
            rule.runOnUiThread { viewModel.showDay(day) }
            awaitTag("back-to-today")
        }
        rule.onNodeWithTag("view-day").performClick()
        awaitTag("day-grid")
    }

    private fun awaitTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * Drags [tag] until its **top** is at [minute] of the day, and lets go.
     *
     * The grid divides whatever height it is given into its window's hours, so the scale is
     * measured here from the body's own bounds rather than assumed from a dp figure: the test must
     * not depend on the density or the screen height of whichever phone is plugged in.
     *
     * The press lands 2px from the thing's top, so the grab offset is ~0 and the minute written is
     * the one aimed at — the production code subtracts the grab offset, which this keeps small
     * rather than relying on.
     */
    private fun dragTo(tag: String, minute: Int, windowStart: Int = 8 * 60, windowEnd: Int = 20 * 60) {
        val body = rule.onNodeWithTag("grid-body").getUnclippedBoundsInRoot()
        val from = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        val hours = (windowEnd - windowStart) / 60f
        val hourDp = (body.bottom - body.top) / hours
        val wantedDp = body.top + hourDp * ((minute - windowStart) / 60f)
        val travelPx = with(rule.density) { (wantedDp - from.top).toPx() }

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX, 2f))
            // Past the long-press threshold, then to the target in one move.
            moveBy(Offset(0f, 1f), delayMillis = 700)
            moveBy(Offset(0f, travelPx))
            up()
        }
    }

    @Test fun aLongPressLiftsTheBlock() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").performTouchInput {
            down(center)
            moveBy(Offset(0f, 1f), delayMillis = 700)
            moveBy(Offset(0f, 30f))
        }

        rule.onNodeWithTag("grid-block-$id-lifted").assertExists()
    }


    @Test fun droppingSetsTheTimeToWhereItWasDropped() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        dragTo("grid-block-$id", 15 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute != 10 * 60 }
        val moved = task(id)!!.dueMinute!!
        assertEquals("snapped to five minutes", 0, moved % 5)
        assertEquals("dropped in the afternoon", 15 * 60, moved)
    }

    @Test fun droppingSetsTheDayToTheDayTheGridShows() {
        val id = runBlocking { timed("Zítřejší", 10 * 60, 60, day = today.plusDays(1)) }
        showDayView(day = today.plusDays(1))

        dragTo("grid-block-$id", 15 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute == 15 * 60 }
        assertEquals(today.plusDays(1).toEpochDay(), task(id)!!.dueDate)
    }

    /** Review Focus 4: a drag released outside the grid changes nothing. */
    @Test fun aDragReleasedOutsideTheGridChangesNothing() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").performTouchInput {
            down(center)
            moveBy(Offset(0f, 1f), delayMillis = 700)
            // Far above the grid, into the header.
            moveBy(Offset(0f, -2000f))
            up()
        }

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodes(hasTestTag("grid-block-$id-lifted")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("unmoved", 10 * 60, task(id)!!.dueMinute)
    }

    @Test fun backMidDragPutsTheBlockBack() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        rule.onNodeWithTag("grid-block-$id").performTouchInput {
            down(center)
            moveBy(Offset(0f, 1f), delayMillis = 700)
            moveBy(Offset(0f, 60f))
        }
        rule.onNodeWithTag("grid-block-$id-lifted").assertExists()

        Espresso.pressBack()

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodes(hasTestTag("grid-block-$id-lifted")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("unmoved", 10 * 60, task(id)!!.dueMinute)
    }

    @Test fun aDropOnTopOfAnotherBlockIsAllowedAndBothAreDrawn() {
        val first = runBlocking { timed("Porada", 10 * 60, 60) }
        val second = runBlocking { timed("Zavolat", 16 * 60, 60) }
        showDayView()

        dragTo("grid-block-$second", 10 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(second)?.dueMinute == 10 * 60 }
        rule.onNodeWithTag("grid-block-$first").assertIsDisplayed()
        rule.onNodeWithTag("grid-block-$second").assertIsDisplayed()
    }

    @Test fun aFreeSlotLightsUpWhileTheThumbIsOverIt() {
        val id = runBlocking { timed("Porada", 9 * 60, 60) }
        showDayView()
        // 10:00 onwards is one long slot.
        rule.onNodeWithTag("grid-slot-600").assertExists()

        rule.onNodeWithTag("grid-block-$id").performTouchInput {
            down(center)
            moveBy(Offset(0f, 1f), delayMillis = 700)
            moveBy(Offset(0f, 200f))
        }

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodes(hasTestTag("grid-slot-600-lit")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Review Focus 5: the drop sets a time and nothing else. */
    @Test fun schedulingAnUntimedTaskKeepsItsLength() {
        val id = runBlocking { repo.add("Nakoupit", work, today, null, 4, durationMinutes = 90) }
        showDayView()

        dragTo("anytime-chip-$id", 11 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute != null }
        assertEquals("its length is its own", 90, task(id)!!.durationMinutes)
        assertEquals(11 * 60, task(id)!!.dueMinute)
    }

    @Test fun draggingAChipOutOfTheStripSchedulesIt() {
        val id = runBlocking { repo.add("Nakoupit", work, today, null, 4) }
        showDayView()
        rule.onNodeWithTag("anytime-chip-$id").assertIsDisplayed()

        dragTo("anytime-chip-$id", 12 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute != null }
        assertEquals(12 * 60, task(id)!!.dueMinute)
        // It has left the strip and become a block.
        rule.onAllNodesWithTag("anytime-chip-$id").assertCountEquals(0)
        rule.onNodeWithTag("grid-block-$id").assertExists()
    }

    @Test fun aDropOffersAnUndoThatPutsTheOldTimeBack() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        dragTo("grid-block-$id", 15 * 60)

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute == 15 * 60 }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasText("Undo", ignoreCase = true)).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText("Undo", ignoreCase = true).performClick()

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute == 10 * 60 }
        assertEquals(10 * 60, task(id)!!.dueMinute)
        assertEquals("and its length came back too", 60, task(id)!!.durationMinutes)
    }

    @Test fun theUndoCanTakeATaskBackToHavingNoTime() {
        val id = runBlocking { repo.add("Nakoupit", work, today, null, 4) }
        showDayView()
        dragTo("anytime-chip-$id", 12 * 60)
        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute != null }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasText("Undo", ignoreCase = true)).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText("Undo", ignoreCase = true).performClick()

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.dueMinute == null }
        assertNull(task(id)!!.dueMinute)
    }

    /**
     * Review Focus 4 of the grid's own plan, which was never written down as a test: the ruler is
     * not a drop target. `overGrid` requires the thumb to be right of the grid body's left edge,
     * and the body is measured after the 26dp of hour labels — so a release over them lands
     * nowhere.
     */
    @Test fun aDropOnTheHourRulerChangesNothing() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()
        val ruler = rule.onNodeWithTag("grid-ruler").getUnclippedBoundsInRoot()
        val block = rule.onNodeWithTag("grid-block-$id").getUnclippedBoundsInRoot()
        // From the block's **centre**, which is where the press lands — not from its left edge.
        val centreX = (block.left + block.right) / 2f
        // Onto the hour labels themselves, not past them: the ruler is 26dp wide, so aim at its
        // middle. Landing left of it would only re-prove "a drop outside the grid".
        val ontoRuler = ruler.left + 13.dp
        val leftwards = with(rule.density) { (ontoRuler - centreX).toPx() }

        rule.onNodeWithTag("grid-block-$id").performTouchInput {
            down(center)
            moveBy(Offset(0f, 1f), delayMillis = 700)
            // Sideways onto the ruler, and down a little so it is a real drag.
            moveBy(Offset(leftwards, 120f))
            up()
        }

        rule.waitForIdle()
        assertEquals("unmoved", 10 * 60, task(id)!!.dueMinute)
    }

    /**
     * A long press that goes nowhere must not also open the task. `DayBlock`'s `clickable` sits
     * inside the `liftable` chain and nothing consumes the up, so whether the tap falls through
     * was unknown — cheaper to pin than to wonder.
     */
    @Test fun aLongPressReleasedWithoutMovingOpensNothing() {
        val id = runBlocking { timed("Porada", 10 * 60, 60) }
        showDayView()

        rule.onNodeWithTag("grid-block-$id").performTouchInput {
            down(center)
            // Past the long-press threshold, then straight up without moving.
            moveBy(Offset(0f, 0f), delayMillis = 800)
            up()
        }

        rule.waitForIdle()
        assertNull("a press that went nowhere opened the task", opened)
        assertEquals("and moved nothing", 10 * 60, task(id)!!.dueMinute)
    }
}

/** Long enough for Room's invalidation tracker to finish a re-query before the database closes. */
private const val SETTLE_MILLIS = 300L
