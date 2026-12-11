package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusClockTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_000_000_000_000L

    private fun session(
        startedAt: Long,
        pausedAt: Long? = null,
        pausedMillis: Long = 0,
        mode: String = FocusMode.STOPWATCH,
        plannedMillis: Long? = null,
    ) = FocusSessionEntity(
        id = 1, taskId = 7, startedAt = startedAt, endedAt = null, pausedAt = pausedAt,
        pausedMillis = pausedMillis, mode = mode, plannedMillis = plannedMillis,
    )

    private fun pomodoro(startedAt: Long, planned: Long = 25 * minute, pausedMillis: Long = 0) =
        session(startedAt, pausedMillis = pausedMillis, mode = FocusMode.POMODORO, plannedMillis = planned)

    @Test fun elapsedIsTheWholeSittingWhenNothingWasPaused() {
        assertEquals(10 * minute, elapsedMillis(session(now - 10 * minute), now))
    }

    @Test fun elapsedLeavesOutTimeAlreadyPaused() {
        assertEquals(7 * minute, elapsedMillis(session(now - 10 * minute, pausedMillis = 3 * minute), now))
    }

    @Test fun elapsedLeavesOutAPauseThatIsStillOpen() {
        val s = session(now - 10 * minute, pausedAt = now - 4 * minute, pausedMillis = 1 * minute)
        assertEquals(5 * minute, elapsedMillis(s, now))
    }

    @Test fun elapsedNeverGoesBelowZeroWhenTheClockJumpsBackwards() {
        assertEquals(0L, elapsedMillis(session(now + 5 * minute), now))
    }

    @Test fun remainingIsNullForAStopwatch() {
        assertNull(remainingMillis(session(now - minute, plannedMillis = 25 * minute), now))
    }

    @Test fun remainingReachesZeroAndDoesNotGoNegative() {
        assertEquals(15 * minute, remainingMillis(pomodoro(now - 10 * minute), now))
        assertEquals(0L, remainingMillis(pomodoro(now - 25 * minute), now))
        assertEquals(0L, remainingMillis(pomodoro(now - 40 * minute), now))
    }

    @Test fun theRingCountsTheTasksEarlierSittingsAndThisOne() {
        val ring = ringFraction(session(now - 10 * minute), 20 * minute, 60 * minute, now)
        assertEquals(0.5f, ring.fraction, 0.0001f)
        assertFalse(ring.overPlan)
        assertEquals(0L, ring.overMillis)
    }

    @Test fun theRingIsFullAndOverPlanPastThePlannedLength() {
        val ring = ringFraction(session(now - 20 * minute), 20 * minute, 33 * minute, now)
        assertEquals(1f, ring.fraction, 0f)
        assertTrue(ring.overPlan)
        assertEquals(7 * minute, ring.overMillis)
    }

    @Test fun theRingIsFullButNotOverPlanExactlyAtThePlannedLength() {
        val ring = ringFraction(session(now - 20 * minute), 20 * minute, 40 * minute, now)
        assertEquals(1f, ring.fraction, 0f)
        assertFalse(ring.overPlan)
        assertEquals(0L, ring.overMillis)
    }

    @Test fun anOpenPauseStartedInTheFutureDoesNotInflateElapsed() {
        val s = session(now - 10 * minute, pausedAt = now + 5 * minute)
        assertEquals(10 * minute, elapsedMillis(s, now))
    }

    @Test fun theRingIsABareTrackForATaskWithNoPlannedLength() {
        val ring = ringFraction(session(now - 20 * minute), 20 * minute, null, now)
        assertEquals(RingState(0f, false, 0L), ring)
    }

    @Test fun aSessionIsForgottenPastEightHoursOfElapsedTime() {
        assertFalse(isForgotten(session(now - 8 * hour), now))
        assertTrue(isForgotten(session(now - 8 * hour - 1), now))
    }

    @Test fun aLongPauseDoesNotMakeASessionForgotten() {
        val s = session(now - 24 * hour, pausedAt = now - 23 * hour)
        assertEquals(1 * hour, elapsedMillis(s, now))
        assertFalse(isForgotten(s, now))
    }

    /**
     * A correction rewrites the span he typed, not the pauses he took: the forty minutes a row is
     * worth must not become forty-five because he nudged its end by a minute.
     */
    @Test fun aCorrectedSpanKeepsThePausesItStillHasRoomFor() {
        assertEquals(5 * minute, pausesAfterCorrection(5 * minute, now, now + 45 * minute))
        assertEquals(0L, pausesAfterCorrection(0L, now, now + 45 * minute))
    }

    /** A span with no room left for its pauses would be worth nothing; they go, and the editor says so. */
    @Test fun aSpanShorterThanItsPausesDropsThem() {
        assertEquals(0L, pausesAfterCorrection(45 * minute, now, now + 20 * minute))
        assertEquals(0L, pausesAfterCorrection(20 * minute, now, now + 20 * minute))
    }
}
