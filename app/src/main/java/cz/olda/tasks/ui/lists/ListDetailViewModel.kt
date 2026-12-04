package cz.olda.tasks.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.HeadingEntity
import cz.olda.tasks.data.entity.ListEntity
import cz.olda.tasks.ui.components.TaskRowActions
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import java.time.LocalDate

/** One heading and the open tasks filed under it; [tasks] may be empty. */
data class HeadingSection(val heading: HeadingEntity, val tasks: List<TaskWithList>)

/** [list] is null until the list has loaded (or if it no longer exists). */
data class ListDetailState(
    val list: ListEntity?,
    val unheaded: List<TaskWithList>,
    val sections: List<HeadingSection>,
)

/** One list: its tasks that sit under no heading, then each heading with its own tasks. */
class ListDetailViewModel(
    private val listId: Long,
    private val listRepository: ListRepository,
    private val taskRepository: TaskRepository,
) : ViewModel(), TaskRowActions {

    val state: StateFlow<ListDetailState> = combine(
        listRepository.observeLists().map { all -> all.firstOrNull { it.id == listId } },
        listRepository.observeHeadings(listId),
        taskRepository.observeInList(listId),
    ) { list, headings, tasks ->
        val byHeading = tasks.groupBy { it.task.headingId }
        ListDetailState(
            list = list,
            unheaded = byHeading[null].orEmpty(),
            sections = headings.map { HeadingSection(it, byHeading[it.id].orEmpty()) },
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ListDetailState(list = null, unheaded = emptyList(), sections = emptyList()),
    )

    fun addHeading(name: String) {
        viewModelScope.launch { listRepository.createHeading(listId, name) }
    }

    fun renameHeading(id: Long, name: String) {
        viewModelScope.launch { listRepository.renameHeading(id, name) }
    }

    /** The heading's tasks stay in the list, without a heading. */
    fun deleteHeading(id: Long) {
        viewModelScope.launch { listRepository.deleteHeading(id) }
    }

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
