package cz.olda.tasks.ui.task

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.data.focus.TaskRun
import cz.olda.tasks.ui.components.formatFocusTime

/**
 * What the timer has done for this task, and the way to do more: the time already recorded, a line
 * saying a session on it is open (when one is), and the Focus button.
 *
 * The total and the running line are two things on purpose. The total is closed sessions only, so
 * it does not creep while a session runs; the running line says one is open and leaves its time to
 * the Focus tab, where it ticks.
 *
 * State in and a callback out, like the cards beside it, so a test can draw any state.
 */
@Composable
internal fun TaskFocusCard(focus: TaskFocus, onFocus: () -> Unit, modifier: Modifier = Modifier) {
    DetailCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = DetailCardPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = stringResource(R.string.task_focus_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val none = focus.closedMillis <= 0
                    Text(
                        text = if (none) stringResource(R.string.task_focus_none) else formatFocusTime(focus.closedMillis),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (none) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.testTag("task-focus-total"),
                    )
                }
                // 48 dp like every other thing tapped on this page; Material's own button is 40.
                FilledTonalButton(
                    onClick = onFocus,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("task-focus-button"),
                ) { Text(stringResource(R.string.task_focus_button)) }
            }
            if (focus.run != TaskRun.Idle) {
                Text(
                    text = stringResource(
                        if (focus.run == TaskRun.Paused) R.string.task_focus_paused else R.string.task_focus_running,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("task-focus-running"),
                )
            }
        }
    }
}
