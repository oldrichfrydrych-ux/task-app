package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.components.TaskRow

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
) {
    if (tasks.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
            .padding(vertical = 4.dp)
            .testTag("grid-overdue"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tasks.forEach { row ->
            TaskRow(
                item = row,
                onToggleDone = { onToggleDone(row.task.id) },
                onClick = { onOpenTask(row.task.id) },
                showDate = true,
            )
        }
    }
}
