package cz.olda.tasks.ui.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.focus.pausesAfterCorrection
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.ui.components.formatFocusTime
import cz.olda.tasks.ui.theme.parseHex
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * One closed session, as the list of past sessions draws it. The list holds closed rows only: the
 * session running now has its own face on the screen and is never a past one.
 *
 * [pausedMillis] and [taskId] are not in the first five fields the list needs to be drawn: the first
 * makes the length the one the statistics count (a session that paused for ten minutes worked ten
 * minutes less than its span), and the second lets the editor keep the task it was given.
 */
data class PastSession(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val taskTitle: String?,
    val listColorHex: String?,
    val pausedMillis: Long = 0,
    val taskId: Long? = null,
) {
    /** What was worked: the span less its pauses, which is what the totals count. */
    val workedMillis: Long get() = (endedAt - startedAt - pausedMillis).coerceAtLeast(0)
}

/**
 * The sessions that are over, newest first, grouped under their day, with a button to add one that
 * was never timed. State in, callbacks out: a tap on a row asks to [onEdit] it, the bin on a row to
 * [onDiscard] it with no further question.
 *
 * [zone] and [today] decide which day a session belongs to and whether it is "Today" or "Yesterday";
 * they are parameters so a test can fix them.
 */
@Composable
fun PastSessions(
    sessions: List<PastSession>,
    onEdit: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    val days = sessions.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
    Column(modifier = modifier.fillMaxWidth().testTag("focus-past")) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.focus_past_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(
                onClick = onAdd,
                modifier = Modifier.heightIn(min = 48.dp).testTag("focus-past-add"),
            ) { Text(stringResource(R.string.focus_past_add), fontWeight = FontWeight.SemiBold) }
        }
        if (sessions.isEmpty()) {
            Text(
                stringResource(R.string.focus_past_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("focus-past-empty"),
            )
        }
        LazyColumn {
            days.forEach { (day, ofDay) ->
                item(key = "day-$day") {
                    Text(
                        text = dayHeading(day, today),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).testTag("focus-past-day"),
                    )
                }
                items(ofDay, key = { it.id }) { session ->
                    PastRow(session, zone, onEdit = { onEdit(session.id) }, onDiscard = { onDiscard(session.id) })
                }
            }
        }
    }
}

@Composable
private fun dayHeading(day: LocalDate, today: LocalDate): String = when (day) {
    today -> stringResource(R.string.today)
    today.minusDays(1) -> stringResource(R.string.focus_past_yesterday)
    else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}

@Composable
private fun PastRow(session: PastSession, zone: ZoneId, onEdit: () -> Unit, onDiscard: () -> Unit) {
    val from = clockTime(session.startedAt, zone)
    val color = session.listColorHex?.let(::parseHex)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clickable(
                    onClickLabel = stringResource(R.string.focus_past_edit_description, from),
                    onClick = onEdit,
                )
                .testTag("focus-past-row-${session.id}"),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (color != null) Box(Modifier.size(7.dp).background(color, CircleShape))
                Text(
                    text = session.taskTitle ?: stringResource(R.string.focus_no_task),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (session.taskTitle == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                    maxLines = 1,
                )
            }
            Text(
                text = stringResource(R.string.focus_past_range, from, clockTime(session.endedAt, zone)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = formatFocusTime(session.workedMillis),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("focus-past-length-${session.id}"),
        )
        IconButton(
            onClick = onDiscard,
            modifier = Modifier.size(48.dp).testTag("focus-past-discard-${session.id}"),
        ) {
            Icon(
                AppIcons.Delete,
                contentDescription = stringResource(R.string.focus_past_discard_description, from),
            )
        }
    }
}

/** A session being added, corrected, or given the end it never had. */
data class SessionDraft(
    /** The row to correct, or null for a session being added. */
    val id: Long?,
    val startedAt: Long,
    val endedAt: Long,
    val taskId: Long?,
    val taskTitle: String?,
    /** True for a forgotten open session: the one thing he is asked is when it ended. */
    val askingForEnd: Boolean = false,
    /**
     * What the row has already been paused for. The editor only *reads* it - a correction keeps the
     * pauses - but it has to be here, because a span typed over a row with pauses in it is not the
     * time that row is worth, and he is the one who has to know that before he saves.
     */
    val pausedMillis: Long = 0,
)

/** A task offered in the editor's search. */
data class TaskChoice(val id: Long, val title: String, val listName: String?)

/**
 * The by-hand editor: when it started, when it ended, which task. The times are typed as
 * `2026-12-09 14:30` (24-hour, in [zone]); a field he leaves alone keeps its exact millis, so
 * opening and saving a row never trims its seconds.
 *
 * A span that cannot be a session is refused here, with the reason on screen and the editor still
 * open: see [checkSpan]. Nothing is saved until Save.
 *
 * A row with pauses in it says so, because the span he types is not what the row is worth: the
 * pauses stay out of it (`pausesAfterCorrection`), and in the one case where the typed span has no
 * room left for them the line says they will be dropped. Neither outcome is allowed to be silent -
 * these are figures he cannot check against anything else.
 */
