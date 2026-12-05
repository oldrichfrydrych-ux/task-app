package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cz.olda.tasks.ui.components.FoldingRow
import cz.olda.tasks.ui.components.FoldingRows
import cz.olda.tasks.ui.components.RowGestures

/** The radius the strip's two ends are rounded by. */
private val StripCorner = 10.dp

/** The tinted band's own clearance at the top and the bottom of the strip. */
private val StripEnd = 4.dp

/** Half the gap between two rows: each row carries it above and below its own content. */
private val StripGap = 1.dp

/**
 * The overdue tasks, as a tinted band above the grid, contributed to the `LazyColumn` Today owns.
 *
 * They have no place on today's clock — an overdue task has no time today, and giving it one would
 * be the app inventing a plan he did not make — but burying them is what the Phase 3 hide-repeats
 * work was careful not to do. So they sit above the ruler, visible and tickable, and out of the
 * day's own shape.
 *
 * **One item per row, and the band is painted by the rows themselves.** This is the one part of
 * Day view that can grow without limit - the day's own blocks are bounded by the grid - so it is
 * the one that has to be lazy, and a lazy list cannot have a container drawing a background behind
 * items it has not built. Each row paints the tint, carries [StripGap] of it above and below its
 * content in place of the gap the band used to put *between* rows, and the first and last rows
 * carry [StripEnd] and the rounded corners of the end they are at. Ticking the last row still
 * leaves a band to fold inside, because a row that is folding is still one of [rows].
 *
 * No `timeColumn`: a section measures one date column for all of its rows, and the strip does not,
 * so each row is as wide as its own date.
 */
internal fun LazyListScope.overdueRows(
    rows: FoldingRows,
    onOpenTask: (Long) -> Unit,
    onToggleDone: (Long) -> Unit,
    itemModifier: Modifier = Modifier,
    gestures: RowGestures? = null,
    gapAbove: Dp = 0.dp,
) {
    // Not the task list being empty: the last overdue row must be able to fold, and the strip has
    // to stay long enough to hold it while it does.
    if (rows.isEmpty) return
    val strip = rows.rows

    // Keyed by the task, not by the slot: without a key the row that moves up inherits the
    // gesture state of the row that left - settled at dismissed, so it is drawn off the screen
    // edge with the pill still in its place, a task that is still there and cannot be seen.
    itemsIndexed(
        items = strip,
        key = { _, row -> "overdue-strip/${row.item.task.id}" },
        contentType = { _, _ -> "overdue-row" },
    ) { index, row ->
        val id = row.item.task.id
        val first = index == 0
        val last = index == strip.lastIndex
        FoldingRow(
            item = row.item,
            // The fold is the same one every other list uses. The strip drew its rows straight
            // until Olda ticked one and said the gap just vanished: on a Today screen whose tasks
            // are mostly overdue, this strip is where nearly every tick lands, and it was the only
            // place in the app where a row he acted on left without folding. The spec had always
            // said otherwise - a row that leaves because of a gesture folds, wherever it is.
            folding = row.leaving,
            collapsing = rows.collapsing(row),
            entering = rows.entering(row),
            showDate = true,
            showList = true,
            timeColumn = null,
            asDone = row.asDone,
            gestures = gestures,
            onToggleDone = { if (!row.leaving) onToggleDone(id) },
            onClick = { if (!row.leaving) onOpenTask(id) },
            onGone = { rows.gone(id) },
            modifier = itemModifier
                .padding(top = if (first) gapAbove else 0.dp)
                .fillMaxWidth()
                .clip(
                    RoundedCornerShape(
                        topStart = if (first) StripCorner else 0.dp,
                        topEnd = if (first) StripCorner else 0.dp,
                        bottomStart = if (last) StripCorner else 0.dp,
                        bottomEnd = if (last) StripCorner else 0.dp,
                    ),
                )
                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                .padding(
                    top = if (first) StripEnd else StripGap,
                    bottom = if (last) StripEnd else StripGap,
                )
                .testTag("grid-overdue-row"),
        )
    }
}
