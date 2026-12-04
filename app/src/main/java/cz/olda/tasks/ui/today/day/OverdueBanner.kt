package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.components.FoldingRow
import cz.olda.tasks.ui.components.RowGestures
import cz.olda.tasks.ui.components.rememberFoldingRows

/**
 * The overdue tasks, as a tinted banner above the grid.
 *
 * They have no place on today's clock — an overdue task has no time today, and giving it one would
 * be the app inventing a plan he did not make — but burying them is what the Phase 3 hide-repeats
 * work was careful not to do. So they sit above the ruler, visible and tickable, and out of the
 * day's own shape.
 */
@Composable
fun OverdueBanner(
    tasks: List<TaskWithList>,
    onOpenTask: (Long) -> Unit,
    onToggleDone: (Long) -> Unit,
    modifier: Modifier = Modifier,
    gestures: RowGestures? = null,
) {
    val folding = rememberFoldingRows(tasks)
    // Not `tasks.isEmpty()`: the last overdue row must be able to fold, and the strip has to
    // stay long enough to hold it while it does.
    if (folding.isEmpty) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
            .padding(vertical = 4.dp)
            .testTag("grid-overdue"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Keyed by the task, not by the slot: without a key the row that moves up inherits the
        // gesture state of the row that left - settled at dismissed, so it is drawn off the
        // screen edge with the pill still in its place, a task that is still there and cannot
        // be seen.
        //
        // The fold is the same one every other list uses. The strip drew its rows straight until
        // Olda ticked one and said the gap just vanished: on a Today screen whose tasks are
        // mostly overdue, this strip is where nearly every tick lands, and it was the only place
        // in the app where a row he acted on left without folding. The spec had always said
        // otherwise - a row that leaves because of a gesture folds, wherever it is.
        //
        // No `timeColumn`: a section measures one date column for all its rows, and the strip
        // does not, so each row is as wide as its own date.
        folding.rows.forEach { row ->
            val id = row.item.task.id
            key(id) {
                FoldingRow(
                    item = row.item,
                    folding = row.leaving,
                    collapsing = folding.collapsing(row),
                    entering = folding.entering(row),
                    showDate = true,
                    showList = true,
                    timeColumn = null,
                    asDone = row.asDone,
                    gestures = gestures,
                    onToggleDone = { if (!row.leaving) onToggleDone(id) },
                    onClick = { if (!row.leaving) onOpenTask(id) },
                    onGone = { folding.gone(id) },
                )
            }
        }
    }
}
