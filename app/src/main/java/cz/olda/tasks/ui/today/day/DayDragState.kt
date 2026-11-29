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

    /** The task whose lower edge is being dragged, or null when no resize is in flight. */
    var resizingTaskId: Long? by mutableStateOf(null)
        private set

    /**
     * How long the block being resized would be if it were let go now, so the grid can draw it at
     * that height. Null when no resize is in flight — and cleared the moment one ends, so a stale
     * preview can never leave a block drawn at a length its task does not have.
     */
    var previewLengthMinutes: Int? by mutableStateOf(null)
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
        if (liftedTaskId != null || resizingTaskId != null) return
        liftedTaskId = id
        thumbX = rootX
        thumbY = rootY
        grabOffsetY = grabY
        justLifted = id
    }

    fun moveTo(rootX: Float, rootY: Float) {
        thumbX = rootX
        thumbY = rootY
        // A gesture that moved can never also be a tap, so the guard below lets go here. Left to
        // be cleared by the tap it suppresses, it swallowed the *next* tap on that block instead:
        // move a block, then try to open it, and nothing happened until the second try.
        justLifted = null
    }

    /** Puts the block back where it was. Nothing was written, so there is nothing to undo. */
    fun abandon() {
        liftedTaskId = null
    }

    /** The task a long press last picked up, until something asks about it. */
    private var justLifted: Long? = null

    /**
     * Whether [id] was just lifted — true once, then forgotten.
     *
     * A block's own tap handler asks before opening the task. The lift and the tap are separate
     * gesture detectors on the same block, so a long press that went nowhere ended with a release
     * the tap handler read as an ordinary tap: he pressed, thought better of dragging, let go, and
     * got the detail screen.
     */
    fun consumeLift(id: Long): Boolean {
        val wasLifted = justLifted == id
        if (wasLifted) justLifted = null
        return wasLifted
    }

    /**
     * Begins a resize of [id], unless a lift or another resize is already live — one gesture at a
     * time, the same rule [lift] follows. False means the caller must not go on.
     */
    fun startResize(id: Long): Boolean {
        if (liftedTaskId != null || resizingTaskId != null) return false
        resizingTaskId = id
        previewLengthMinutes = null
        return true
    }

    /** What the block would be if let go now. Ignored from anything but the task being resized. */
    fun previewResize(id: Long, lengthMinutes: Int) {
        if (resizingTaskId != id) return
        previewLengthMinutes = lengthMinutes
    }

    /**
     * Ends the resize and hands back the length to write, clearing the preview — or null if [id]
     * is not the task being resized, or nothing was ever previewed.
     */
    fun endResize(id: Long): Int? {
        if (resizingTaskId != id) return null
        val length = previewLengthMinutes
        resizingTaskId = null
        previewLengthMinutes = null
        return length
    }

    /** Puts the edge back where it was, writing nothing — Back, or a release that cannot land. */
    fun abandonResize() {
        resizingTaskId = null
        previewLengthMinutes = null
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
