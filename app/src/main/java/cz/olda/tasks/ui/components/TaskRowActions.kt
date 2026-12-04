package cz.olda.tasks.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Everything a gesture on a row can ask of a screen's ViewModel.
 *
 * Five screens list tasks, and before this they each had their own two or three of these. One
 * interface instead, so [rememberRowGestures] can wire a screen's gestures without knowing which
 * screen it is - and so adding a sixth screen is a line, not a copy.
 *
 * [moveDay] suspends and hands back what it replaced, because the undo needs it; the rest are
 * fire-and-forget launches into the ViewModel's own scope.
 */
interface TaskRowActions {
    fun complete(id: Long)
    fun undoCompletion(id: Long)
    suspend fun moveDay(id: Long, date: LocalDate): TaskWhen?
    fun putBack(id: Long, previous: TaskWhen)
    fun delete(id: Long)
    fun restore(id: Long)
}

/**
 * The gestures a row carries, ready to hand to a section.
 *
 * [onSwipe] and [onLongPress] take the whole row rather than its id: the sheets name the task they
 * are about, and the section has the item in its hand already - asking every ViewModel for a title
 * lookup instead would be five methods to serve one heading.
 *
 * [complete] is here too, and it is the same "completed, with undo" the swipe to *Hotovo* uses:
 * a screen hands it to its sections as `onToggleDone` so the ring and the swipe share one
 * snackbar rather than raising one each.
 */
class RowGestures(
    val complete: (Long) -> Unit,
    val onSwipe: (TaskWithList, SwipeAction) -> Unit,
    val onLongPress: (TaskWithList) -> Unit,
)

/** Which sheet is open, and about which task. */
private sealed interface RowSheet {
    val item: TaskWithList

    data class Actions(override val item: TaskWithList) : RowSheet
    data class Reschedule(override val item: TaskWithList) : RowSheet
}

/**
 * One screen's gestures: the swipe, the long press, both sheets, and the three undos behind them.
 *
 * Call it once per screen and hand the result to every section on it. It emits the sheets itself,
 * so they live for as long as the screen does rather than for as long as the row does - a row that
 * leaves because the gesture completed it must not take its own sheet down with it.
 *
 * [cue] is the completion's sound: Today hands back `Cue.DayDone` for the last of the day's tasks,
 * and every other screen leaves the default.
 */
@Composable
fun rememberRowGestures(
    actions: TaskRowActions,
    cue: (Long) -> Cue = { Cue.Done },
): RowGestures {
    val current by rememberUpdatedState(actions)
    val complete = rememberCompletionUndo(
        onComplete = { id -> current.complete(id) },
        onUndo = { id -> current.undoCompletion(id) },
        cue = cue,
    )
    val move = rememberDayMoveUndo(
        onMove = { id, date -> current.moveDay(id, date) },
        onPutBack = { id, previous -> current.putBack(id, previous) },
    )
    val remove = rememberDeleteUndo(
        onDelete = { id -> current.delete(id) },
        onRestore = { id -> current.restore(id) },
    )

    var sheet by remember { mutableStateOf<RowSheet?>(null) }
    // The real today, not whichever day a screen happens to be showing: "tomorrow" said on
    // Thursday while looking at next Monday still means Friday.
    val today = LocalDate.now()

    val perform: (TaskWithList, SwipeAction) -> Unit = { item, action ->
        val id = item.task.id
        when (action) {
            SwipeAction.Done -> complete(id)
            SwipeAction.Tomorrow -> move(id, today.plusDays(1))
            SwipeAction.Reschedule -> sheet = RowSheet.Reschedule(item)
            SwipeAction.Delete -> remove(id)
            SwipeAction.None -> Unit
        }
    }

    when (val open = sheet) {
        is RowSheet.Actions -> RowActionSheet(
            taskTitle = open.item.task.title,
            onPick = { action -> perform(open.item, action) },
            // Only clears the sheet if the pick did not open another one: picking *Přeplánovat*
            // has already moved `sheet` on, and clearing it here would close what just opened.
            onDismiss = { if (sheet is RowSheet.Actions) sheet = null },
        )
        is RowSheet.Reschedule -> ReschedulePickerSheet(
            taskTitle = open.item.task.title,
            today = today,
            onPick = { date -> move(open.item.task.id, date) },
            onDismiss = { sheet = null },
        )
        null -> Unit
    }

    // One instance for the life of the screen, reading whatever `perform` is current: a new
    // RowGestures every recomposition would be a new lambda on every row, every frame.
    val act by rememberUpdatedState(perform)
    return remember {
        RowGestures(
            complete = complete,
            onSwipe = { item, action -> act(item, action) },
            onLongPress = { item -> sheet = RowSheet.Actions(item) },
        )
    }
}

/**
 * "Deleted, with undo" - the delete a gesture or the long-press sheet asks for, which does not
 * stop to ask first.
 *
 * The snackbar is what makes that safe: the delete is soft, it is one tap from coming back, and a
 * dialog would turn the fast path back into the slow one. `ConfirmDeleteDialog` keeps its own
 * dialog and its own cue - it is still the door lists and headings are deleted through.
 */
@Composable
fun rememberDeleteUndo(onDelete: (Long) -> Unit, onRestore: (Long) -> Unit): (Long) -> Unit {
    val host = LocalSnackbarHostState.current
    val tracker = LocalCompletionTracker.current
    val sounds = LocalSoundCue.current
    val scope = rememberCoroutineScope()
    val message = stringResource(R.string.task_deleted)
    val undoLabel = stringResource(R.string.undo)
    val delete by rememberUpdatedState(onDelete)
    val restore by rememberUpdatedState(onRestore)

    return remember(host, tracker, sounds, scope, message, undoLabel) {
        { id: Long ->
            // Stamped before the write, so the section already knows why the row is about to go
            // and folds it instead of letting it blink out.
            tracker.justActedOn = Departure(id, asDone = false)
            // The same cue the dialog plays, so the app sounds the same whichever door it was.
            sounds.play(Cue.Delete)
            delete(id)
            scope.launch {
                host.currentSnackbarData?.dismiss()
                val result = host.showSnackbar(
                    message = message,
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    tracker.justActedOn = null
                    sounds.play(Cue.Undo)
                    restore(id)
                }
            }
            Unit
        }
    }
}
