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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cz.olda.tasks.data.day.BLOCK_FLOOR_MINUTES
import cz.olda.tasks.data.day.DayWindow
import cz.olda.tasks.data.day.FreeSlot
import cz.olda.tasks.ui.components.formatMinuteOfDay
import cz.olda.tasks.ui.today.DayBlockRow

/** How wide the hour labels down the left are. */
private val RulerWidth: Dp = 26.dp

/**
 * How much of the screen's height the grid aims at.
 *
 * The rest is the header, the week strip, the glance line, the repeats chip, the Anytime strip and
 * the Tomorrow row — which is what "it fits the screen" means in practice. It is a share rather
 * than a fixed height so the grid is right on a small phone and on a large one.
 */
private const val GRID_SHARE_OF_SCREEN = 0.45f

/**
 * The shortest an hour may be drawn. Below this a block is a line with nothing in it.
 *
 * It is a floor rather than a target: a day stretched over eighteen hours by one early task would
 * otherwise squeeze every hour until the whole grid was unreadable. When the floor wins, the grid
 * is taller than its share of the screen and the screen scrolls — which is the right way round,
 * since a day that long does not fit on a phone and pretending otherwise just makes it illegible.
 */
private val MinHourHeight: Dp = 18.dp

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
    // Back puts down whichever gesture is in the air - a lifted block or a dragged edge.
    BackHandler(enabled = drag?.liftedTaskId != null || drag?.resizingTaskId != null) {
        drag?.abandon()
        drag?.abandonResize()
    }

    val hours = (window.endMinute - window.startMinute).coerceAtLeast(60) / 60f
    // Its own height, from the screen's — not whatever a Column has left over. Measuring the
    // leftovers meant four overdue rows could squeeze the grid to nothing, and at nothing it has
    // no hours to drop into.
    val share = (LocalConfiguration.current.screenHeightDp * GRID_SHARE_OF_SCREEN).dp
    val hourHeight = maxOf(MinHourHeight, share / hours)
    val height = hourHeight * hours

    Box(modifier = modifier.fillMaxWidth().height(height).testTag("day-grid")) {
        Box(modifier = Modifier.fillMaxSize()) {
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
                    // While its edge is being dragged the block is drawn at the length it would
                    // get if let go now, so the picture and the number agree before the write.
                    // The preview is floored like any other block: without it, shrinking one
                    // collapsed it to a hairline mid-drag and it popped back on release - the
                    // jump the preview exists to remove, in the other direction.
                    val drawnEnd = drag?.previewLengthMinutes
                        ?.takeIf { drag.resizingTaskId == block.id }
                        ?.let { block.startMinute + maxOf(it, BLOCK_FLOOR_MINUTES) }
                        ?: block.drawnEndMinute
                    val tall = window.heightOf(block.drawnStartMinute, drawnEnd, hourHeight)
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
                            // A long press that went nowhere must not also open the task.
                            onOpenTask = { opening ->
                                if (drag?.consumeLift(opening) != true) onOpenTask(opening)
                            },
                            lifted = lifted,
                            modifier = if (drag == null) {
                                Modifier
                            } else {
                                Modifier.liftable(id = block.id, drag = drag, onDrop = onDrop)
                            },
                        )
                    }
                }

                // The handles go on last and outside the blocks, so a handle is never clamped to
                // its own block's height — inside one it covered a short block whole and left no
                // way to long-press and lift it.
                //
                // **Each one sits wholly inside its own block, at the bottom.** It used to
                // straddle the edge and hang 10dp below, which on a planned day — 10:00-11:00
                // then 11:00-12:00 — put it exactly over the next block's title: tapping that
                // task did nothing, and dragging it resized the one above instead. A handle that
                // moves the task next to the one he grabbed is the anti-goal this view is built
                // around, so the overhang is gone and the handle takes only its own last few dp.
                if (onResize != null && drag != null) {
                    rows.forEach { row ->
                        val block = row.block
                        if (drag.liftedTaskId == block.id) return@forEach
                        // **The handle stays where it was while it is being dragged**, even though
                        // the block grows under it. It cannot ride the previewed edge: the
                        // gesture reads the pointer's position *relative to this node*, so a
                        // handle that moved would shift the frame its own reports are measured
                        // in, and the edge would lag further behind the finger the further it
                        // went — a three-hour drag came out as 100 minutes. The block previewing
                        // is the feedback that matters; the handle is only the grip.
                        val tall = window.heightOf(block.drawnStartMinute, block.drawnEndMinute, hourHeight)
                        Box(
                            modifier = Modifier
                                .offset(
                                    // The bottom-**right** corner of its own block. Bottom-centred
                                    // it covered the middle of a block only a couple of lines
                                    // tall, and tapping a block to open it stopped working.
                                    x = lane * ((block.column + 1f) / block.columns) -
                                        HandleWidth - 4.dp,
                                    // Its own bottom edge, never above its own top.
                                    y = window.offsetOf(block.drawnStartMinute, hourHeight) +
                                        maxOf(tall - HandleTouchHeight, 0.dp),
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

/**
 * The hour numbers down the left, every two hours, each at its own height.
 *
 * **Only hours that are really inside the window are labelled.** `offsetOf` coerces into the
 * window, so an hour outside it used to be clamped to an edge and sit there lying: a day stretched
 * by a 06:30 task showed "06" pinned to the very top of the grid, which is 06:30. An hour that is
 * not on the grid is simply not drawn.
 */
@Composable
private fun HourRuler(window: DayWindow, hourHeight: Dp) {
    val first = window.startMinute / 60
    val last = (window.endMinute + 59) / 60
    val labelled = (first..last).filter {
        it % LABEL_EVERY_HOURS == 0 && it * 60 >= window.startMinute && it * 60 <= window.endMinute
    }

    Box(modifier = Modifier.width(RulerWidth).fillMaxHeight().testTag("grid-ruler")) {
        labelled.forEach { hour ->
            // Midnight reads 00, not 24 — a window stretched to the end of the day would
            // otherwise label an hour that no clock has.
            val onTheClock = hour % 24
            val spoken = formatMinuteOfDay(onTheClock * 60)
            Text(
                text = "%02d".format(onTheClock),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .offset(y = window.offsetOf(hour * 60, hourHeight))
                    // Said the way his phone says times, as the rest of the app does.
                    .semantics { contentDescription = spoken }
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
