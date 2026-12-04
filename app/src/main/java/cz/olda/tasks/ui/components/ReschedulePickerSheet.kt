package cz.olda.tasks.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Where a task goes when Olda pushes it off today: three days worth a tap, and the calendar
 * behind them for everything else.
 *
 * Shaped like `RepeatPickerSheet`, which is the shape every short choice in this app has. Each row
 * carries the date it means — "next week" is a promise he should not have to check — and the row
 * he wants is usually the one whose date he recognises.
 *
 * **The hour is not here.** *Přeplánovat* moves the day and leaves the time of day exactly where
 * he put it; changing an hour is what task detail and the Day view's grid are for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReschedulePickerSheet(
    taskTitle: String,
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        ReschedulePickerContent(
            taskTitle = taskTitle,
            today = today,
            onPick = { date ->
                onPick(date)
                onDismiss()
            },
            onPickDate = { picking = true },
        )
    }

    if (picking) {
        // The picker counts in UTC midnights, which is exactly an epoch day times a day of millis.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = today.toEpochDay() * MILLIS_PER_DAY,
        )
        DatePickerDialog(
            // Cancel takes him back to the three rows, not out of the gesture altogether: he came
            // here to move the task, and backing out of the calendar is not backing out of that.
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let {
                            onPick(LocalDate.ofEpochDay(Math.floorDiv(it, MILLIS_PER_DAY)))
                            picking = false
                            onDismiss()
                        } ?: run { picking = false }
                    },
                    modifier = Modifier.testTag("reschedule-date-save"),
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) { DatePicker(state = pickerState) }
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

@Composable
internal fun ReschedulePickerContent(
    taskTitle: String,
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
    onPickDate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tomorrow = today.plusDays(1)
    val nextWeek = nextMonday(today)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
            .testTag("reschedule-picker"),
    ) {
        Text(
            text = stringResource(R.string.reschedule_title, taskTitle),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(bottom = 8.dp).testTag("reschedule-title"),
        )

        DayOption(
            text = stringResource(R.string.reschedule_today),
            date = today,
            tag = "reschedule-today",
            onClick = { onPick(today) },
        )
        DayOption(
            text = stringResource(R.string.reschedule_tomorrow),
            date = tomorrow,
            tag = "reschedule-tomorrow",
            onClick = { onPick(tomorrow) },
        )
        DayOption(
            text = stringResource(R.string.reschedule_next_week),
            date = nextWeek,
            tag = "reschedule-next-week",
            onClick = { onPick(nextWeek) },
        )
        DayOption(
            text = stringResource(R.string.reschedule_pick_date),
            date = null,
            tag = "reschedule-pick-date",
            onClick = onPickDate,
        )
    }
}

/**
 * The Monday after today — never today itself, even on a Monday. "Next week" said on a Monday
 * means the one coming, and a row that did nothing would be the app arguing with him.
 */
internal fun nextMonday(today: LocalDate): LocalDate =
    today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))

/** One row: what it is called, the day it means, and a thumb's worth of height. */
@Composable
private fun DayOption(text: String, date: LocalDate?, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (date != null) {
            Text(
                // The same formatter the rows themselves use, so the day on this sheet and the
                // day on the row it moves cannot be written differently.
                text = formatDueDay(date.toEpochDay(), weekday = true),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