@Composable
fun SessionEditor(
    draft: SessionDraft,
    zone: ZoneId,
    now: Long,
    taskChoices: List<TaskChoice>,
    onSearch: (String) -> Unit,
    onSave: (startedAt: Long, endedAt: Long, taskId: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    var startText by rememberSaveable { mutableStateOf(formatTyped(draft.startedAt, zone)) }
    var endText by rememberSaveable { mutableStateOf(formatTyped(draft.endedAt, zone)) }
    var taskId by rememberSaveable { mutableStateOf(draft.taskId) }
    var taskTitle by rememberSaveable { mutableStateOf(draft.taskTitle) }
    var query by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<SpanProblem?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when {
                        draft.askingForEnd -> R.string.focus_editor_title_end
                        draft.id == null -> R.string.focus_editor_title_add
                        else -> R.string.focus_editor_title_edit
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TimeField(R.string.focus_editor_start, startText, "focus-editor-start") {
                    startText = it
                    problem = null
                }
                TimeField(R.string.focus_editor_end, endText, "focus-editor-end") {
                    endText = it
                    problem = null
                }
                Text(
                    stringResource(R.string.focus_editor_time_format),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                problem?.let {
                    Text(
                        stringResource(it.message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("focus-editor-error"),
                    )
                }
                if (draft.pausedMillis > 0) {
                    // Read from whatever is typed right now, so the warning arrives before Save and
                    // not as a number that quietly changed afterwards.
                    val typed = checkSpan(startText, endText, draft.startedAt, draft.endedAt, zone, Long.MAX_VALUE)
                    // The repository's own rule, asked rather than copied: two spellings of "has this
                    // span room for its pauses" could disagree, and then the screen would lie.
                    val dropped = typed is SpanCheck.Ok &&
                        pausesAfterCorrection(draft.pausedMillis, typed.startedAt, typed.endedAt) == 0L
                    Text(
                        text = stringResource(
                            if (dropped) R.string.focus_editor_pauses_dropped else R.string.focus_editor_pauses_kept,
                            formatFocusTime(draft.pausedMillis),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (dropped) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("focus-editor-pauses"),
                    )
                }
                Text(stringResource(R.string.focus_editor_task), style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = taskTitle ?: stringResource(R.string.focus_editor_no_task),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).testTag("focus-editor-task-chosen"),
                    )
                    if (taskId != null) {
                        TextButton(
                            onClick = { taskId = null; taskTitle = null },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("focus-editor-task-clear"),
                        ) { Text(stringResource(R.string.focus_editor_no_task)) }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; onSearch(it) },
                    label = { Text(stringResource(R.string.focus_editor_task_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("focus-editor-task-search"),
                )
                taskChoices.forEach { choice ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                taskId = choice.id
                                taskTitle = choice.title
                                query = ""
                                onSearch("")
                            }
                            .testTag("focus-editor-task-${choice.id}"),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(choice.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        if (choice.listName != null) {
                            Text(
                                choice.listName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    // The tick can be a second older than the end the editor opened with: that end is not the future.
                    when (val check = checkSpan(startText, endText, draft.startedAt, draft.endedAt, zone, maxOf(now, draft.endedAt))) {
                        is SpanCheck.Ok -> onSave(check.startedAt, check.endedAt, taskId)
                        is SpanCheck.Refused -> problem = check.problem
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("focus-editor-save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun TimeField(label: Int, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** Why a typed span was not accepted; [message] is what he reads. */
enum class SpanProblem(val message: Int) {
    NotATime(R.string.focus_editor_bad_time),
    EndNotAfterStart(R.string.focus_editor_end_before_start),
    EndInTheFuture(R.string.focus_editor_end_in_future),
}

sealed interface SpanCheck {
    data class Ok(val startedAt: Long, val endedAt: Long) : SpanCheck
    data class Refused(val problem: SpanProblem) : SpanCheck
}

/**
 * Reads the two typed times and decides whether they can be a session: both must be times, the end
 * must be after the start, and the end must not be in the future of [now]. A field still holding
 * the text its [originalStart] / [originalEnd] was shown as keeps that exact millis.
 */
internal fun checkSpan(
    startText: String,
    endText: String,
    originalStart: Long,
    originalEnd: Long,
    zone: ZoneId,
    now: Long,
): SpanCheck {
    val start = readTyped(startText, originalStart, zone) ?: return SpanCheck.Refused(SpanProblem.NotATime)
    val end = readTyped(endText, originalEnd, zone) ?: return SpanCheck.Refused(SpanProblem.NotATime)
    return when {
        end <= start -> SpanCheck.Refused(SpanProblem.EndNotAfterStart)
        end > now -> SpanCheck.Refused(SpanProblem.EndInTheFuture)
        else -> SpanCheck.Ok(start, end)
    }
}

private val typedFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

private fun formatTyped(millis: Long, zone: ZoneId): String =
    typedFormat.format(Instant.ofEpochMilli(millis).atZone(zone))

private fun readTyped(text: String, original: Long, zone: ZoneId): Long? {
    if (text == formatTyped(original, zone)) return original
    return try {
        LocalDateTime.parse(text.trim(), typedFormat).atZone(zone).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/** `HH:mm`, in [zone]. */
private fun clockTime(millis: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(Instant.ofEpochMilli(millis).atZone(zone))
