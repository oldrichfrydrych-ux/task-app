package cz.olda.tasks.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.components.TaskRowActions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import java.time.LocalDate

/** What the search screen shows: the text typed so far and the open tasks it matches. */
data class SearchState(val query: String, val results: List<TaskWithList>)

/** Searches open tasks by title and notes; the matching rules live in [TaskRepository.search]. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(private val repository: TaskRepository) : ViewModel(), TaskRowActions {

    private val query = MutableStateFlow("")

    val state: StateFlow<SearchState> = query
        .flatMapLatest { q -> repository.search(q).map { SearchState(q, it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchState("", emptyList()))

    fun setQuery(query: String) = this.query.update { query }

    /** Completes the task. Screens call it through rememberCompletionUndo, never directly. */
    override fun complete(id: Long) {
        viewModelScope.launch { repository.setDone(id, true) }
    }

    /** Reverses [complete], subtasks included. */
    override fun undoCompletion(id: Long) {
        viewModelScope.launch { repository.undoCompletion(id) }
    }

    /** Moves the task to another day, slipping a repeat rather than moving its series. */
    override suspend fun moveDay(id: Long, date: LocalDate): TaskWhen? =
        viewModelScope.async { repository.moveDay(id, date) }.await()

    /** The undo behind a day move: day, hour and length together. */
    override fun putBack(id: Long, previous: TaskWhen) {
        viewModelScope.launch { repository.putBack(id, previous) }
    }

    /** The gesture's delete. Soft, and one tap from coming back - which is why it does not ask. */
    override fun delete(id: Long) {
        viewModelScope.launch { repository.softDelete(id) }
    }

    /** Reverses [delete]. */
    override fun restore(id: Long) {
        viewModelScope.launch { repository.restore(id) }
    }
}
