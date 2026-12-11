package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules behind the backstop: what an arriving bell means, and what the run wants booked next.
 *
 * The one thing these pin is that **nothing ends a run Olda never comes back to** unless they say
 * so. Pure arithmetic over a row and a clock, so eight hours of walking away is one number here.
 */
class FocusBackstopTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_800_000_000_000L

    private fun session(
        mode: String = FocusMode.POMODORO,
        startedAt: Long = now,
        plannedMillis: Long? = 25 * minute,
        pausedAt: Long? = null,
        pausedMillis: Long = 0,
    ) = FocusSessionEntity(
        id = 1, taskId = null, startedAt = startedAt, endedAt = null, pausedAt = pausedAt,
        pausedMillis = pausedMillis, mode = mode, plannedMillis = plannedMillis,
    )

    @Test fun aRoundThatHasJustReachedItsLengthIsARoundEnding() {
        assertEquals(
            BellOutcome.RoundEnded,
            bellOutcome(session(startedAt = now - 25 * minute), breakEndsAt = null, now = now),
        )
    }

    @Test fun theSameRoundHoursLaterIsARunNobodyCameBackTo() {
        assertEquals(
            BellOutcome.RunAbandoned,
            bellOutcome(session(startedAt = now - 9 * hour), breakEndsAt = null, now = now),
        )
    }

    @Test fun aBreakWithNoSessionIsABreakEnding() {
        assertEquals(BellOutcome.BreakEnded, bellOutcome(session = null, breakEndsAt = now, now = now))
    }

    @Test fun aPausedSessionAndNothingAtAllBothRingNothing() {
        assertEquals(
            BellOutcome.Nothing,
            bellOutcome(session(pausedAt = now - minute), breakEndsAt = null, now = now),
        )
        assertEquals(BellOutcome.Nothing, bellOutcome(session = null, breakEndsAt = null, now = now))
    }

    /** Elapsed time, not wall-clock: a session paused for days is not one he walked away from. */
    @Test fun aSessionPausedForDaysIsNeverAbandoned() {
        val shelved = session(
            startedAt = now - 3 * 24 * hour,
            pausedAt = now - 3 * 24 * hour + 20 * minute,
        )
        assertFalse(runIsAbandoned(shelved, now))
        assertEquals(BellOutcome.Nothing, bellOutcome(shelved, breakEndsAt = null, now = now))
    }

    @Test fun theBackstopLandsOnTheMomentTheSessionCountsAsForgotten() {
        val rung = session(startedAt = now - 25 * minute)
        val due = backstopAt(rung, now)

        assertFalse("the run is abandoned before its backstop is due", runIsAbandoned(rung, due - 1))
        assertTrue("the backstop lands before the run counts as abandoned", runIsAbandoned(rung, due))
    }

    /** Pauses push the backstop out: eight hours of work, not eight hours on the shelf. */
    @Test fun pausedTimeMovesTheBackstopOut() {
        val rested = session(startedAt = now - 9 * hour, pausedMillis = 2 * hour)

        assertFalse("seven worked hours already count as walking away", runIsAbandoned(rested, now))
        assertEquals(now + hour + 1, backstopAt(rested, now))
    }

    @Test fun aRoundWithTimeLeftBooksItsBellAndOnceThatHasRungTheBackstop() {
        val fresh = session(startedAt = now - 10 * minute)
        assertEquals(now + 15 * minute, nextBooking(fresh, now))

        val rung = session(startedAt = now - 25 * minute)
        assertEquals(backstopAt(rung, now), nextBooking(rung, now))
    }

    /** A stopwatch has no bell to go unanswered, and a paused round's time does not move. */
    @Test fun aStopwatchAndAPausedRoundBookNothing() {
        assertNull(nextBooking(session(mode = FocusMode.STOPWATCH, plannedMillis = null), now))
        assertNull(nextBooking(session(startedAt = now - 10 * minute, pausedAt = now), now))
    }
}
