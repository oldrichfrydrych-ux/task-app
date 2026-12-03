package cz.olda.tasks.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R

/**
 * Reminders: whether Android is letting them through.
 *
 * This section briefly had a Play button, so the tone could be heard before the channel it
 * belongs to was created - a channel's sound cannot be changed afterwards, so the swap deleted a
 * channel and could not be undone. The tone is approved and the channel exists, so the button has
 * gone: from here the sound belongs to `reminders_v2`, and Android's own notification settings
 * are where it is heard and changed.
 *
 * Which leaves it with nothing of its own, so **it draws nothing at all unless [blocked]**. With
 * the button gone and reminders working - the ordinary case - a heading here would be a title
 * with a gap under it.
 */
@Composable
fun RemindersSection(
    blocked: Boolean,
    onOpenSystemSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!blocked) return
    Column(
        modifier = modifier.fillMaxWidth().testTag("settings-reminders"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_reminders),
            style = MaterialTheme.typography.titleMedium,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().testTag("settings-reminders-blocked"),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminders_blocked),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedButton(onClick = onOpenSystemSettings) {
                    Text(stringResource(R.string.open_notification_settings))
                }
            }
        }
    }
}
