package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Makes a thing liftable: long press, and it follows the thumb until it is let go.
 *
 * **Long press, not press-and-move.** A press-and-move gesture would fight the screen's own
 * scrolling, which is an anti-goal of the design outright.
 *
 * Reports root coordinates into [drag], so a chip in the Anytime strip and a block in the grid are
 * the same gesture with the same result: that is how an untimed task gets a time.
 *
 * The thumb is tracked by **accumulating the drag deltas from where the press began**, not by
 * reading the pointer's position against this node: a lifted block moves to follow the thumb, so
 * its own coordinate space moves under the gesture and each report would feed the last one back.
 *
 * A release inside the grid calls [onDrop] with the minute the thing's top landed on. A release
 * anywhere else abandons, and so does the cancellation Compose delivers when a gesture is cut off.
 */
@Composable
fun Modifier.liftable(
    id: Long,
    drag: DayDragState,
    onDrop: (Long, Int) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val origin = remember(id) { FloatArray(2) }
    val thumb = remember(id) { FloatArray(2) }
    var moved by remember(id) { mutableStateOf(false) }

    return this
        .onGloballyPositioned { coordinates ->
            val at = coordinates.boundsInRoot().topLeft
            origin[0] = at.x
            origin[1] = at.y
        }
        .pointerInput(id) {
            detectDragGesturesAfterLongPress(
                onDragStart = { local ->
                    moved = false
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    thumb[0] = origin[0] + local.x
                    thumb[1] = origin[1] + local.y
                    // local.y is how far down this thing the press landed, which is exactly the
                    // grab offset the drop has to subtract.
                    drag.lift(id, thumb[0], thumb[1], local.y)
                },
                onDrag = { _, delta: Offset ->
                    thumb[0] += delta.x
                    thumb[1] += delta.y
                    moved = true
                    // Only the thing in the air moves the shared position; a second finger that
                    // was refused a lift would otherwise drag the first one around.
                    if (drag.liftedTaskId == id) drag.moveTo(thumb[0], thumb[1])
                },
                onDragEnd = {
                    // Only the thing actually in the air is written: a second finger that was
                    // refused a lift must not write this one to its position.
                    //
                    // And **a press that never moved writes nothing**. The thumb is still over
                    // the block it started on, so there is a perfectly good minute to drop at —
                    // but he pressed, thought better of dragging, and let go. Writing it moved a
                    // task that started at 10:07 to 10:05 and said "Moved to 10:05" about it.
                    val mine = drag.liftedTaskId == id
                    val minute = drag.droppedMinute()
                    if (mine) drag.abandon()
                    if (mine && moved && minute != null) onDrop(id, minute)
                },
                onDragCancel = { if (drag.liftedTaskId == id) drag.abandon() },
            )
        }
}

/** Remembers one drag holder for a whole Day view. */
@Composable
fun rememberDayDragState(): DayDragState = remember { DayDragState() }
