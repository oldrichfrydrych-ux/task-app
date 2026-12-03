package cz.olda.tasks.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue

/** Asks before deleting, spelling out what happens to whatever the thing holds. */
@Composable
internal fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Smazáno lives here rather than at each caller's delete: this dialog is the one door every
    // delete in the app goes through, and a dismissed dialog deleted nothing, so it stays silent.
    val sounds = LocalSoundCue.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = { sounds.play(Cue.Delete); onConfirm() },
                modifier = Modifier.testTag("delete-confirm"),
            ) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("delete-cancel")) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
