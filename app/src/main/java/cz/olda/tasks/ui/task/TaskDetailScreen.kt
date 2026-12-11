package cz.olda.tasks.ui.task

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.ui.components.ConfirmDeleteDialog
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.components.formatLength
import cz.olda.tasks.ui.components.formatMinuteOfDay
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.sound.confirmFeedback
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.parseHex
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * One task: every field editable in place, its subtasks, and delete.
 *
 * **Redesigned on 1 December 2026**, at Olda's word that the page "seems too bare". What was here
 * was ten stock Material controls stacked in a single column - two `OutlinedTextField`s, four
 * full-width `OutlinedButton`s, four `FilterChip`s and three `AssistChip`s - each with its own
 * height, corner and idea of where a label belongs, on a page that has no card, no grouping and
 * no colour. Everything the app had already decided about how it looks was missing from the one
 * screen where a task is actually read and changed.
 *
 * It is now five cards, in the app's own language: what the task says, where and when it is, how
 * it behaves, what the timer has recorded for it, and its subtasks. Each card rises into place a
 * beat after the one above it (see [arrivalOf]); the priority is a colour, down the edge of the
 * first card and in four pills on the third (see [PriorityPills]); and nothing on the page has a
 * border round it that is not round.
 *
 * Delete stays where Phase 1 put it, last and quiet, away from the title and the back arrow.
 */
@Composable
fun TaskDetailScreen(
    viewModel: TaskDetailViewModel,
    onBack: () -> Unit,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the Focus tab ready to start on this task; a caller with no timer leaves it out. */
    onFocus: (Long) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus by viewModel.focus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val task = state.task

    Column(modifier = modifier.fillMaxSize().testTag("screen-TaskDetail")) {
        ScreenHeader(
            title = stringResource(R.string.task_screen_title),
            titleModifier = Modifier.testTag("task-header"),
            onBack = onBack,
            backModifier = Modifier.testTag("task-back"),
        )
        // Nothing below shows until the task has loaded; a task that does not exist says so.
        // The page used to fade in as one block here. Each card now arrives on its own, which is
        // what carries the same job - hiding the instant Room answered - while saying something
        // about the page as well. The cards are composed, laid out and editable from the first
        // frame they exist; the arrival is a draw step only.
        if (task != null) {
            TaskFields(
                task = task,
                state = state,
                viewModel = viewModel,
                focus = focus,
                onFocus = { onFocus(task.id) },
                onOpenTask = onOpenTask,
                onDelete = { confirmingDelete = true },
            )
        } else if (state.loaded) {
            Text(
                text = stringResource(R.string.task_not_found),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(DetailPageMargin).testTag("task-not-found"),
            )
        }
    }

    if (confirmingDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.delete_task_title),
            message = stringResource(R.string.delete_task_with_subtasks),
            onConfirm = {
                confirmingDelete = false
                scope.launch {
                    viewModel.delete()
                    onBack()
                }
            },
            onDismiss = { confirmingDelete = false },
        )
    }
}

