package cz.olda.tasks.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.sound.SoundLevel

/**
 * The whole sound design's one switch: everything, the two that matter, or nothing.
 *
 * Three levels rather than a toggle per sound, because six switches would be six decisions where
 * one is enough — and rather than a volume slider, because the phone's volume is the volume. The
 * middle one is the default: a tick and a finished day are worth hearing unasked, the rest is not.
 *
 * Reminders are **not** governed by this. A reminder is a notification, the phone's own notification
 * settings already rule it, and silencing the interface should not silence being reminded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundSection(
    current: SoundLevel,
    onPick: (SoundLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.settings_sounds), style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SoundLevel.entries.forEachIndexed { index, level ->
                SegmentedButton(
                    selected = level == current,
                    onClick = { onPick(level) },
                    shape = SegmentedButtonDefaults.itemShape(index, SoundLevel.entries.size),
                    // docs/design.md asks for 48 dp of thumb; the default segment is shorter.
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sounds-${level.stored}"),
                ) {
                    Text(stringResource(level.label))
                }
            }
        }
    }
}

/** The row's own words. Kept here rather than in the enum: `SoundLevel` is Phase 8 code. */
private val SoundLevel.label: Int
    get() = when (this) {
        SoundLevel.All -> R.string.sounds_all
        SoundLevel.Important -> R.string.sounds_important
        SoundLevel.Off -> R.string.sounds_off
    }
