package cz.olda.tasks.ui.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.focus.RingState
import cz.olda.tasks.data.focus.elapsedMillis
import cz.olda.tasks.data.focus.isForgotten
import cz.olda.tasks.platform.QuietAllowances
import cz.olda.tasks.platform.QuietSenders
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.components.ConfirmDeleteDialog
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.theme.parseHex
import java.util.Locale
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The screen as the app shows it: the ViewModel's state and tick fed to the two faces. Nothing is
 * drawn until the first read, which is not the same as nothing running.
 */
@Composable
fun FocusScreen(viewModel: FocusViewModel, modifier: Modifier = Modifier) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val quietOn by viewModel.quietOn.collectAsStateWithLifecycle()
    val allowed by viewModel.quietAllowed.collectAsStateWithLifecycle()
    val past by viewModel.past.collectAsStateWithLifecycle()
    val editor by viewModel.editor.collectAsStateWithLifecycle()
    val taskChoices by viewModel.taskChoices.collectAsStateWithLifecycle()
    val current = ui ?: return
    val sounds = LocalSoundCue.current
    val snackbar = LocalSnackbarHostState.current
    val undoable by viewModel.undoable.collectAsStateWithLifecycle()
    val discardedMessage = pluralStringResource(R.plurals.focus_past_discarded, undoable.size, undoable.size)
    val undoLabel = stringResource(R.string.undo)

    // One snackbar for whatever was discarded lately. Keyed on how many, so a second discard replaces
    // the message with "2 sessions" and Undo brings both back. Leaving the screen cancels only this
    // message: the rows are held by the repository, and the offer is shown again on the way back.
    LaunchedEffect(undoable.size) {
        if (undoable.isEmpty()) return@LaunchedEffect
        // Whatever else is up, it did not just delete a record he cannot rebuild. The host serves one
        // message at a time, so without this the offer can sit in its queue until the hold runs out
        // and then never be shown at all - the row gone and nothing ever said about it.
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(
            message = discardedMessage,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            sounds.play(Cue.Undo)
            viewModel.undoDiscards()
        }
    }

    // The state's `forgotten` was worked out when it was read; the tick has moved on since.
    val state = current.state.copy(
        forgotten = current.state.session?.let { isForgotten(it, now) } ?: false,
    )
    val listColor = current.listColorHex?.let(::parseHex)

    if (state.session == null && state.breakEndsAt == null) {
        FocusStart(
            modes = listOf(FocusMode.POMODORO, FocusMode.STOPWATCH),
            task = current.taskTitle?.let { StartTask(it, current.listName, listColor) },
            onStart = {
                sounds.play(Cue.FocusStart)
                viewModel.start(it)
            },
            below = {
                PastSessions(
                    sessions = past,
                    onEdit = viewModel::edit,
                    onDiscard = { viewModel.discard(it) },
                    onAdd = viewModel::addByHand,
                    zone = viewModel.zone,
                    modifier = Modifier.weight(1f),
                )
            },
            modifier = modifier,
        )
    } else {
        FocusContent(
            state = state,
            ring = current.ringAt(now),
            now = now,
            plannedMillis = current.plannedMillis,
            roundsPerSet = current.roundsPerSet,
            taskTitle = current.taskTitle,
            listName = current.listName,
            listColor = listColor,
            quietOn = quietOn,
            allowed = allowed,
            onPause = { viewModel.pause() },
            onResume = { viewModel.resume() },
            onAcknowledge = { viewModel.acknowledge() },
            onStop = { viewModel.stop() },
            onFix = { viewModel.fix(it) },
            modifier = modifier,
        )
    }

    // Over either face: the forgotten panel opens it for the end, the past list for the rest.
    editor?.let { draft ->
        SessionEditor(
            draft = draft,
            zone = viewModel.zone,
            now = now,
            taskChoices = taskChoices,
            onSearch = viewModel::searchTasks,
            onSave = viewModel::saveEditor,
            onDismiss = viewModel::dismissEditor,
        )
    }
}

