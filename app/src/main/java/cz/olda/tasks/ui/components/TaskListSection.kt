package cz.olda.tasks.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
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

    // One date column for the whole section, as wide as its widest date, so the titles start in
    // the same place instead of stepping in and out with the length of each row's date. A row
    // cannot work this out by itself: what decides it is what its neighbours say.
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    // Both of a row's lines count: the day and the time of day sit one above the other, so the
    // column has to hold whichever of them is wider.
    val timeLines = rows.flatMap { rowTime(it.item.task, showDate).lines }
    val timeColumn = remember(timeLines, timeStyle, density) {
        val widest = timeLines
            .maxOfOrNull { measurer.measure(it, timeStyle, softWrap = false).size.width }
            ?: 0
        if (widest > 0) with(density) { widest.toDp() } else null
    }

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

