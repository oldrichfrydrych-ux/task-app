package cz.olda.tasks.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.day.DayLayout
import cz.olda.tasks.data.day.DayWindow
import cz.olda.tasks.ui.components.formatMinuteOfDay
import cz.olda.tasks.ui.components.formatLength
import cz.olda.tasks.ui.theme.parseHex

/** The bar is a shape, not a row of numbers, so it stays thin. */
private val BarHeight = 8.dp

/**
 * Today at a glance: one bar split by list colour across the day's [open] tasks, and under it how
 * many of the day's tasks are already done.
 *
 * Beside the done count, [freeMinutes] is how much of the day's planning hours nothing is booked
 * in — the second number the mockups asked for, which the Phase 1 look plan had to park because
 * nothing in the app wrote a length yet. It is null before the first emission, and then the line
 * is the done count alone.
 *
 * Nothing is drawn on a day with no tasks at all: there would be nothing to glance at, and the
 * empty state already says so.
 */
@Composable
fun DayGlance(
    open: List<TaskWithList>,
    doneCount: Int,
    freeMinutes: Int? = null,
    layout: DayLayout? = null,
    rows: List<DayBlockRow> = emptyList(),
    nowMinute: Int? = null,
    modifier: Modifier = Modifier,
) {
    if (open.isEmpty() && doneCount == 0) return

    // One segment per list, in the order the lists first appear, so the bar does not reshuffle
    // itself every time the database re-emits the same day.
    val shares = remember(open) {
        open.groupBy { it.listName }.map { (name, rows) -> Triple(name, rows.first().listColorHex, rows.size) }
    }
    val fallback = MaterialTheme.colorScheme.onSurfaceVariant
    val byList = shares.joinToString(", ") { (name, _, count) -> "$name $count" }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (layout != null) {
            DayMiniature(window = layout.window, rows = rows, nowMinute = nowMinute)
        } else if (shares.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(BarHeight)
                    .semantics { contentDescription = byList }
                    .testTag("glance-bar"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                shares.forEach { (_, hex, count) ->
                    Box(
                        modifier = Modifier
                            .weight(count.toFloat())
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(BarHeight / 2))
                            .background(parseHex(hex) ?: fallback),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.glance_done, doneCount, doneCount + open.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("glance-done"),
            )
            if (freeMinutes != null) {
                Text(
                    text = stringResource(R.string.glance_free, formatLength(freeMinutes)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("glance-free"),
                )
            }
        }
    }
}

/**
 * The day in miniature: the same hours as the grid compressed to one line, each task a mark in its
 * list's colour, with the now marker on it.
 *
 * Its window is the grid's own, so a 06:30 task sits at the very left of both — this is the same
 * "computed once" rule the number and the dashed slots follow. The marks are drawn rather than
 * composed, so the line carries a description listing them by time: what a test reads here is what
 * a screen reader reads.
 */
@Composable
private fun DayMiniature(
    window: DayWindow,
    rows: List<DayBlockRow>,
    nowMinute: Int?,
) {
    val fallback = MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.surfaceVariant
    val nowColour = MaterialTheme.colorScheme.error
    val span = (window.endMinute - window.startMinute).coerceAtLeast(1).toFloat()
    // A loop rather than joinToString: formatMinuteOfDay is composable and respects his 12/24-hour
    // setting, and joinToString's transform is stored rather than inlined, so it cannot call one.
    val parts = mutableListOf<String>()
    for (row in rows) {
        parts += "${formatMinuteOfDay(row.block.startMinute)} ${row.task.listName}"
    }
    val byTime = parts.joinToString(", ")
    val showNow = nowMinute != null && nowMinute in window.startMinute..window.endMinute

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(BarHeight)
            .clip(RoundedCornerShape(BarHeight / 2))
            .semantics { contentDescription = byTime }
            .testTag("glance-miniature"),
    ) {
        val lane = maxWidth
        Canvas(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            drawRect(color = track, size = size)
            rows.forEach { row ->
                val from = (row.block.drawnStartMinute - window.startMinute) / span
                val to = (row.block.drawnEndMinute - window.startMinute) / span
                val left = from.coerceIn(0f, 1f) * size.width
                val right = to.coerceIn(0f, 1f) * size.width
                drawRect(
                    color = parseHex(row.task.listColorHex) ?: fallback,
                    topLeft = Offset(left, 0f),
                    size = Size((right - left).coerceAtLeast(MIN_MARK_PX), size.height),
                )
            }
        }
        if (showNow) {
            val at = ((nowMinute!! - window.startMinute) / span).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .offset(x = lane * at)
                    .fillMaxHeight()
                    .width(2.dp)
                    .background(nowColour)
                    .testTag("glance-miniature-now"),
            )
        }
    }
}

/** A task too short to see at this scale still gets a visible tick. */
private const val MIN_MARK_PX = 3f
