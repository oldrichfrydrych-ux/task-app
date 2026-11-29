package cz.olda.tasks.ui.today.day

import cz.olda.tasks.data.day.DayWindow
import kotlin.math.roundToInt

/**
 * What a drop is rounded to. Five minutes is fine enough to plan with and coarse enough that a
 * thumb lands where it meant to — the grid is about a dozen pixels an hour, so an unsnapped drop
 * would set times like 10:03 from a gesture that meant ten o'clock.
 */
const val SNAP_MINUTES = 5

/** The shortest a task can be dragged to. Below this a block is not a plan, it is a slip. */
const val MIN_LENGTH_MINUTES = 5

/** The longest, matching what the quick-add parser accepts: a block must fit in a day. */
private const val MAX_LENGTH_MINUTES = 24 * 60

/**
 * The minute of the day at [offsetY] pixels down a grid whose hour is [hourHeightPx] tall,
 * snapped to [SNAP_MINUTES] and clamped to [window].
 *
 * Pure, and taking pixels rather than `Dp`, so it needs no Compose and no device: the one part of
 * the drag that has an exact right answer is tested on the PC.
 */
fun minuteAt(offsetY: Float, hourHeightPx: Float, window: DayWindow): Int {
    if (hourHeightPx <= 0f) return window.startMinute
    val raw = window.startMinute + offsetY / hourHeightPx * 60f
    val snapped = (raw / SNAP_MINUTES).roundToInt() * SNAP_MINUTES
    // Never past the day, whatever the window says. A task late enough stretches the window past
    // midnight — 23:30 with no length ends at 1440 — and a `dueMinute` of 1440 is not a time: it
    // reads as "01:00" on a task dated today, and `ReminderPlan` throws building `atTime(24, 0)`
    // inside a flow that is collected for the life of the process.
    val lastOfDay = 24 * 60 - SNAP_MINUTES
    return snapped.coerceIn(window.startMinute, minOf(window.endMinute, lastOfDay))
}

/**
 * How long a block is once its lower edge has been dragged to [edgeMinute], snapped and floored at
 * [MIN_LENGTH_MINUTES] — dragging the edge up past the start shortens the block rather than
 * inverting it.
 */
fun lengthFromDrag(startMinute: Int, edgeMinute: Int): Int {
    // The **length** is snapped, not the edge: a task that starts at 10:07, which a typed
    // `v 10:07` gives, should come out of a drag half an hour long rather than 33 minutes.
    val length = (edgeMinute - startMinute).toFloat()
    val snapped = (length / SNAP_MINUTES).roundToInt() * SNAP_MINUTES
    return snapped.coerceIn(MIN_LENGTH_MINUTES, MAX_LENGTH_MINUTES)
}
