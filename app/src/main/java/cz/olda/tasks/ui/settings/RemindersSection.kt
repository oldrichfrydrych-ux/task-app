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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue

/**
 * Reminders: whether Android is letting them through, and what one sounds like.
 *
 * **The Play button is here for one reason.** A notification channel's sound cannot be changed
 * after the channel exists, so giving reminders this app's own tone means creating a second
 * channel and deleting the first - which throws away whatever Olda set on it by hand and cannot
 * be undone. So the tone is offered for a listen first, through the player's notification
 * attributes, which means it rides the notification volume and routes exactly as the real
 * reminder will.
 */
@Composable
fun RemindersSection(
    blocked: Boolean,
    onOpenSystemSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sounds = LocalSoundCue.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.settings_reminders),
            style = MaterialTheme.typography.titleMedium,
        )
        if (blocked) {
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
        TextButton(
            onClick = { sounds.play(Cue.Reminder) },
            modifier = Modifier.testTag("reminder-play"),
        ) {
            Text(stringResource(R.string.play_reminder_sound))
        }
    }
}
