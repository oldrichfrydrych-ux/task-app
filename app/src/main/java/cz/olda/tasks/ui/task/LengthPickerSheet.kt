package cz.olda.tasks.ui.task

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R

/**
 * The lengths offered, in minutes. Six of them, which the design names: a handful covers nearly
 * everything, and anything else is a job for dragging a block's edge in the Day view.
 */
val LengthChoices: List<Int> = listOf(15, 30, 45, 60, 90, 120)

/** The longest a length may be. A block that cannot fit in a day is a typo, not a plan. */
const val MaxLengthMinutes = 24 * 60

/**
 * A length said the way Olda would say it: "45 min", "1 h", "1 h 30".
 *
 * Deliberately not "90 min" past the hour — the Day view writes these on blocks an hour or two
 * tall, and "1 h 30" is read at a glance where "90 min" has to be converted.
 */
fun formatLength(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "$rest min"
        rest == 0 -> "$hours h"
        else -> "$hours h $rest"
    }
}

/**
 * How long a task takes, set and cleared.
 *
 * The same shape as [RepeatPickerSheet] beside it, and for the same reason Olda gave on 28
 * November when he chose that one: a list of rows makes each common answer a single tap while
 * still showing what the app can do.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LengthPickerSheet(current: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LengthPickerContent(
            current = current,
            onPick = { minutes ->
                onPick(minutes)
                onDismiss()
            },
        )
    }
}

@Composable
internal fun LengthPickerContent(
    current: Int?,
    onPick: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
            .testTag("length-picker"),
    ) {
        Text(
            text = stringResource(R.string.length_choose),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Option(
            text = stringResource(R.string.length_none),
            ticked = current == null,
            tag = "none",
            onClick = { onPick(null) },
        )
        LengthChoices.forEach { minutes ->
            Option(
                text = formatLength(minutes),
                ticked = current == minutes,
                tag = "$minutes",
                onClick = { onPick(minutes) },
            )
        }
        CustomOption(current = current, onPick = onPick)
    }
}

/**
 * "Custom…", the row the spec ends the picker with, and the only way back to a length the six
 * choices do not hold.
 *
 * It is **ticked and shows its value** when the current length is one of those: a task that got
 * "20 min" from a typed `na 20 minut` would otherwise open a picker with nothing marked, where
 * every row he could tap destroyed the value and none could restore it.
 */
@Composable
private fun CustomOption(current: Int?, onPick: (Int?) -> Unit) {
    val isCustom = current != null && current !in LengthChoices
    var open by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    val minutes = typed.toIntOrNull()
    val valid = minutes != null && minutes > 0 && minutes <= MaxLengthMinutes

    Option(
        text = if (isCustom) {
            stringResource(R.string.length_custom_value, formatLength(current!!))
        } else {
            stringResource(R.string.length_custom)
        },
        ticked = isCustom,
        tag = "custom",
        onClick = {
            typed = if (isCustom) current.toString() else ""
            open = true
        },
    )

    if (open) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            OutlinedTextField(
                value = typed,
                onValueChange = { entered -> typed = entered.filter(Char::isDigit).take(4) },
                label = { Text(stringResource(R.string.length_custom_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag("length-custom-field"),
            )
            TextButton(
                onClick = { minutes?.let(onPick) },
                enabled = valid,
                modifier = Modifier.testTag("length-custom-save"),
            ) { Text(stringResource(R.string.length_custom_save)) }
        }
    }
}

/** One row. Its ticked state carries a tag of its own, so a test can see which one is marked. */
@Composable
private fun Option(text: String, ticked: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("length-$tag")
            .padding(vertical = 14.dp),
    ) {
        Text(
            text = if (ticked) "✓" else " ",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag(if (ticked) "length-$tag-ticked" else "length-$tag-plain"),
        )
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}
