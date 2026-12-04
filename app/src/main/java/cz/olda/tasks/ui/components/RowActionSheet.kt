package cz.olda.tasks.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R

/**
 * The rest of the actions, under a long press.
 *
 * **All four, including the two already on the swipes.** Olda decided that on 4 December: a menu
 * that hides what you already have on a gesture makes you remember which gesture is which, and
 * remembering is the thing this app is for. So the sheet is the whole set, always in the same
 * order, and the swipes are the shortcuts to two of them.
 *
 * Shaped like [ReschedulePickerSheet], which is the shape every short choice in this app has.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RowActionSheet(
    taskTitle: String,
    onPick: (SwipeAction) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        RowActionSheetContent(
            taskTitle = taskTitle,
            onPick = { action ->
                onPick(action)
                onDismiss()
            },
        )
    }
}

@Composable
internal fun RowActionSheetContent(
    taskTitle: String,
    onPick: (SwipeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
            .testTag("row-action-sheet"),
    ) {
        Text(
            text = stringResource(R.string.row_actions_title, taskTitle),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(bottom = 8.dp).testTag("row-action-title"),
        )

        ActionOption(SwipeAction.Done, R.string.row_actions_done, "row-action-done", onPick)
        ActionOption(SwipeAction.Tomorrow, R.string.row_actions_tomorrow, "row-action-tomorrow", onPick)
        ActionOption(SwipeAction.Reschedule, R.string.row_actions_reschedule, "row-action-reschedule", onPick)
        ActionOption(SwipeAction.Delete, R.string.row_actions_delete, "row-action-delete", onPick)
    }
}

/** One action: its icon, its name, and a thumb's worth of height. */
@Composable
private fun ActionOption(
    action: SwipeAction,
    label: Int,
    tag: String,
    onPick: (SwipeAction) -> Unit,
) {
    // Only Smazat is coloured: it is the one row here that cannot be taken back by doing it again.
    val colour = if (action == SwipeAction.Delete) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onPick(action) }
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = action.glyph(),
            contentDescription = null,
            tint = colour,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyLarge,
            color = colour,
        )
    }
}
