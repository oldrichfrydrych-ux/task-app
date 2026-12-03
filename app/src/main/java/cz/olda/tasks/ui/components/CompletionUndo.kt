package cz.olda.tasks.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.sound.confirmFeedback
import kotlinx.coroutines.launch

/**
 * The id of the task completed most recently, so a list can tell a completion apart from the
 * many other reasons a row leaves it - a search re-querying on every keystroke, the week strip
 * swapping the day, a task re-filed on its detail screen. Only a completion folds; everything
 * else simply goes.
 */
interface CompletionTracker {
    var justCompleted: Long?
}

/** The real one. Call it as a constructor: `CompletionTracker()`. */
@Suppress("FunctionName")
fun CompletionTracker(): CompletionTracker = RememberingTracker()

private class RememberingTracker : CompletionTracker {
    override var justCompleted: Long? by mutableStateOf(null)
}

/**
 * The default discards what it is told, rather than being one shared instance for the whole
 * process. A screen composed without a shell - which is every screen test - would otherwise
 * write completed ids into a singleton that outlives it, and a later test elsewhere rendering
 * a row with the same small id could watch it fold for no reason it could see.
 */
private object NoCompletions : CompletionTracker {
    override var justCompleted: Long?
        get() = null
        set(_) = Unit
}

/** Provided by the shell, beside [LocalSnackbarHostState], for the same reason. */
val LocalCompletionTracker: ProvidableCompositionLocal<CompletionTracker> =
    staticCompositionLocalOf { NoCompletions }

/**
 * The single place "completed, with undo" lives: every screen that lists tasks completes one
 * through the returned function instead of writing to the repository itself.
 *
 * Calling it with a task id runs [onComplete] straight away and posts a "Task completed" snackbar
 * on [LocalSnackbarHostState]. If the snackbar's Undo is tapped, [onUndo] runs for the same id.
 * Back [onUndo] with `TaskRepository.undoCompletion`, not `setDone(id, false)`: completing a
 * parent also completes its subtasks, and only `undoCompletion` reopens them again.
 *
 * A new completion replaces the snackbar of the previous one, which is then final. The undo is
 * offered only while the calling screen is on screen.
 */
@Composable
fun rememberCompletionUndo(
    onComplete: (Long) -> Unit,
    onUndo: (Long) -> Unit,
    /**
     * Which sound this screen wants for the task being ticked. Today hands back `Cue.DayDone` for
     * the last of the day's own tasks; every other screen has no idea what the day holds, so the
     * default is the short one.
     */
    cue: (Long) -> Cue = { Cue.Done },
): (Long) -> Unit {
    val host = LocalSnackbarHostState.current
    val tracker = LocalCompletionTracker.current
    val sounds = LocalSoundCue.current
    // Felt as well as heard, and not gated by the Zvuky setting: on a phone switched to silent
    // this is the only confirmation the tick gets.
    val haptics = LocalHapticFeedback.current
    val confirm = remember { confirmFeedback() }
    val scope = rememberCoroutineScope()
    val message = stringResource(R.string.task_completed)
    val undoLabel = stringResource(R.string.undo)
    val currentOnComplete by rememberUpdatedState(onComplete)
    val currentOnUndo by rememberUpdatedState(onUndo)
    val currentCue by rememberUpdatedState(cue)
    return remember(host, tracker, sounds, haptics, confirm, scope, message, undoLabel) {
        { id: Long ->
            // Stamped before the write, so the list already knows why the row is about to go.
            tracker.justCompleted = id
            // Before the write as well, for two reasons: the design puts the sound on the ring
            // filling rather than on the row leaving, and the day still counts this task as open,
            // which is what tells Today whether this was the last of them.
            sounds.play(currentCue(id))
            haptics.performHapticFeedback(confirm)
            currentOnComplete(id)
            scope.launch {
                host.currentSnackbarData?.dismiss()
                val result = host.showSnackbar(
                    message = message,
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    tracker.justCompleted = null
                    sounds.play(Cue.Undo)
                    currentOnUndo(id)
                }
            }
            Unit
        }
    }
}
