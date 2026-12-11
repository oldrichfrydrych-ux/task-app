package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusSessionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * How long a discarded session is offered back. Longer than the snackbar that offers it, so the
 * offer never outlives the row it is for.
 */
const val UNDO_WINDOW_MILLIS = 5_000L

/**
 * The sessions discarded a moment ago, kept in case he did not mean it.
 *
 * The row leaves the table the instant the bin is tapped - his totals are right at once - and this
 * copy is the **only** way back: nothing in the database remembers it. So the hold must outlive
 * whatever made it. A snackbar's `rememberCoroutineScope` dies with the composition and a
 * ViewModel's `viewModelScope` dies with its navigation entry, which is what Back out of Focus
 * pops; both held the rows for less time than the undo they promised. This holder belongs to the
 * repository instead, which `AppContainer` builds once for the life of the process, and [scope]
 * must be no shorter: the app hands in the process-long one.
 *
 * Pooled on purpose: one Undo puts back everything discarded inside the window, because the
 * snackbar host shows one message at a time and so cannot offer a choice between two rows.
 */
class DiscardedSessions(
    /** Where the hold's timer and the putting back run; see the class note on its lifetime. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val holdMillis: Long = UNDO_WINDOW_MILLIS,
) {
    private val rows = MutableStateFlow<List<FocusSessionEntity>>(emptyList())

    /** What is still offered back, in the order it was discarded. Empty most of the time. */
    val held: StateFlow<List<FocusSessionEntity>> = rows.asStateFlow()

    /** Keeps [session] for the window, after which it is forgotten and the row is gone for good. */
    fun hold(session: FocusSessionEntity) {
        rows.update { it + session }
        scope.launch {
            delay(holdMillis)
            // By identity, not by value: two rows discarded inside one window can be equal values,
            // and only the one whose window has run out may go.
            rows.update { held -> held.filterNot { it === session } }
        }
    }

    /**
     * Hands every held row to [putBack] and forgets it, in [scope] rather than in the caller's: the
     * tap that asks for this comes from a snackbar on a screen that may be leaving, and a restore
     * cancelled half way would lose rows that are already out of the table.
     *
     * One row at a time, each taken off the list as it goes, so a [putBack] that fails costs that
     * row alone - the rest are still put back. The first failure is raised once they all have been,
     * **into [scope]**, so that scope has to carry a `CoroutineExceptionHandler`: raised with
     * nothing to catch it, a failure here would reach the default handler and take the process
     * down, which is not "that row alone" by any reading. `AppContainer`'s scope carries one.
     *
     * The one known way [putBack] can fail is a row whose task was hard-deleted inside the window,
     * where the foreign key refuses the insert - and `FocusRepository.restore` now puts such a row
     * back without its task instead, so the raise is the backstop rather than the expected path.
     */
    fun restoreEach(putBack: suspend (FocusSessionEntity) -> Unit) {
        scope.launch {
            var failure: Exception? = null
            while (true) {
                val next = rows.getAndUpdate { it.drop(1) }.firstOrNull() ?: break
                try {
                    putBack(next)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    if (failure == null) failure = failed
                }
            }
            failure?.let { throw it }
        }
    }
}
