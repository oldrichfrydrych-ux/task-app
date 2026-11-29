package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.day.PlacedBlock

/**
 * How tall the grab area is, and how much of it sits **inside** the block.
 *
 * 20dp rather than the 44dp the touch-target rule asks for, and only 8dp of it over the block:
 * the grid is a dense surface, and a 44dp handle is taller than an hour here — it would cover a
 * short block completely and there would be no way left to long-press and lift one. Most of the
 * handle hangs below the edge into the free space under it, where nothing else is listening.
 */
val HandleTouchHeight = 20.dp
val HandleInsideBlock = 8.dp

/** What is actually drawn: a small bar, centred in that area. */
private val HandleBarWidth = 28.dp
private val HandleBarHeight = 4.dp

/**
 * The grab handle on a block's lower edge. Dragging it sets how long the task is — the third way
 * in to a length, and the one the grid invites.
 *
 * **No long press.** Lifting a block needs one, because a press-and-move there would fight the
 * screen's scrolling; the handle is a small target that nothing else claims, so it responds at
 * once, which is what makes a resize feel like pulling an edge rather than picking something up.
 *
 * Its touch area is 44dp tall whatever the block's own height, so a fifteen-minute block drawn at
 * the floor is still resizable. That area overhangs the block, which is why it is drawn last and
 * why the bar inside it sits at the bottom.
 */
@Composable
fun ResizeHandle(
    block: PlacedBlock,
    drag: DayDragState,
    onResize: (Long, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.resize_block)
    // Where the handle is in the window, so the finger can be read in the grid's own minutes.
    //
    // Two things this has to get right, both found the hard way. **Positions, not accumulated
    // deltas**: a drag recogniser swallows the first few millimetres as touch slop, so an edge
    // built from deltas lands short of the finger every time. And **the grab offset is kept**: the
    // touch area is 44dp tall so a floored block is still grabbable, which means the finger is
    // usually well above the edge it is dragging, and moving the edge *to* the finger would jump
    // it. The edge moves *with* the finger instead, from wherever it really was.
    var originTop by remember(block.id) { mutableFloatStateOf(0f) }
    var originBottom by remember(block.id) { mutableFloatStateOf(0f) }
    var grabToEdge by remember(block.id) { mutableFloatStateOf(0f) }
    var edgeY by remember(block.id) { mutableFloatStateOf(0f) }
    val insidePx = with(LocalDensity.current) { HandleInsideBlock.toPx() }

    Box(
        modifier = modifier
            .size(width = HandleBarWidth + 16.dp, height = HandleTouchHeight)
            .semantics { contentDescription = label }
            .testTag("grid-block-${block.id}-resize")
            .onGloballyPositioned {
                originTop = it.boundsInRoot().top
                // The handle straddles the block.s lower edge: HandleInsideBlock of it is over
                // the block, so the edge itself is that far down from its top.
                originBottom = it.boundsInRoot().top + insidePx
            }
            .pointerInput(block.id) {
                detectDragGestures(
                    onDragStart = { local ->
                        grabToEdge = originBottom - (originTop + local.y)
                        edgeY = originBottom
                    },
                    onDrag = { change, _ ->
                        edgeY = originTop + change.position.y + grabToEdge
                    },
                    onDragEnd = {
                        drag.minuteAtRoot(edgeY)?.let { minute ->
                            onResize(block.id, lengthFromDrag(block.startMinute, minute))
                        }
                    },
                    onDragCancel = {},
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .padding(top = HandleInsideBlock - HandleBarHeight)
                .size(width = HandleBarWidth, height = HandleBarHeight)
                .clip(RoundedCornerShape(HandleBarHeight / 2))
                .background(MaterialTheme.colorScheme.onSurfaceVariant),
        )
    }
}
