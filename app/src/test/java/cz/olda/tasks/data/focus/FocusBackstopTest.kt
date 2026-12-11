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
        assertEquals(Booking(now + 15 * minute, punctual = true), nextBooking(fresh, now))

        val rung = session(startedAt = now - 25 * minute)
        assertEquals(Booking(backstopAt(rung, now), punctual = false), nextBooking(rung, now))
    }

    /** A paused round's elapsed time does not move, so it is not heading anywhere to be booked for. */
    @Test fun aPausedRoundBooksNothing() {
        assertNull(nextBooking(session(startedAt = now - 10 * minute, pausedAt = now), now))
    }

    /**
     * **A stopwatch books its backstop the moment it starts.** It has no round and so no bell, which
     * used to mean it booked nothing at all - and then a stopwatch left running held his phone quiet
     * with nothing anywhere due to end it. The slot is free from the start for this mode, so the
     * backstop simply takes it.
     */
    @Test fun aStopwatchBooksItsBackstopFromTheStart() {
        val running = session(mode = FocusMode.STOPWATCH, plannedMillis = null)

        assertEquals(Booking(now + 8 * hour + 1, punctual = false), nextBooking(running, now))
    }

    /** Still nothing while it is paused, for the same reason a round gets nothing. */
    @Test fun aPausedStopwatchBooksNothing() {
        val shelved = session(mode = FocusMode.STOPWATCH, plannedMillis = null, pausedAt = now)

        assertNull(nextBooking(shelved, now))
    }

    /**
     * **Only the round's bell has to be punctual.** The backstop is a cleanup eight hours out, and
     * booking it as an alarm clock - which is what punctuality costs on Android - would park the
     * alarm icon in his status bar through every stopwatch session and every long overrun.
     */
    @Test fun theBellIsPunctualAndTheBackstopIsNot() {
        assertTrue(nextBooking(session(startedAt = now - 10 * minute), now)!!.punctual)
        assertFalse(nextBooking(session(startedAt = now - 25 * minute), now)!!.punctual)
        assertFalse(nextBooking(session(mode = FocusMode.STOPWATCH, plannedMillis = null), now)!!.punctual)
    }

    /**
     * **Pause gives his phone back.** A paused session owes the quiet nothing: pause means he has
     * stepped out, and holding the phone silent while he is admittedly not focusing has nothing to
     * be said for it. It is also what pause means everywhere else here - paused time is not worked
     * time, in the SQL and in the arithmetic.
     */
    @Test fun aPausedSessionOwesThePhoneNoQuiet() {
        assertFalse(runHoldsTheQuiet(session(startedAt = now - 10 * minute, pausedAt = now), now))
    }

    /**
     * The hole this closes, written out: a session paused and never resumed outlives **any**
     * threshold, because `elapsedMillis` subtracts the open pause, so its elapsed time is frozen and
     * [isForgotten] can never trip. No backstop will ever fire for it - which is why the release has
     * to be the pause itself and not a timer.
     */
    @Test fun aSessionPausedAndNeverResumedCouldNeverBeRescuedByABackstop() {
        val shelved = session(startedAt = now - 30 * 24 * hour, pausedAt = now - 30 * 24 * hour + minute)

        assertFalse("a month on the shelf never counts as forgotten", isForgotten(shelved, now))
        assertFalse("and nothing else would end its run either", runIsAbandoned(shelved, now))
        assertFalse("so pausing is what has to let the phone go", runHoldsTheQuiet(shelved, now))
    }

    @Test fun aRunningSessionHoldsTheQuietAndAnAbandonedOneDoesNot() {
        assertTrue(runHoldsTheQuiet(session(startedAt = now - 10 * minute), now))
        assertFalse(runHoldsTheQuiet(session(startedAt = now - 9 * hour), now))
    }

    @Test fun withNothingOpenNothingHoldsTheQuiet() {
        assertFalse(runHoldsTheQuiet(null, now))
    }
}
