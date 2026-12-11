package cz.olda.tasks.ui.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.data.focus.elapsedMillis

/**
 * The line on Today that says a session is running and takes you back to it: the time so far, and
 * the task it is for. State in and a callback out, so a test can draw it without a ViewModel.
 * [taskTitle] is null for a session with no task, which the chip then calls simply "Focus".
 */
@Composable
fun RunningChip(
    elapsedText: String,
    taskTitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .testTag("focus-chip")
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            // 48 dp, as every other thing here that is tapped: the chip is a thin line, not a thin target.
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The one coloured thing on the chip: the running light.
        Spacer(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(
            text = elapsedText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = taskTitle ?: stringResource(R.string.focus_title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * [RunningChip] for whatever the focus screen's state is at [now]: nothing at all unless a session
 * is open. A break is not a session, so there is no chip in one - the tab is where that is.
 *
 * Draws nothing rather than an empty box when nothing is running, so the column it sits in does
 * not reserve a gap for it.
 */
@Composable
fun RunningChipFor(ui: FocusUi?, now: Long, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val session = ui?.state?.session ?: return
    RunningChip(
        elapsedText = formatClock(elapsedMillis(session, now)),
        taskTitle = ui.taskTitle,
        onClick = onClick,
        modifier = modifier,
    )
}

/**
 * The chip as Today wears it: reads the ViewModel and its one-second tick. The tick is collected
 * **here**, inside the chip's own scope, so a second passing re-draws the chip and not the screen
 * around it.
 */
@Composable
fun RunningChipHost(viewModel: FocusViewModel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    // Not collected at all while nothing is running, so Today does not tick for no reason.
    if (ui?.state?.session == null) return
    val now by viewModel.now.collectAsStateWithLifecycle()
    RunningChipFor(ui, now, onClick, modifier)
}