@Composable
private fun TaskFields(
    task: TaskEntity,
    state: TaskDetailState,
    viewModel: TaskDetailViewModel,
    focus: TaskFocus,
    onFocus: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Local text, seeded once: the field must not be rewritten by its own saves mid-typing.
    var title by rememberSaveable { mutableStateOf(task.title) }
    var notes by rememberSaveable { mutableStateOf(task.notes) }
    val currentList = state.lists.firstOrNull { it.id == task.listId }
    // Detail ticks do not go through `rememberCompletionUndo` - there is no undo snackbar here -
    // so this screen plays its own cue. Den splněn is never its to play: it has no idea what the
    // day holds, and the design leaves the finished day to Today.
    val sounds = LocalSoundCue.current
    val haptics = LocalHapticFeedback.current
    val confirm = remember { confirmFeedback() }
    // The ring is a graphic, so it takes the list's raw colour, exactly as a task row's does.
    val listColor = currentList?.colorHex?.let { parseHex(it) }
        ?: MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DetailPageMargin, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(DetailGap),
    ) {
        TaskHeadCard(
            task = task,
            listColor = listColor,
            title = title,
            onTitleChange = {
                title = it
                // An empty title is never saved; the stored one stays until a real one is typed.
                if (it.isNotBlank()) viewModel.setTitle(it.trim())
            },
            notes = notes,
            onNotesChange = { notes = it; viewModel.setNotes(it) },
            onToggleDone = {
                // Only the ring filling has a sound; emptying it again is silent.
                if (!task.done) {
                    sounds.play(Cue.Done)
                    haptics.performHapticFeedback(confirm)
                }
                viewModel.toggleDone()
            },
            modifier = Modifier.arriving(arrivalOf(0)),
        )

        WhereAndWhenCard(
            task = task,
            state = state,
            viewModel = viewModel,
            modifier = Modifier.arriving(arrivalOf(1)),
        )

        HowCard(
            task = task,
            state = state,
            viewModel = viewModel,
            modifier = Modifier.arriving(arrivalOf(2)),
        )

        // Arrives with the subtasks rather than a beat after them: the page's last card must still
        // start within the spec's window (see [arrivalOf]), and a fifth step would push it out.
        TaskFocusCard(
            focus = focus,
            onFocus = onFocus,
            modifier = Modifier.arriving(arrivalOf(3)),
        )

        // One level only: a subtask has no subtasks section and nothing to add one with.
        if (task.parentTaskId == null) {
            SubtaskCard(
                subtasks = state.subtasks,
                listColor = listColor,
                onToggle = { id ->
                    if (state.subtasks.firstOrNull { it.id == id }?.done == false) {
                        sounds.play(Cue.Done)
                        haptics.performHapticFeedback(confirm)
                    }
                    viewModel.toggleSubtaskDone(id)
                },
                onOpen = onOpenTask,
                onAdd = viewModel::addSubtask,
                modifier = Modifier.arriving(arrivalOf(3)),
            )
        }

        // Last on the page, away from the title and the back arrow: the most prominent control is
        // no longer destructive.
        Box(modifier = Modifier.arriving(arrivalOf(4))) {
            TextButton(onClick = onDelete, modifier = Modifier.testTag("task-delete")) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * Where the task lives and when it is due: its list, its heading, its date, its time.
 *
 * Four facts of the same kind, so one card of four identical rows separated by the theme's own
 * line colour - which is what they always were, dressed as two dropdown buttons and two more
 * buttons with a "Clear" text button hanging off each.
 */
@Composable
private fun WhereAndWhenCard(
    task: TaskEntity,
    state: TaskDetailState,
    viewModel: TaskDetailViewModel,
    modifier: Modifier = Modifier,
) {
    DetailCard(modifier = modifier) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            // A subtask sits in its parent's list and heading, so it has no pickers of its own.
            if (task.parentTaskId == null) {
                ListRow(task, state, viewModel)
                if (state.headings.isNotEmpty()) {
                    DetailRowDivider()
                    HeadingRow(task, state, viewModel)
                }
                DetailRowDivider()
            }
            DateRow(task.dueDate, viewModel::setDueDate)
            DetailRowDivider()
            TimeRow(task.dueMinute, viewModel::setDueMinute)
        }
    }
}

/**
 * How the task behaves: its priority, its repeat, its length, its tags.
 *
 * The priority leads, because it is the only one of the four that is a colour and the one Olda
 * named. The repeat and the length keep the single-tap x they gained in Phase 3.
 */
@Composable
private fun HowCard(
    task: TaskEntity,
    state: TaskDetailState,
    viewModel: TaskDetailViewModel,
    modifier: Modifier = Modifier,
) {
    DetailCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PriorityPills(priority = task.priority, onChange = viewModel::setPriority)
            DetailRowDivider()
            RepeatRow(
                rule = task.recurrence,
                // The weekly row in the picker names this day; the task's own, or today when it
                // has none.
                anchor = task.dueDate?.let(LocalDate::ofEpochDay) ?: LocalDate.now(),
                onPick = viewModel::setRecurrence,
                onClear = viewModel::clearRecurrence,
            )
            DetailRowDivider()
            LengthRow(minutes = task.durationMinutes, onPick = viewModel::setLength)
            DetailRowDivider()
            TagRow(state, viewModel)
        }
    }
}

