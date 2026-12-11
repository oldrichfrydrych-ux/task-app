package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The hold behind the discard's Undo, on its own: how long a row waits, and what putting them back
 * does. The row is already out of the table by the time any of this runs, so these are the rules
 * that decide whether it can ever come back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DiscardedSessionsTest {

    private val minute = 60_000L

    private fun session(id: Long) = FocusSessionEntity(
        id = id, taskId = null, startedAt = 0, endedAt = 40 * minute, pausedAt = null,
        mode = FocusMode.STOPWATCH, plannedMillis = null,
    )

    private fun DiscardedSessions.ids() = held.value.map { it.id }

    @Test fun aHeldRowIsOfferedUntilItsWindowRunsOut() = runTest {
        val discards = DiscardedSessions(backgroundScope, holdMillis = 5_000)

        discards.hold(session(1))
        assertEquals(listOf(1L), discards.ids())

        // Each message says what should be true, not what went wrong: a message naming the failure
        // reads as its own opposite beside the values JUnit already prints.
        advanceTimeBy(4_999)
        assertEquals("still offered until the window is up", listOf(1L), discards.ids())

        advanceTimeBy(2)
        assertEquals("forgotten once the window is up", emptyList<Long>(), discards.ids())
    }

    /** Two bins in a row: the second must not lend the first its remaining seconds, or take them. */
    @Test fun everyRowKeepsItsOwnWindow() = runTest {
        val discards = DiscardedSessions(backgroundScope, holdMillis = 5_000)

        discards.hold(session(1))
        advanceTimeBy(3_000)
        discards.hold(session(2))

        advanceTimeBy(2_001)
        assertEquals(listOf(2L), discards.ids())
        advanceTimeBy(3_000)
        assertEquals(emptyList<Long>(), discards.ids())
    }

    /** Pooled on purpose: one Undo is one message, and it brings back the whole window. */
    @Test fun oneUndoPutsBackEveryRowStillHeld() = runTest {
        val discards = DiscardedSessions(backgroundScope)
        discards.hold(session(1))
        discards.hold(session(2))
        val putBack = mutableListOf<Long>()

        discards.restoreEach { putBack += it.id }
        advanceTimeBy(1)

        assertEquals(listOf(1L, 2L), putBack)
        assertEquals("they are no longer offered back", emptyList<Long>(), discards.ids())
    }

    /**
     * A restore can fail on its own account - a row whose task was hard-deleted meanwhile breaks the
     * foreign key. It used to empty the list first, so one such row took every other row with it.
     */
    @Test fun aRestoreThatFailsCostsOnlyItsOwnRow() = runTest {
        val raised = mutableListOf<Throwable>()
        val scope = CoroutineScope(
            StandardTestDispatcher(testScheduler) + SupervisorJob() +
                CoroutineExceptionHandler { _, failure -> raised += failure },
        )
        val discards = DiscardedSessions(scope)
        listOf(1L, 2L, 3L).forEach { discards.hold(session(it)) }
        val putBack = mutableListOf<Long>()

        discards.restoreEach { row ->
            if (row.id == 2L) throw IllegalStateException("its task is gone") else putBack += row.id
        }
        advanceTimeBy(1)

        assertEquals("the rows either side of the failure", listOf(1L, 3L), putBack)
        assertEquals("the failure reached the scope's handler", 1, raised.size)
        assertEquals(emptyList<Long>(), discards.ids())
        scope.cancel()
    }
}
