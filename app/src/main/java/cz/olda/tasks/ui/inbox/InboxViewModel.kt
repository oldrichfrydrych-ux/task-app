package cz.olda.tasks.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.components.TaskRowActions
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The open tasks in the Inbox list. */
class InboxViewModel(
    private val taskRepository: TaskRepository,
    private val listRepository: ListRepository,
) : ViewModel(), TaskRowActions {

    /** Null until the first database emission, so "Inbox is empty" never flashes on start. */
    val state: StateFlow<List<TaskWithList>?> = flow {
        emitAll(taskRepository.observeInList(listRepository.inboxId()))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Completes the task. Screens call it through rememberCompletionUndo, never directly. */
    override fun complete(id: Long) {
        viewModelScope.launch { taskRepository.setDone(id, true) }
    }

    /** Reverses [complete], subtasks included. */
    override fun undoCompletion(id: Long) {
        viewModelScope.launch { taskRepository.undoCompletion(id) }
    }

    /** Moves the task to another day, slipping a repeat rather than moving its series. */
    override suspend fun moveDay(id: Long, date: LocalDate): TaskWhen? =
        viewModelScope.async { taskRepository.moveDay(id, date) }.await()

    /** The undo behind a day move: day, hour and length together. */
    override fun putBack(id: Long, previous: TaskWhen) {
        viewModelScope.launch { taskRepository.putBack(id, previous) }
    }

    /** The gesture's delete. Soft, and one tap from coming back - which is why it does not ask. */
    override fun delete(id: Long) {
        viewModelScope.launch { taskRepository.softDelete(id) }
    }

    /** Reverses [delete]. */
    override fun restore(id: Long) {
        viewModelScope.launch { taskRepository.restore(id) }
    }
}
