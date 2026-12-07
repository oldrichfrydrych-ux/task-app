package cz.olda.tasks.widget

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What a widget does with a database that will not answer.
 *
 * A widget's work runs in a coroutine started from `goAsync()`, outside any lifecycle. A throw
 * there is an uncaught exception on a scope nobody is handling, which does not merely lose the
 * refresh: it kills the process. Olda would see "Tasks keeps stopping" for having a widget on
 * his home screen - from a refresh he never asked for.
 */
class WidgetReadTest {

    @Test
    fun anAnswerIsTheAnswer() = runTest {
        assertEquals(7, widgetRead { 7 })
    }

    /** The finding: Room throwing must come back as "no answer", not as a dead process. */
    @Test
    fun aReadThatThrowsIsNoAnswerRatherThanACrash() = runTest {
        assertNull(widgetRead<Int> { throw IllegalStateException("database is closed") })
    }

    /** A database that hangs is the same thing to a home screen, and must not hold the receiver. */
    @Test
    fun aReadThatNeverAnswersGivesUp() = runTest {
        assertNull(widgetRead(within = 50L) { awaitCancellation() })
    }

    /**
     * A cancellation that is ours is not a failed read: swallowing it would leave this coroutine
     * carrying on - drawing widgets - past the scope that was torn down around it.
     *
     * Which is why this cannot be "rethrow every `CancellationException`". A closed Room database
     * answers by cancelling the scope its own query ran in, so the commonest failure of all
     * arrives as a cancellation from somebody else's job. The question is whose.
     */
    @Test
    fun aCancelledRefreshStopsRatherThanCarryingOn() = runTest {
        var carriedOn = false
        val job = launch {
            widgetRead(within = 10_000L) { awaitCancellation() }
            carriedOn = true
        }
        job.cancelAndJoin()

        assertFalse("a torn-down refresh must not go on to draw", carriedOn)
    }
}