/** The three ways out of a session that has been running for hours, offered instead of the buttons. */
enum class FocusFix { StopNow, TypeTheEnd, Discard }

/** The task a session is about to start on: what the start face names above the two modes. */
data class StartTask(val title: String, val listName: String?, val listColor: Color?)

/**
 * The focus screen with a session open, or a break running: header, ring, task and list, round
 * dots, two pill buttons. State in and callbacks out, so a test can draw any face.
 *
 * [now] is passed in because the screen does not own a clock: the ViewModel's tick moves it, a test
 * fixes it. [plannedMillis] is the plan a stopwatch is measured against (the task's own duration)
 * and [roundsPerSet] how many dots make a set; neither is in [FocusState], which only knows the
 * rows. [ring] is what to draw, already worked out for a round, a stopwatch or a break.
 */
@Composable
fun FocusContent(
    state: FocusState,
    ring: RingState,
    now: Long,
    plannedMillis: Long?,
    roundsPerSet: Int,
    taskTitle: String?,
    listName: String?,
    listColor: Color?,
    quietOn: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAcknowledge: () -> Unit,
    onStop: () -> Unit,
    onFix: (FocusFix) -> Unit,
    /** What his own policy lets through while quiet is on; null before it is known, which says only that it is on. */
    allowed: QuietAllowances? = null,
    modifier: Modifier = Modifier,
) {
    val session = state.session
    val onBreak = session == null
    val pomodoro = session?.mode == FocusMode.POMODORO
    val paused = session?.pausedAt != null

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 22.dp)
            .testTag("screen-Focus"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        FocusHeader(quietOn, allowed)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            FocusRing(ring) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = formatClock(shownMillis(state, ring, now)),
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("focus-time"),
                    )
                    RingCaption(state, ring, plannedMillis, pomodoro, paused)
                }
            }

            if (onBreak) {
                Text(
                    text = if (taskTitle != null) {
                        stringResource(R.string.focus_break_next, taskTitle)
                    } else {
                        stringResource(R.string.focus_break_next_untitled)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 270.dp).testTag("focus-break"),
                )
            } else {
                TaskBlock(taskTitle, listName, listColor, Modifier)
            }

            if (onBreak || pomodoro) {
                RoundDots(state, roundsPerSet, onBreak)
            } else {
                Text(
                    text = stringResource(R.string.focus_stopwatch),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        when {
            state.forgotten && !onBreak -> ForgottenPanel(onFix)
            onBreak -> Buttons(
                first = stringResource(R.string.focus_skip_break),
                onFirst = onAcknowledge,
                firstTag = "focus-skip-break",
                second = stringResource(R.string.focus_end),
                onSecond = onStop,
                secondTag = "focus-stop",
            )
            else -> Buttons(
                first = stringResource(if (paused) R.string.focus_resume else R.string.focus_pause),
                onFirst = if (paused) onResume else onPause,
                firstTag = "focus-pause",
                // A round that has passed its length is finished by acknowledging the bell, which
                // counts it and starts the break; anything else is simply stopped.
                second = stringResource(if (pomodoro && ring.overPlan) R.string.focus_round_done else R.string.focus_done),
                onSecond = if (pomodoro && ring.overPlan) onAcknowledge else onStop,
                secondTag = if (pomodoro && ring.overPlan) "focus-acknowledge" else "focus-stop",
            )
        }
    }
}

/**
 * The face with nothing running: pick Pomodoro or the stopwatch, and start. [task] is whatever the
 * screen was opened for; null (opened from the tab) starts a session with no task, which the table
 * allows.
 */
@Composable
fun FocusStart(
    modes: List<String>,
    task: StartTask?,
    onStart: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Drawn under the two modes; the screen puts the past sessions here and gives them the rest of the height. */
    below: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 22.dp)
            .testTag("screen-FocusStart"),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Text(
            text = stringResource(R.string.focus_start_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        if (task != null) TaskBlock(task.title, task.listName, task.listColor, Modifier, centered = false)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            modes.forEach { mode ->
                ModeCard(mode, onClick = { onStart(mode) })
            }
        }
        below()
    }
}

