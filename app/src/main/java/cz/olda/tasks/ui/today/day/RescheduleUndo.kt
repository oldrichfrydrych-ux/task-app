package cz.olda.tasks.ui.today.day

import android.text.format.DateFormat
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.components.formatLength
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date

/**
 * "Moved, with undo", the way `rememberCompletionUndo` is "completed, with undo".
 *
 * **Not optional politeness.** The grid is the only screen in this app where a slip of the thumb
 * rewrites data, and "a slip of the thumb rewrites data" is an anti-goal of the design; without
 * this the only way back from a mis-drop is opening task detail and remembering what the time used
 * to be. The previous day, time and length are what get put back, which is why
 * `TaskRepository.reschedule` hands them over rather than returning Unit.
 *
 * [onMove] must be the suspending write, because the undo needs what it replaced.
 */
@Composable
fun rememberRescheduleUndo(
    onMove: suspend (Long, Int) -> TaskWhen?,
    onPutBack: (Long, TaskWhen) -> Unit,
): (Long, Int) -> Unit {
    val template = stringResource(R.string.task_rescheduled)
    // The clock format comes from the phone, so it is read once here rather than per drop: a
    // snackbar saying 15:00 to someone whose phone says 3 PM would be the app's voice, not his.
    val clock = DateFormat.getTimeFormat(LocalContext.current)
    return rememberWhenUndo(
        message = { minute -> template.format(clock.format(atMinute(minute))) },
        onWrite = onMove,
        onPutBack = onPutBack,
    )
}

/** The same, for a block whose lower edge was dragged. */
@Composable
fun rememberResizeUndo(
    onResize: suspend (Long, Int) -> TaskWhen?,
    onPutBack: (Long, TaskWhen) -> Unit,
): (Long, Int) -> Unit {
    val template = stringResource(R.string.task_resized)
    // The three length templates are resolved here, at composition, because the message is built
    // inside a stored lambda where a `@Composable` cannot be called — the same reason the clock
    // format above is read once rather than per drop.
    val minutesOnly = stringResource(R.string.length_minutes)
    val wholeHours = stringResource(R.string.length_hours)
    val hoursAndMinutes = stringResource(R.string.length_hours_minutes)
    return rememberWhenUndo(
        message = { minutes ->
            template.format(formatLength(minutes, minutesOnly, wholeHours, hoursAndMinutes))
        },
        onWrite = onResize,
        onPutBack = onPutBack,
    )
}

/** Minutes since midnight as a `Date`, which is all the platform's time format will take. */
private fun atMinute(minute: Int): Date = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, minute / 60)
    set(Calendar.MINUTE, minute % 60)
}.time

/**
 * Writes, says so, and offers to put it back. One implementation for both gestures: they differ
 * only in which column they write and what the snackbar says.
 */
@Composable
private fun rememberWhenUndo(
    message: (Int) -> String,
    onWrite: suspend (Long, Int) -> TaskWhen?,
    onPutBack: (Long, TaskWhen) -> Unit,
): (Long, Int) -> Unit {
    val host = LocalSnackbarHostState.current
    val sounds = LocalSoundCue.current
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.undo)
    val write by rememberUpdatedState(onWrite)
    val putBack by rememberUpdatedState(onPutBack)

    val say by rememberUpdatedState(message)
    return remember(host, sounds, scope, undoLabel) {
        { id: Long, value: Int ->
            scope.launch {
                // Nothing is offered until the write has happened and said what it replaced: a
                // task that was deleted under the thumb returns null and gets no snackbar.
                val previous = write(id, value) ?: return@launch
                host.currentSnackbarData?.dismiss()
                val result = host.showSnackbar(
                    message = say(value),
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    // Every Undo sounds the same, not only the completion one: the design puts the
                    // sound on tapping Zpět, and a drop or a resize is just as undone as a tick.
                    sounds.play(Cue.Undo)
                    putBack(id, previous)
                }
            }
            Unit
        }
    }
}
