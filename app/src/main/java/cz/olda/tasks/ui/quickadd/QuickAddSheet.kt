package cz.olda.tasks.ui.quickadd

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import android.text.format.DateFormat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.olda.tasks.R
import cz.olda.tasks.ui.task.LengthPickerSheet
import cz.olda.tasks.ui.task.RepeatPickerSheet
import cz.olda.tasks.ui.AppViewModelProvider
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val MILLIS_PER_DAY = 86_400_000L

/** Which picker is open. Saved, so a rotation does not close it. */
private enum class Picker { None, Date, Time, List, Priority, Repeat, Length }

/** One line of text, plus a date, list and priority, becomes a task. Phase 2 teaches it Czech and English dates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(
    onDismiss: () -> Unit,
    onSaved: (SavedTask) -> Unit = {},
    keyboard: KeyboardReserve = remember { KeyboardReserve() },
    viewModel: QuickAddViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    // Two states only: there or gone. A half-collapsed strip is the very thing this page replaced,
    // and allowing it breaks Back outright: Material's `settleToDismiss` collapses instead of
    // dismissing whenever the sheet is Expanded and a partially-expanded anchor exists, and such an
    // anchor appears as soon as the sheet is taller than half the screen — which it is, because the
    // keyboard's height is inside the content as `imePadding()` rather than in Material's insets.
    // Leaving PartiallyExpanded enabled made Back park the sheet at half screen for ever.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The field keeps its own saved text, so typing never waits on the ViewModel; it starts from the draft
    // stored there. Dismissing the sheet keeps the draft; only a successful save clears it.
    var text by rememberSaveable { mutableStateOf(viewModel.draftInput) }
    var picker by rememberSaveable { mutableStateOf(Picker.None) }

    fun save() {
        if (!state.canSave) return
        scope.launch {
            val saved = viewModel.save() ?: return@launch
            // Reported before the sheet goes, so the shell can start the pill from here.
            onSaved(saved)
            onDismiss()
        }
    }

    // The sheet is laid out around the keyboard rather than being resized by it: Material's own
    // insets are taken off, and the content reserves the keyboard's height itself. Without this
    // the sheet springs to its short height first and the keyboard shoves it up a second time,
    // which is two movements where there should be one.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        // Asked for here, before the rest of the content composes, so the keyboard rises with
        // the sheet rather than after it. There is no earlier hook: a sheet's content does not
        // exist until the sheet is being shown.
        LaunchedEffect(Unit) { focusRequester.requestFocus() }

        // How much room the keyboard needs, known before the keyboard is there. Reserving it on
        // the first frame is what lets Material settle the sheet at the height it will keep; see
        // [KeyboardReserve] for why the figure has to be remembered rather than asked for. Never
        // less than the keyboard currently on screen, so the first opening of a run - which has
        // nothing remembered - still keeps the field clear of it.
        val density = LocalDensity.current
        val liveKeyboard = with(density) { WindowInsets.ime.getBottom(density).toDp() }
        LaunchedEffect(liveKeyboard) { keyboard.sawKeyboard(liveKeyboard) }
        val reservedForKeyboard = maxOf(keyboard.height, liveKeyboard)

        // Nothing animates here. The sheet's own rise is Material's, the keyboard's is the
        // system's, and a third animation of ours — a grow out of the bottom-trailing corner,
        // where the add button sits — was the one that made the arrival read as a stumble. The
        // add button's coral comes back as the Uložit pill instead.
        Column(
            modifier = Modifier
                .padding(bottom = reservedForKeyboard)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        viewModel.setInput(it)
                    },
                    placeholder = { Text(stringResource(R.string.quick_add_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick-add-field")
                        .focusRequester(focusRequester),
                )
                TextButton(
                    onClick = ::save,
                    enabled = state.canSave,
                    modifier = Modifier.testTag("quick-add-save"),
                ) { Text(stringResource(R.string.save)) }
            }
            QuickAddChips(
                state = state,
                onPickDate = { picker = Picker.Date },
                onPickTime = { picker = Picker.Time },
                onPickList = { picker = Picker.List },
                onPickPriority = { picker = Picker.Priority },
                onPickRepeat = { picker = Picker.Repeat },
                onPickLength = { picker = Picker.Length },
            )
        }
    }

    when (picker) {
        Picker.None -> Unit
        Picker.Date -> DatePickerSheetDialog(
            current = state.dueDate,
            onPick = { viewModel.setDate(it); picker = Picker.None },
            onDismiss = { picker = Picker.None },
        )
        Picker.Time -> TimePickerSheetDialog(
            current = state.dueMinute,
            onPick = { viewModel.setMinute(it); picker = Picker.None },
            onDismiss = { picker = Picker.None },
        )
        Picker.List -> ChoiceDialog(
            title = stringResource(R.string.quick_add_choose_list),
            choices = state.lists.map { Choice(it.id, it.name, "quick-add-list-option-${it.id}") },
            selected = state.listId,
            onPick = { viewModel.setList(it); picker = Picker.None },
            onDismiss = { picker = Picker.None },
        )
        Picker.Priority -> ChoiceDialog(
            title = stringResource(R.string.quick_add_choose_priority),
            choices = (1..4).map { Choice(it.toLong(), priorityLabel(it), "quick-add-priority-option-$it") },
            selected = state.priority.toLong(),
            onPick = { viewModel.setPriority(it.toInt()); picker = Picker.None },
            onDismiss = { picker = Picker.None },
        )
        // The weekly row names this day: the date on the chips, or today when there is none.
        Picker.Repeat -> RepeatPickerSheet(
            current = state.recurrence,
            anchor = state.dueDate ?: LocalDate.now(),
            onPick = { viewModel.setRecurrence(it) },
            onDismiss = { picker = Picker.None },
        )
        Picker.Length -> LengthPickerSheet(
            current = state.durationMinutes,
            onPick = { viewModel.setLength(it) },
            onDismiss = { picker = Picker.None },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerSheetDialog(current: LocalDate?, onPick: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    // The picker counts in UTC midnights, which is exactly an epoch day times a day of millis.
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = (current ?: LocalDate.now()).toEpochDay() * MILLIS_PER_DAY,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let {
                        onPick(LocalDate.ofEpochDay(Math.floorDiv(it, MILLIS_PER_DAY)))
                    } ?: onDismiss()
                },
                modifier = Modifier.testTag("quick-add-date-save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            if (current != null) {
                TextButton(onClick = { onPick(null) }, modifier = Modifier.testTag("quick-add-date-clear")) {
                    Text(stringResource(R.string.clear))
                }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    ) { DatePicker(state = pickerState) }
}

private data class Choice(val value: Long, val label: String, val tag: String)

/** A short list of options in a dialog; the chosen one is marked in bold. */
@Composable
private fun ChoiceDialog(
    title: String,
    choices: List<Choice>,
    selected: Long,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                choices.forEach { choice ->
                    Text(
                        text = choice.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (choice.value == selected) FontWeight.Bold else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPick(choice.value) }
                            .padding(vertical = 12.dp)
                            .testTag(choice.tag),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The same time picker task detail uses, with quick-add's own test tags. Clearing is left out:
 * in quick-add the time comes from what was typed, and deleting the words clears it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerSheetDialog(current: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val pickerState = rememberTimePickerState(
        initialHour = (current ?: (9 * 60)) / 60,
        initialMinute = (current ?: (9 * 60)) % 60,
        is24Hour = DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state = pickerState) },
        confirmButton = {
            TextButton(
                onClick = { onPick(pickerState.hour * 60 + pickerState.minute) },
                modifier = Modifier.testTag("quick-add-time-save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