@Composable
private fun ModeCard(mode: String, onClick: () -> Unit) {
    val (title, hint) = when (mode) {
        FocusMode.POMODORO -> R.string.focus_start_pomodoro to R.string.focus_start_pomodoro_hint
        else -> R.string.focus_start_stopwatch to R.string.focus_start_stopwatch_hint
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("focus-start-$mode"),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FocusHeader(quietOn: Boolean, allowed: QuietAllowances?) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.focus_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = stringResource(if (quietOn) R.string.focus_quiet_on else R.string.focus_quiet_off),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("focus-quiet"),
            )
            // Read from his own policy, not promised: it says what he set up in Android.
            if (quietOn && allowed != null) {
                Text(
                    text = allowedLine(allowed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.testTag("focus-quiet-allowed"),
                )
            }
        }
    }
}

/** The small line under the time: what the number means, or how far past the plan it is. */
@Composable
private fun RingCaption(
    state: FocusState,
    ring: RingState,
    plannedMillis: Long?,
    pomodoro: Boolean,
    paused: Boolean,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        state.session == null -> Text(
            stringResource(R.string.focus_break_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        ring.overPlan -> Text(
            stringResource(R.string.focus_over_plan, overMinutes(ring.overMillis)),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("focus-over-plan"),
        )
        paused -> Text(
            stringResource(R.string.focus_paused),
            style = MaterialTheme.typography.labelMedium,
            color = quiet,
        )
        pomodoro -> Text(stringResource(R.string.focus_remaining), style = MaterialTheme.typography.labelMedium, color = quiet)
        plannedMillis != null && plannedMillis > 0 -> Text(
            stringResource(R.string.focus_of_plan, (plannedMillis / MINUTE).toInt()),
            style = MaterialTheme.typography.labelMedium,
            color = quiet,
            modifier = Modifier.testTag("focus-plan"),
        )
    }
}

/** The task's title and its list. No task draws the plain words for it, and no dot. */
@Composable
private fun TaskBlock(
    title: String?,
    listName: String?,
    listColor: Color?,
    modifier: Modifier,
    centered: Boolean = true,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = title ?: stringResource(R.string.focus_no_task),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            color = if (title == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.widthIn(max = 270.dp).testTag("focus-task"),
        )
        if (listName != null || listColor != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (listColor != null) {
                    Box(Modifier.size(7.dp).background(listColor, CircleShape).testTag("focus-list-dot"))
                }
                if (listName != null) {
                    Text(
                        listName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = listColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** One dot per round of the set: done, the one under way, and those to come. */
@Composable
private fun RoundDots(state: FocusState, roundsPerSet: Int, onBreak: Boolean) {
    val total = roundsPerSet.coerceAtLeast(1)
    val done = state.roundsDone.coerceIn(0, total)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0 until total) {
                val color = when {
                    i < done -> MaterialTheme.colorScheme.outline
                    i == done && !onBreak -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                Box(Modifier.size(7.dp).background(color, CircleShape))
            }
        }
        Text(
            text = when {
                !onBreak -> stringResource(R.string.focus_round, done + 1, total)
                done == 0 -> stringResource(R.string.focus_set_complete)
                else -> pluralStringResource(R.plurals.focus_rounds_in_a_row, done, done)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("focus-rounds"),
        )
    }
}

@Composable
private fun Buttons(
    first: String,
    onFirst: () -> Unit,
    firstTag: String,
    second: String,
    onSecond: () -> Unit,
    secondTag: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = onFirst,
            shape = CircleShape,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(firstTag),
        ) { Text(first, fontWeight = FontWeight.SemiBold) }
        Button(
            onClick = onSecond,
            shape = CircleShape,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(secondTag),
        ) { Text(second, fontWeight = FontWeight.SemiBold) }
    }
}

/**
 * Offered in place of the two buttons when a session has run for hours: what should become of it.
 *
 * **Discard asks first.** The three are stacked full-width buttons with "Type when it ended" right
 * above "Discard it", and the row may hold real work he opened the panel to *correct* - so a thumb
 * one button low used to destroy a record outright. A confirmation and not an undo, because
 * `FocusRepository.restore` silently declines to put an open row back while another session is
 * open: an undo on this path would have a hole in it that a question does not.
 */
@Composable
private fun ForgottenPanel(onFix: (FocusFix) -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("focus-forgotten"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.focus_forgotten_title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        FocusFix.entries.forEach { fix ->
            val label = when (fix) {
                FocusFix.StopNow -> R.string.focus_fix_stop_now
                FocusFix.TypeTheEnd -> R.string.focus_fix_type_end
                FocusFix.Discard -> R.string.focus_fix_discard
            }
            OutlinedButton(
                onClick = { if (fix == FocusFix.Discard) confirming = true else onFix(fix) },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("focus-fix-${fix.name}"),
            ) { Text(stringResource(label), fontWeight = FontWeight.SemiBold) }
        }
    }

    if (confirming) {
        // Smazáno is this dialog's to play, not ours: it is the one door every delete goes through.
        ConfirmDeleteDialog(
            title = stringResource(R.string.focus_fix_discard_confirm_title),
            message = stringResource(R.string.focus_fix_discard_confirm_message),
            onConfirm = {
                confirming = false
                onFix(FocusFix.Discard)
            },
            onDismiss = { confirming = false },
        )
    }
}

/**
 * The number in the middle of the ring: a break counts down to its end; a round counts down what
 * is left until it is over and then counts up what was worked; a stopwatch always counts up.
 */
private fun shownMillis(state: FocusState, ring: RingState, now: Long): Long {
    val session = state.session ?: return ((state.breakEndsAt ?: now) - now).coerceAtLeast(0)
    val worked = elapsedMillis(session, now)
    val planned = session.plannedMillis
    return if (session.mode == FocusMode.POMODORO && planned != null && !ring.overPlan) {
        (planned - worked).coerceAtLeast(0)
    } else {
        worked
    }
}

private const val MINUTE = 60_000L

/** Whole minutes over, rounded up, and never "0 min over" once it is over at all. */
private fun overMinutes(overMillis: Long): Int = ((overMillis + MINUTE - 1) / MINUTE).toInt().coerceAtLeast(1)

/** `m:ss`, or `h:mm:ss` from an hour on. */
internal fun formatClock(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
}

/** "Still through: alarms, repeat callers", or that nothing is. */
@Composable
private fun allowedLine(allowed: QuietAllowances): String {
    val names = listOfNotNull(
        stringResource(R.string.focus_quiet_alarms).takeIf { allowed.alarms },
        when (allowed.calls) {
            QuietSenders.None -> null
            QuietSenders.Starred -> stringResource(R.string.focus_quiet_calls_starred)
            QuietSenders.Contacts -> stringResource(R.string.focus_quiet_calls_contacts)
            QuietSenders.Anyone -> stringResource(R.string.focus_quiet_calls_anyone)
        },
        when (allowed.messages) {
            QuietSenders.None -> null
            QuietSenders.Starred -> stringResource(R.string.focus_quiet_messages_starred)
            QuietSenders.Contacts -> stringResource(R.string.focus_quiet_messages_contacts)
            QuietSenders.Anyone -> stringResource(R.string.focus_quiet_messages_anyone)
        },
        stringResource(R.string.focus_quiet_repeat).takeIf { allowed.repeatCallers },
    )
    return if (names.isEmpty()) stringResource(R.string.focus_quiet_nothing) else stringResource(R.string.focus_quiet_allows, names.joinToString(", "))
}
