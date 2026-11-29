package cz.olda.tasks.ui.today.day

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cz.olda.tasks.data.day.DayWindow
import cz.olda.tasks.data.day.FreeSlot

/**
 * What is being dragged, and where the thumb is.
 *
 * **Positions here are in the window's own coordinates, not any one component's.** A chip dragged
 * out of the Anytime strip starts below the grid and has to light a slot inside it, so the drag
 * source and the drop target cannot each measure in their own space. The grid registers where it
 * is through [setGrid] and everything else reports root positions.
 *
 * It also owns the scale, for the same reason: the grid's hour is however tall the space it was
 * given divides into, so the one place that knows the grid's bounds is the one place that can turn
 * a pixel into a minute.
 *
 * A drag can always be abandoned: [abandon] is what a release outside the grid and a Back press
 * mid-drag both call, and nothing is written unless [droppedMinute] gives a minute.
 */
class DayDragState {

    /** The task under the thumb, or null when nothing is lifted. */
    var liftedTaskId: Long? by mutableStateOf(null)
        private set

    /** Where the thumb is, in root pixels. Meaningless while nothing is lifted. */
    var thumbY: Float by mutableFloatStateOf(0f)
        private set

    private var thumbX = 0f

    /**
     * How far below the lifted thing's own top the press landed.
     *
     * Kept, and subtracted on release, so **the block's top lands where the block's top was
     * dragged to**. Writing the minute under the thumb instead would move a block grabbed by its
     * middle half an hour further than it looked, and it would jump on release.
     */
    private var grabOffsetY = 0f

    private var gridTop = 0f
    private var gridBottom = 0f
    private var gridLeft = 0f
    private var gridRight = 0f
    private var gridWindow: DayWindow? = null

    /** The grid says where it is and what it is showing, in root pixels. */
    fun setGrid(left: Float, top: Float, right: Float, bottom: Float, window: DayWindow) {
        gridLeft = left
        gridTop = top
        gridRight = right
        gridBottom = bottom
        gridWindow = window
    }

    /** How many pixels an hour of this grid is, or null before the grid has been measured. */
    fun hourPx(): Float? {
        val window = gridWindow ?: return null
        val hours = (window.endMinute - window.startMinute) / 60f
        val height = gridBottom - gridTop
        return if (hours <= 0f || height <= 0f) null else height / hours
    }

    /** True while the thumb is inside the grid — the only place a release writes anything. */
    val overGrid: Boolean
        get() = liftedTaskId != null &&
            thumbY in gridTop..gridBottom &&
            thumbX in gridLeft..gridRight

    /**
     * Lifts [id], unless something is already in the air.
     *
     * One thing at a time: two fingers could each long-press a block, and with one shared position
     * the first release wrote its own task to the *other* finger.s minute.
     */
    fun lift(id: Long, rootX: Float, rootY: Float, grabY: Float) {
        if (liftedTaskId != null) return
        liftedTaskId = id
        thumbX = rootX
        thumbY = rootY
        grabOffsetY = grabY
    }

    fun moveTo(rootX: Float, rootY: Float) {
        thumbX = rootX
        thumbY = rootY
    }

    /** Puts the block back where it was. Nothing was written, so there is nothing to undo. */
    fun abandon() {
        liftedTaskId = null
    }

    /** How far down the grid the lifted thing's **top** now is, for drawing it under the thumb. */
    fun topInGrid(): Float = thumbY - grabOffsetY - gridTop

    /** The minute a release here would set, or null if this release must change nothing. */
    fun droppedMinute(): Int? {
        val window = gridWindow ?: return null
        val hourPx = hourPx() ?: return null
        return if (!overGrid) null else minuteAt(topInGrid(), hourPx, window)
    }

    /**
     * The minute of the day at [rootY] pixels down the window, or null before the grid has been
     * measured. What the resize handle converts with: the edge goes where the finger is.
     */
    fun minuteAtRoot(rootY: Float): Int? {
        val window = gridWindow ?: return null
        val hourPx = hourPx() ?: return null
        return minuteAt(rootY - gridTop, hourPx, window)
    }

    /** The slot the lifted thing's top is over, so it can light up. */
    fun litSlot(slots: List<FreeSlot>): FreeSlot? {
        val minute = droppedMinute() ?: return null
        return slots.firstOrNull { minute >= it.startMinute && minute < it.endMinute }
    }
}
