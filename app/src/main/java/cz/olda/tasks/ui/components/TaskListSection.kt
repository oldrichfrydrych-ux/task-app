package cz.olda.tasks.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.TaskWithList

/**
 * A header (tagged with [headerModifier]) and its rows, each showing its date when [showDate]
 * and its list name unless [showList] is off - which is for screens where every row is in the
 * same list, such as the Inbox.
 * Renders nothing at all when there is nothing to show.
 *
 * A row Olda acted on does not simply vanish. Ticking it, or swiping it to *Hotovo* or *Smazat*,
 * writes to the repository, which re-emits this list without that row - so the row has to outlive
 * its own data to animate at all: the section keeps drawing it, as done, until it has folded away.
 * Only rows he acted on are held - rows leave for many other reasons, and folding a search result
 * on every keystroke would be absurd - which is what [LocalCompletionTracker] is for. The header
 * is held too, so it cannot disappear out from over a row that is still folding.
 */
@Composable
fun TaskListSection(
    title: String?,
    items: List<TaskWithList>,
    onToggleDone: (Long) -> Unit,
    onClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    showDate: Boolean = false,
    showList: Boolean = true,
    gestures: RowGestures? = null,
) {
    val folding = rememberFoldingRows(items)
    if (folding.isEmpty) return
    val rows = folding.rows
    val timeColumn = rememberTimeColumn(rows, showDate)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = headerModifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        rows.forEach { row ->
            val id = row.item.task.id
            key(id) {
                FoldingRow(
                    item = row.item,
                    folding = row.leaving,
                    collapsing = folding.collapsing(row),
                    entering = folding.entering(row),
                    showDate = showDate,
                    showList = showList,
                    timeColumn = timeColumn,
                    onToggleDone = { if (!row.leaving) onToggleDone(id) },
                    onClick = { if (!row.leaving) onClick(id) },
                    asDone = row.asDone,
                    gestures = gestures,
                    onGone = { folding.gone(id) },
                )
            }
        }
    }
}

/**
 * The same section as [TaskListSection], contributed to a `LazyColumn` the screen owns.
 *
 * Two things a screen has to do for it, because a lazy builder block is not a composable scope and
 * cannot call either: [rememberFoldingRows] for [rows] and [rememberTimeColumn] for [timeColumn].
 *
 * **Keys are composite, not the bare task id.** The fold deliberately keeps a held copy of a task
 * in its old section while the live copy is already in the new one - swipe a Friday task to *Zítra*
 * and both are in one list - and a lazy list requires its keys to be unique across the whole list,
 * so a bare id is `IllegalArgumentException: Key ... was already used` on one gesture.
 *
 * **The gaps are per item, because a lazy list's `verticalArrangement` is one value for all of
 * them:** [gapAbove] goes above whichever of the section's items comes first, [rowGap] between the
 * rest. Outside each row's fold, so the gap behaves exactly as `spacedBy` does today - it holds its
 * place while the collapsed row is still in the list.
 */
internal fun LazyListScope.taskListSection(
    section: String,
    title: String?,
    rows: FoldingRows,
    timeColumn: Dp?,
    onToggleDone: (Long) -> Unit,
    onClick: (Long) -> Unit,
    headerModifier: Modifier = Modifier,
    itemModifier: Modifier = Modifier,
    showDate: Boolean = false,
    showList: Boolean = true,
    gestures: RowGestures? = null,
    gapAbove: Dp = 0.dp,
    rowGap: Dp = 6.dp,
) {
    // A section with nothing in it draws no title: Upcoming's bare-date row exists precisely
    // because of that, and a row that is folding is still in `rows`, so the header cannot vanish
    // out from over it.
    if (rows.isEmpty) return

    if (title != null) {
        item(key = "$section/header", contentType = "header") {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = itemModifier
                    .padding(top = gapAbove)
                    .then(headerModifier)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }

    itemsIndexed(
        items = rows.rows,
        key = { _, row -> "$section/${row.item.task.id}" },
        contentType = { _, _ -> "row" },
    ) { index, row ->
        val id = row.item.task.id
        FoldingRow(
            item = row.item,
            folding = row.leaving,
            collapsing = rows.collapsing(row),
            entering = rows.entering(row),
            showDate = showDate,
            showList = showList,
            timeColumn = timeColumn,
            onToggleDone = { if (!row.leaving) onToggleDone(id) },
            onClick = { if (!row.leaving) onClick(id) },
            asDone = row.asDone,
            gestures = gestures,
            onGone = { rows.gone(id) },
            // The first row takes the section's own gap only when there is no header above it.
            modifier = itemModifier.padding(top = if (index > 0 || title != null) rowGap else gapAbove),
        )
    }
}

/**
 * One date column for a whole section, as wide as its widest date, so the titles start in the same
 * place instead of stepping in and out with the length of each row's date. A row cannot work this
 * out by itself: what decides it is what its neighbours say.
 *
 * **This stays eager on purpose, and it is the one thing a lazy list does not make lazy.** It
 * measures every row's date lines, on screen or not, because the column's width is a property of
 * the whole section. At two hundred rows that is two hundred dates formatted and measured before
 * the first frame. Inherent to aligning titles after one column, not a defect to fix here - and
 * not something to "optimise" into measuring only the visible rows, which would make the column
 * change width as Olda scrolls.
 */
@Composable
internal fun rememberTimeColumn(rows: List<Folding>, showDate: Boolean): Dp? {
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    // Both of a row's lines count: the day and the time of day sit one above the other, so the
    // column has to hold whichever of them is wider.
    val timeLines = rows.flatMap { rowTime(it.item.task, showDate).lines }
    return remember(timeLines, timeStyle, density) {
        val widest = timeLines
            .maxOfOrNull { measurer.measure(it, timeStyle, softWrap = false).size.width }
            ?: 0
        if (widest > 0) with(density) { widest.toDp() } else null
    }
}

