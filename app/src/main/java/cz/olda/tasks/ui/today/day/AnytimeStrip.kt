package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.theme.parseHex

/**
 * The day's untimed tasks, as chips in their list's colour, under the grid.
 *
 * **"Untimed", not "undated".** These are tasks dated to this day that have no time yet — which is
 * exactly the List view's own Anytime section. Every undated task in the app would put rows in the
 * Day view that the List view does not show, and would pour most of the Inbox into a strip with no
 * natural end.
 *
 * This strip is the source: it is what he drags *from* to schedule something, which is why it
 * wraps rather than scrolling sideways — a drag source you have to scroll to first is a bad one.
 */
@Composable
fun AnytimeStrip(
    tasks: List<TaskWithList>,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
    drag: DayDragState? = null,
    onDrop: (Long, Int) -> Unit = { _, _ -> },
) {
    if (tasks.isEmpty()) return

    Column(modifier = modifier.testTag("anytime-strip"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.grid_anytime),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tasks.forEach { row ->
                AnytimeChip(
                    row = row,
                    onOpenTask = onOpenTask,
                    lifted = drag?.liftedTaskId == row.task.id,
                    // The same gesture as a block in the grid, with the same result: that is how
                    // an untimed task gets a time.
                    liftModifier = if (drag != null) {
                        Modifier.liftable(row.task.id, drag, onDrop)
                    } else {
                        Modifier
                    },
                    // The same guard the grid.s blocks have: a long press he thought better of
                    // must not open the task on release.
                    onLifted = { id -> drag?.consumeLift(id) == true },
                )
            }
        }
    }
}

@Composable
private fun AnytimeChip(
    row: TaskWithList,
    onOpenTask: (Long) -> Unit,
    liftModifier: Modifier = Modifier,
    lifted: Boolean = false,
    onLifted: (Long) -> Boolean = { false },
) {
    val task = row.task
    val colour = parseHex(row.listColorHex) ?: MaterialTheme.colorScheme.primary

    Text(
        text = task.title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (task.done) 0.55f else 1f),
        textDecoration = if (task.done) TextDecoration.LineThrough else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = liftModifier
            // A lifted chip says so: it rises under the thumb. Without this the headline gesture
            // of the whole view - dragging an untimed task into the day - was done blind, since a
            // chip is not one of the grid.s blocks and nothing followed the finger at all.
            .shadow(if (lifted) 8.dp else 0.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(colour.copy(alpha = 0.12f))
            .border(1.dp, colour.copy(alpha = 0.5f), RoundedCornerShape(50))
            .clickable { if (!onLifted(task.id)) onOpenTask(task.id) }
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(if (lifted) "anytime-chip-${task.id}-lifted" else "anytime-chip-${task.id}"),
    )
}