/** A list's colour, beside its name, the way every chip and row in the app marks a list. */
@Composable
private fun ListDot(hex: String?) {
    val colour = hex?.let { parseHex(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(colour))
}

@Composable
private fun ListRow(task: TaskEntity, state: TaskDetailState, viewModel: TaskDetailViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = state.lists.firstOrNull { it.id == task.listId }
    Box {
        DetailFieldRow(
            label = stringResource(R.string.field_list),
            value = current?.name ?: "",
            tag = "task-list-picker",
            onClick = { open = true },
            leading = { ListDot(current?.colorHex) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            state.lists.forEach { list ->
                DropdownMenuItem(
                    text = { Text(list.name) },
                    leadingIcon = { ListDot(list.colorHex) },
                    onClick = { viewModel.setList(list.id); open = false },
                    modifier = Modifier.testTag("task-list-option-${list.id}"),
                )
            }
        }
    }
}

@Composable
private fun HeadingRow(task: TaskEntity, state: TaskDetailState, viewModel: TaskDetailViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = state.headings.firstOrNull { it.id == task.headingId }
    Box {
        DetailFieldRow(
            label = stringResource(R.string.field_heading),
            value = current?.name ?: stringResource(R.string.no_heading),
            tag = "task-heading-picker",
            onClick = { open = true },
            unset = current == null,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.no_heading)) },
                onClick = { viewModel.setHeading(null); open = false },
                modifier = Modifier.testTag("task-heading-option-none"),
            )
            state.headings.forEach { heading ->
                DropdownMenuItem(
                    text = { Text(heading.name) },
                    onClick = { viewModel.setHeading(heading.id); open = false },
                    modifier = Modifier.testTag("task-heading-option-${heading.id}"),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRow(epochDay: Long?, onChange: (Long?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val text = epochDay?.let {
        LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    } ?: stringResource(R.string.no_date)
    DetailFieldRow(
        label = stringResource(R.string.field_date),
        value = text,
        tag = "task-date",
        onClick = { picking = true },
        unset = epochDay == null,
        trailing = {
            ClearAction(
                shown = epochDay != null,
                tag = "task-date-clear",
                label = stringResource(R.string.clear),
                onClick = { onChange(null) },
            )
        },
    )
    if (picking) {
        // The picker counts in UTC midnights, which is exactly an epoch day times a day of millis.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = epochDay?.let { it * MILLIS_PER_DAY },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { onChange(Math.floorDiv(it, MILLIS_PER_DAY)) }
                        picking = false
                    },
                    modifier = Modifier.testTag("task-date-save"),
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) { DatePicker(state = pickerState) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeRow(minute: Int?, onChange: (Int?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val text = minute?.let { formatMinuteOfDay(it) } ?: stringResource(R.string.no_time)
    DetailFieldRow(
        label = stringResource(R.string.field_time),
        value = text,
        tag = "task-time",
        onClick = { picking = true },
        unset = minute == null,
        trailing = {
            ClearAction(
                shown = minute != null,
                tag = "task-time-clear",
                label = stringResource(R.string.clear),
                onClick = { onChange(null) },
            )
        },
    )
    if (picking) {
        val pickerState = rememberTimePickerState(
            initialHour = (minute ?: (9 * 60)) / 60,
            initialMinute = (minute ?: (9 * 60)) % 60,
            is24Hour = DateFormat.is24HourFormat(context),
        )
        AlertDialog(
            onDismissRequest = { picking = false },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = { onChange(pickerState.hour * 60 + pickerState.minute); picking = false },
                    modifier = Modifier.testTag("task-time-save"),
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/**
 * The repeat: said in English from the stored rule, or "Does not repeat" when there is none.
 *
 * It is always here, because this is where a repeat is **set** as well as read - Phase 2 could only
 * clear one, and a row that appeared only for a task that already repeated left no way to start.
 * Tapping it opens the picker; the x beside it, which is there only when there is something to
 * remove, still throws the repeat away in one tap.
 */
@Composable
private fun RepeatRow(
    rule: String?,
    anchor: LocalDate,
    onPick: (String?) -> Unit,
    onClear: () -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    DetailFieldRow(
        label = stringResource(R.string.repeat),
        value = if (rule == null) stringResource(R.string.repeat_none) else labelOf(rule),
        tag = "task-repeat",
        onClick = { pickerOpen = true },
        unset = rule == null,
        trailing = {
            ClearAction(
                shown = rule != null,
                tag = "task-repeat-clear",
                label = stringResource(R.string.remove_repeat),
                onClick = onClear,
            )
        },
    )
    if (pickerOpen) {
        RepeatPickerSheet(
            current = rule,
            anchor = anchor,
            onPick = onPick,
            onDismiss = { pickerOpen = false },
        )
    }
}

/**
 * How long the task takes, or "No length".
 *
 * Always here, like the Repeat row above it and for the same reason: this is where a length is
 * **set** as well as read, and a row that appeared only for a task that already had one would
 * leave no way to start. The x clears it in one tap; the picker's own None does the same.
 */
@Composable
private fun LengthRow(minutes: Int?, onPick: (Int?) -> Unit) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    DetailFieldRow(
        label = stringResource(R.string.length),
        value = if (minutes == null) stringResource(R.string.length_none) else formatLength(minutes),
        tag = "task-length",
        onClick = { pickerOpen = true },
        unset = minutes == null,
        trailing = {
            ClearAction(
                shown = minutes != null,
                tag = "task-length-clear",
                label = stringResource(R.string.remove_length),
                onClick = { onPick(null) },
            )
        },
    )
    if (pickerOpen) {
        LengthPickerSheet(current = minutes, onPick = onPick, onDismiss = { pickerOpen = false })
    }
}

/**
 * The x that empties a row, present only when the row holds something to empty.
 *
 * It grows in and shrinks out rather than blinking, because it is the one control on the page that
 * comes and goes under Olda's own thumb: setting a date makes it appear exactly where his finger
 * already is. The node is gone, not merely invisible, once it has left - which is what lets a test
 * say "there is nothing to clear" by counting nodes.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun ClearAction(shown: Boolean, tag: String, label: String, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(AppMotion.effects()) + scaleIn(AppMotion.spatial(), initialScale = 0.6f),
        exit = fadeOut(AppMotion.effects()) + scaleOut(AppMotion.spatial(), targetScale = 0.6f),
    ) {
        IconButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
            Icon(
                imageVector = AppIcons.Clear,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * The task's tags, each removable, plus a pill that adds one. Typing "@work" or "work" both work.
 *
 * They were `AssistChip`s in a row that scrolled sideways, so a fourth tag was off the edge of the
 * screen with nothing to say it was there. They are now the app's own round pills, wrapping onto a
 * second line, drawn the same way as the priority pills above them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagRow(state: TaskDetailState, viewModel: TaskDetailViewModel) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    Column(
        modifier = Modifier.padding(horizontal = DetailCardPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.tags),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.tags.forEach { tag ->
                TagPill(
                    text = "@${tag.name}",
                    describe = stringResource(R.string.remove_tag, tag.name),
                    tag = "task-tag-${tag.name}",
                    showRemove = true,
                    onClick = { viewModel.removeTag(tag.id) },
                )
            }
            TagPill(
                text = stringResource(R.string.add_tag),
                describe = null,
                tag = "task-tag-add",
                showRemove = false,
                onClick = { adding = true },
            )
        }
    }
    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false; name = "" },
            title = { Text(stringResource(R.string.add_tag)) },
            text = {
                TagField(value = name, onChange = { name = it })
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.addTag(name); name = ""; adding = false },
                    modifier = Modifier.testTag("task-tag-save"),
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { adding = false; name = "" }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun TagPill(
    text: String,
    /**
     * What a screen reader says, which for a tag is "Remove @work" - the tap removes it. Not
     * named `contentDescription`, because inside a `semantics {}` block that name would mean this
     * parameter rather than the property being written, and the compiler says so.
     */
    describe: String?,
    tag: String,
    showRemove: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp)
            .then(
                if (describe != null) {
                    Modifier.semantics { contentDescription = describe }
                } else {
                    Modifier
                },
            )
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        if (showRemove) {
            Icon(
                imageVector = AppIcons.Clear,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** The tag dialog's field, in the same borderless style as the rest of the page. */
@Composable
private fun TagField(value: String, onChange: (String) -> Unit) {
    val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DetailRowCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = style,
            singleLine = true,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.fillMaxWidth().testTag("task-tag-field"),
        )
        if (value.isEmpty()) {
            Text(
                text = stringResource(R.string.add_tag),
                style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
    }
}
