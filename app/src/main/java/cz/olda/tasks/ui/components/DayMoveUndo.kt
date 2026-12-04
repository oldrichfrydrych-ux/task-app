package cz.olda.tasks.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

/**
 * "Moved to Saturday, with undo" — `rememberRescheduleUndo` with a day in place of the minute.
 *
 * A gesture is easier to make by accident than a drag across a grid, so the way back matters more
 * here, not less: the snackbar names the day it landed on so Olda can see at a glance whether the
 * thumb did what he meant. The whole previous [TaskWhen] goes back on Undo, which includes the
 * `seriesAnchor` a slip wrote — undoing a slip on a repeat has to unslip it too.
 *
 * **No sound on the move itself.** The design gives the gesture a haptic tick, not a cue; only
 * tapping Undo plays one, the same [Cue.Undo] every other undo in this app plays.
 *
 * [onMove] must be the suspending write, because the undo needs what it replaced — and a task that
 * is gone by the time the thumb lifts returns null, which raises no snackbar at all.
 */
@Composable
fun rememberDayMoveUndo(
    onMove: suspend (Long, LocalDate) -> TaskWhen?,
    onPutBack: (Long, TaskWhen) -> Unit,
): (Long, LocalDate) -> Unit {
    val host = LocalSnackbarHostState.current
    val tracker = LocalCompletionTracker.current
    val sounds = LocalSoundCue.current
    val scope = rememberCoroutineScope()
    val template = stringResource(R.string.task_moved_to_day)
    val undoLabel = stringResource(R.string.undo)
    // Read once here, because the message is built inside a stored lambda where a `@Composable`
    // cannot be called - the same reason `rememberRescheduleUndo` reads the clock format once.
    val locale = Locale.getDefault()
    val write by rememberUpdatedState(onMove)
    val putBack by rememberUpdatedState(onPutBack)

    return remember(host, tracker, sounds, scope, template, undoLabel, locale) {
        { id: Long, date: LocalDate ->
            scope.launch {
                // Stamped before the write, so a section the task is moving out of holds the row
                // and folds it rather than letting it blink out from under the thumb. Not as done:
                // a moved task is still waiting for him.
                tracker.justActedOn = Departure(id, asDone = false)
                val previous = write(id, date) ?: run {
                    // Nothing moved, so nothing is leaving: take the stamp back.
                    if (tracker.justActedOn?.id == id) tracker.justActedOn = null
                    return@launch
                }
                host.currentSnackbarData?.dismiss()
                val result = host.showSnackbar(
                    // The same day formatter the rows and the sheet use, so one move is named the
                    // same way in all three places.
                    message = template.format(formatDayLabel(date.toEpochDay(), locale)),
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    if (tracker.justActedOn?.id == id) tracker.justActedOn = null
                    sounds.play(Cue.Undo)
                    putBack(id, previous)
                }
            }
            Unit
        }
    }
}
