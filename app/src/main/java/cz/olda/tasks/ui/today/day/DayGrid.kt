package cz.olda.tasks.ui.today.day

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cz.olda.tasks.data.day.DayWindow
import cz.olda.tasks.data.day.FreeSlot
import cz.olda.tasks.ui.today.DayBlockRow

/** How wide the hour labels down the left are. */
private val RulerWidth: Dp = 26.dp

/** Hours are labelled every two, as the mockups show: 08, 10, 12 … */
private const val LABEL_EVERY_HOURS = 2

/**
 * The day as a grid: hours down the left, a block per timed task, the gaps dashed, and the now
 * line where the time is.
 *
 * **It fills the height it is given and never scrolls.** An hour is however tall that height
 * divides into, not a fixed number of pixels — the mockups show the whole day, the Anytime strip
 * and the Tomorrow row on one screen, and a grid that insisted on its own height would be clipped
 * on a short phone instead, which is the "grid and list disagree" anti-goal arriving quietly. The
 * cost is that the day is compressed, which is why every block carries its exact range.
 *
 * [nowMinute] is null on a day that is not today — a line marking this moment on another day would
 * mark something that has nothing to do with what is on screen.
 */
@Composable
fun DayGrid(
    window: DayWindow,
    rows: List<DayBlockRow>,
    slots: List<FreeSlot>,
    nowMinute: Int?,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
    drag: DayDragState? = null,
    onDrop: (Long, Int) -> Unit = { _, _ -> },
    onResize: ((Long, Int) -> Unit)? = null,
) {
    // Back while a block is in the air puts it down where it was: a drag can always be abandoned,
    // and the system's own back gesture is the obvious way to say so.
    BackHandler(enabled = drag?.liftedTaskId != null) { drag?.abandon() }

    Box(modifier = modifier.fillMaxSize().testTag("day-grid")) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val span = (window.endMinute - window.startMinute).coerceAtLeast(60)
            val hourHeight = maxHeight / (span / 60f)

            HourRuler(window, hourHeight)

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = RulerWidth)
                    // Where the grid is and what it shows, in the window's own coordinates — so a
                    // chip lifted out of the strip below knows when the thumb is over it, and so
                    // one place owns the pixels-to-minutes scale.
                    .onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInRoot()
                        drag?.setGrid(bounds.left, bounds.top, bounds.right, bounds.bottom, window)
                    }
                    .testTag("grid-body"),
            ) {
                val lane = maxWidth
                val lit = drag?.litSlot(slots)

                // Behind the blocks, which cannot overlap them anyway: the layout cuts the slots
                // from the drawn ranges, so no dashed "drop a task here" sits under a block.
                slots.forEach { slot ->
                    FreeSlotBand(
                        slot = slot,
                        lit = slot == lit,
                        modifier = Modifier
                            .offset(y = window.offsetOf(slot.startMinute, hourHeight))
                            .height(window.heightOf(slot.startMinute, slot.endMinute, hourHeight))
                            .fillMaxWidth(),
                    )
                }

                rows.forEach { row ->
                    val block = row.block
                    val lifted = drag?.liftedTaskId == block.id
                    val tall = window.heightOf(block.drawnStartMinute, block.drawnEndMinute, hourHeight)
                    Box(
                        modifier = Modifier
                            .offset(
                                x = lane * (block.column.toFloat() / block.columns),
                                y = if (lifted) {
                                    // Its top where the thumb has taken it, which is the same
                                    // number the drop writes.
                                    with(androidx.compose.ui.platform.LocalDensity.current) {
                                        drag!!.topInGrid().toDp()
                                    }
                                } else {
                                    window.offsetOf(block.drawnStartMinute, hourHeight)
                                },
                            )
                            .width(lane * (1f / block.columns))
                            .height(tall)
                            .padding(end = 2.dp, bottom = 1.dp)
                            .zIndex(if (lifted) 1f else 0f),
                    ) {
                        DayBlock(
                            row = row,
                            onOpenTask = onOpenTask,
                            lifted = lifted,
                            modifier = if (drag == null) {
                                Modifier
                            } else {
                                Modifier.liftable(id = block.id, drag = drag, onDrop = onDrop)
                            },
                        )
                    }
                }

                // The handles go on last and outside the blocks, so each can straddle its own
                // lower edge and hang into the free space below it. Inside a block it would be
                // clamped to that block's height — which on a dense grid covered a short block
                // whole and left no way to long-press and lift one.
                if (onResize != null && drag != null) {
                    rows.forEach { row ->
                        val block = row.block
                        if (drag.liftedTaskId == block.id) return@forEach
                        val centre = block.column + 0.5f
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = lane * (centre / block.columns) - HandleTouchHeight / 2,
                                    y = window.offsetOf(block.drawnEndMinute, hourHeight) -
                                        HandleTouchHeight / 2,
                                )
                                .zIndex(2f),
                        ) {
                            ResizeHandle(block = block, drag = drag, onResize = onResize)
                        }
                    }
                }

                if (nowMinute != null && nowMinute in window.startMinute..window.endMinute) {
                    Box(
                        modifier = Modifier
                            .offset(y = window.offsetOf(nowMinute, hourHeight))
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(MaterialTheme.colorScheme.error)
                            .testTag("grid-now"),
                    )
                }
            }
        }
    }
}

/** The hour numbers down the left, every two hours, each at its own height. */
@Composable
private fun HourRuler(window: DayWindow, hourHeight: Dp) {
    val first = window.startMinute / 60
    val last = (window.endMinute + 59) / 60
    val labelled = (first..last).filter { it % LABEL_EVERY_HOURS == 0 }

    Box(modifier = Modifier.width(RulerWidth).fillMaxHeight().testTag("grid-ruler")) {
        labelled.forEach { hour ->
            Text(
                text = "%02d".format(hour),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .offset(y = window.offsetOf(hour * 60, hourHeight))
                    .semantics { contentDescription = "%02d:00".format(hour) }
                    .testTag("grid-hour-$hour"),
            )
        }
    }
}

/** How far down a grid whose hour is [hourHeight] tall a minute of the day sits. */
internal fun DayWindow.offsetOf(minute: Int, hourHeight: Dp): Dp =
    hourHeight * ((minute.coerceIn(startMinute, endMinute) - startMinute) / 60f)

/** How tall a span of the day is drawn on a grid whose hour is [hourHeight] tall. */
internal fun DayWindow.heightOf(from: Int, to: Int, hourHeight: Dp): Dp =
    hourHeight * ((to.coerceAtMost(endMinute) - from.coerceAtLeast(startMinute)).coerceAtLeast(0) / 60f)
