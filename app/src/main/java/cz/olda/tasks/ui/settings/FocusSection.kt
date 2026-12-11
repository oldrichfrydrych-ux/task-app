package cz.olda.tasks.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.focus.FocusRun

/**
 * The four numbers of a focus run he can change. Each knows its own key, how it is stored, and the
 * range a sensible value lives in; **zero is outside every range**, so a round of no minutes or a
 * set of no rounds cannot be stored from here.
 *
 * Lengths are stored in milliseconds and the set in rounds, as text, the way `FocusRepository` and
 * `FocusViewModel` read them.
 */
enum class FocusLength(
    val key: String,
    val label: Int,
    val min: Int,
    val max: Int,
    val step: Int,
    val default: Int,
    private val millisPerUnit: Long,
) {
    Pomodoro(SettingsRepository.FOCUS_POMODORO_MILLIS, R.string.focus_length_pomodoro, 5, 90, 5, (FocusRun.DEFAULT_POMODORO_MILLIS / MINUTE).toInt(), MINUTE),
    ShortBreak(SettingsRepository.FOCUS_SHORT_BREAK_MILLIS, R.string.focus_length_short_break, 1, 30, 1, (FocusRun.DEFAULT_SHORT_BREAK_MILLIS / MINUTE).toInt(), MINUTE),
    LongBreak(SettingsRepository.FOCUS_LONG_BREAK_MILLIS, R.string.focus_length_long_break, 5, 60, 5, (FocusRun.DEFAULT_LONG_BREAK_MILLIS / MINUTE).toInt(), MINUTE),
    RoundsPerSet(SettingsRepository.FOCUS_ROUNDS_PER_SET, R.string.focus_length_rounds, 1, 12, 1, FocusRun.DEFAULT_ROUNDS_PER_SET, 1L),
    ;

    /** Whether [value] (minutes, or rounds) may be stored. */
    fun accepts(value: Int): Boolean = value in min..max

    /** What goes in the settings table for [value]. */
    fun stored(value: Int): String = (value * millisPerUnit).toString()

    /** [text] as it was stored back to minutes or rounds; the default for anything absent or unusable. */
    fun fromStored(text: String?): Int {
        val value = text?.toLongOrNull()?.div(millisPerUnit)?.toInt() ?: return default
        return if (accepts(value)) value else default
    }
}

private const val MINUTE = 60_000L

/** The values as the screen shows them, in minutes (and rounds). */
data class FocusLengths(
    val pomodoro: Int = FocusLength.Pomodoro.default,
    val shortBreak: Int = FocusLength.ShortBreak.default,
    val longBreak: Int = FocusLength.LongBreak.default,
    val roundsPerSet: Int = FocusLength.RoundsPerSet.default,
) {
    fun of(length: FocusLength): Int = when (length) {
        FocusLength.Pomodoro -> pomodoro
        FocusLength.ShortBreak -> shortBreak
        FocusLength.LongBreak -> longBreak
        FocusLength.RoundsPerSet -> roundsPerSet
    }
}

/**
 * Focus: how long a round and the breaks are, how many rounds make a set, and whether the phone
 * goes quiet while he focuses.
 *
 * The quiet is a bonus that needs Do Not Disturb access, which only he can give in Android's own
 * settings: so without it the row says so and offers the way there, and nothing else in the timer
 * depends on it.
 */
@Composable
fun FocusSection(
    lengths: FocusLengths,
    quietGranted: Boolean,
    onOpenQuietSettings: () -> Unit,
    onPick: (FocusLength, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().testTag("settings-focus"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.settings_focus), style = MaterialTheme.typography.titleMedium)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().testTag("focus-quiet-row"),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(if (quietGranted) R.string.focus_quiet_granted else R.string.focus_quiet_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("focus-quiet-explanation"),
                )
                if (!quietGranted) {
                    OutlinedButton(
                        onClick = onOpenQuietSettings,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("focus-quiet-open-settings"),
                    ) {
                        Text(stringResource(R.string.focus_quiet_open_settings))
                    }
                }
            }
        }
        FocusLength.entries.forEach { length ->
            LengthRow(length, lengths.of(length), onPick = { onPick(length, it) })
        }
    }
}

/** One number with a step either way. At an end of its range the button there does nothing. */
@Composable
private fun LengthRow(length: FocusLength, value: Int, onPick: (Int) -> Unit) {
    val name = stringResource(length.label)
    val tag = "focus-length-${length.name}"
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        StepButton(
            text = "\u2212",
            description = stringResource(R.string.focus_length_decrease, name),
            enabled = length.accepts(value - length.step),
            onClick = { onPick(value - length.step) },
            modifier = Modifier.testTag("$tag-minus"),
        )
        Text(
            text = if (length == FocusLength.RoundsPerSet) value.toString() else stringResource(R.string.focus_length_minutes, value),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 64.dp).testTag("$tag-value"),
        )
        StepButton(
            text = "+",
            description = stringResource(R.string.focus_length_increase, name),
            enabled = length.accepts(value + length.step),
            onClick = { onPick(value + length.step) },
            modifier = Modifier.testTag("$tag-plus"),
        )
    }
}

@Composable
private fun StepButton(text: String, description: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = description },
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge)
    }
}
