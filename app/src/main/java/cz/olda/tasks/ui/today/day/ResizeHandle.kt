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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.day.PlacedBlock

/**
 * How tall the grab area is.
 *
 * 20dp rather than the 44dp the touch-target rule asks for: the grid is a dense surface and a
 * 44dp handle is taller than an hour here, so it would cover a short block completely and leave no
 * way to long-press and lift one.
 *
 * It sits **wholly inside its own block**, in the bottom-right corner. An earlier version
 * straddled the lower edge and hung below it, which on a planned day put it over the next block.s
 * title - tapping that task did nothing, and dragging it resized the one above. Bottom-centred
 * instead, it covered the middle of a block two lines tall and tapping a block to open it stopped
 * working. The corner is the one place that is this block.s and nothing else.s.
 */
val HandleTouchHeight = 16.dp

/** How wide, so the grid can tuck it into the block.s bottom-right corner. */
val HandleWidth = 40.dp

/** What is actually drawn: a small bar at the bottom of that area. */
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
    var anchorTop by remember(block.id) { mutableFloatStateOf(0f) }
    var grabToEdge by remember(block.id) { mutableFloatStateOf(0f) }
    var edgeY by remember(block.id) { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .size(width = HandleWidth, height = HandleTouchHeight)
            .semantics { contentDescription = label }
            .testTag("grid-block-${block.id}-resize")
            .onGloballyPositioned {
                // The handle ends where its block ends, so its own bottom *is* the edge being
                // dragged. One source for it, rather than a second constant that can disagree -
                // which is what made every resize land one snap step short of the finger.
                originTop = it.boundsInRoot().top
                originBottom = it.boundsInRoot().bottom
            }
            .pointerInput(block.id) {
                detectDragGestures(
                    onDragStart = { local ->
                        // Refused while anything else is in the air; then the edge is where it is.
                        if (!drag.startResize(block.id)) return@detectDragGestures
                        // **Snapshotted, not read live.** The handle follows the previewed edge,
                        // so its own position moves during the drag; reading it live would feed
                        // each report back into the next one.
                        anchorTop = originTop
                        grabToEdge = originBottom - (originTop + local.y)
                        edgeY = originBottom
                    },
                    onDrag = { change, _ ->
                        edgeY = anchorTop + change.position.y + grabToEdge
                        // The block follows the edge as it moves, rather than jumping on release.
                        drag.minuteAtRoot(edgeY)?.let { minute ->
                            drag.previewResize(block.id, lengthFromDrag(block.startMinute, minute))
                        }
                    },
                    onDragEnd = {
                        // Only what was previewed is written, and only if this gesture owns it.
                        // A release the grid cannot place — outside it, or before it was measured
                        // — leaves nothing to write, which is what makes abandoning work.
                        drag.endResize(block.id)?.let { length -> onResize(block.id, length) }
                    },
                    onDragCancel = { drag.abandonResize() },
                )
            },
        // The bar sits at the bottom of the grab area, which is the edge it moves.
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = 3.dp)
                .size(width = HandleBarWidth, height = HandleBarHeight)
                .clip(RoundedCornerShape(HandleBarHeight / 2))
                .background(MaterialTheme.colorScheme.onSurfaceVariant),
        )
    }
}
