package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.day.DayWindow
import cz.olda.tasks.data.day.FreeSlot
import cz.olda.tasks.ui.today.DayBlockRow

/**
 * How tall an hour is.
 *
 * The grid fits the screen and does not scroll, so this is what twelve hours plus the Anytime
 * strip and the Tomorrow row have to fit in: 12 × 32 = 384 dp. The cost is that the day is
 * compressed and a block is about one line of text tall, which is what the mockups draw and the
 * right trade for a view whose job is the *shape* of a day — the exact times are written on each
 * block for when the shape is not enough.
 */
val HourHeight: Dp = 32.dp

/** How wide the hour labels down the left are. */
private val RulerWidth: Dp = 26.dp

/** Hours are labelled every two, as the mockups show: 08, 10, 12 … */
private const val LABEL_EVERY_HOURS = 2

/**
 * The day as a grid: hours down the left, a block per timed task, the gaps dashed, and the now
 * line where the time is.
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
) {
    val minutes = (window.endMinute - window.startMinute).coerceAtLeast(60)
    val height = HourHeight * (minutes / 60f)

    Box(modifier = modifier.fillMaxWidth().height(height).testTag("day-grid")) {
        HourRuler(window)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = RulerWidth)
                .testTag("grid-body"),
        ) {
            val lane = maxWidth

            // Behind the blocks, which cannot overlap them anyway: the layout cuts the slots from
            // the drawn ranges, so no dashed "drop a task here" can ever sit under a block.
            slots.forEach { slot ->
                FreeSlotBand(
                    slot = slot,
                    modifier = Modifier
                        .offset(y = window.offsetOf(slot.startMinute))
                        .height(window.heightOf(slot.startMinute, slot.endMinute))
                        .fillMaxWidth(),
                )
            }

            rows.forEach { row ->
                val block = row.block
                Box(
                    modifier = Modifier
                        .offset(
                            x = lane * (block.column.toFloat() / block.columns),
                            y = window.offsetOf(block.drawnStartMinute),
                        )
                        .width(lane * (1f / block.columns))
                        .height(window.heightOf(block.drawnStartMinute, block.drawnEndMinute))
                        .padding(end = 2.dp, bottom = 1.dp),
                ) {
                    DayBlock(row = row, onOpenTask = onOpenTask)
                }
            }

            if (nowMinute != null && nowMinute in window.startMinute..window.endMinute) {
                Box(
                    modifier = Modifier
                        .offset(y = window.offsetOf(nowMinute))
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(MaterialTheme.colorScheme.error)
                        .testTag("grid-now"),
                )
            }
        }
    }
}

/** The hour numbers down the left, every two hours, each at its own height. */
@Composable
private fun HourRuler(window: DayWindow) {
    val first = window.startMinute / 60
    val last = (window.endMinute + 59) / 60
    val labelled = (first..last).filter { it % LABEL_EVERY_HOURS == 0 }

    Box(modifier = Modifier.width(RulerWidth).testTag("grid-ruler")) {
        labelled.forEach { hour ->
            Text(
                text = "%02d".format(hour),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .offset(y = window.offsetOf(hour * 60))
                    .semantics { contentDescription = "%02d:00".format(hour) }
                    .testTag("grid-hour-$hour"),
            )
        }
    }
}

/** How far down the grid a minute of the day sits. */
internal fun DayWindow.offsetOf(minute: Int): Dp =
    HourHeight * ((minute.coerceIn(startMinute, endMinute) - startMinute) / 60f)

/** How tall a span of the day is drawn. */
internal fun DayWindow.heightOf(from: Int, to: Int): Dp =
    HourHeight * ((to.coerceAtMost(endMinute) - from.coerceAtLeast(startMinute)).coerceAtLeast(0) / 60f)
