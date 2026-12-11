package cz.olda.tasks.ui.focus

import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the ring is handed for each face: a draining round, a filling stopwatch, a draining break. */
class FocusUiRingTest {

    private val minute = 60_000L
    private val now = 1_800_000_000_000L

    private fun ui(
        session: FocusSessionEntity?,
        breakEndsAt: Long? = null,
        priorMillis: Long = 0,
        plannedMillis: Long? = null,
        breakMillis: Long = 5 * minute,
    ) = FocusUi(
        state = FocusState(session, breakEndsAt, roundsDone = 1, forgotten = false),
        taskId = 7, taskTitle = "t", listName = null, listColorHex = null,
        priorMillis = priorMillis, plannedMillis = plannedMillis, roundsPerSet = 4,
        breakMillis = breakMillis,
    )

    private fun session(mode: String, workedMillis: Long, plannedMillis: Long?) = FocusSessionEntity(
        id = 1, taskId = 7, startedAt = now - workedMillis, endedAt = null, pausedAt = null,
        mode = mode, plannedMillis = plannedMillis,
    )

    @Test fun aPomodoroRingDrainsAsTheRoundRunsDown() {
        val ring = ui(session(FocusMode.POMODORO, 5 * minute, 25 * minute), plannedMillis = 25 * minute).ringAt(now)

        assertEquals(0.8f, ring.fraction, 0.001f)
        assertFalse(ring.overPlan)
    }

    @Test fun aPomodoroPastItsLengthIsTheFullOverrunRing() {
        val ring = ui(session(FocusMode.POMODORO, 27 * minute, 25 * minute), plannedMillis = 25 * minute).ringAt(now)

        assertTrue(ring.overPlan)
        assertEquals(1f, ring.fraction, 0.001f)
        assertEquals(2 * minute, ring.overMillis)
    }

    @Test fun aStopwatchRingFillsAndCountsTheTasksEarlierTime() {
        val ring = ui(
            session(FocusMode.STOPWATCH, 10 * minute, null),
            priorMillis = 5 * minute, plannedMillis = 30 * minute,
        ).ringAt(now)

        assertEquals(0.5f, ring.fraction, 0.001f)
        assertFalse(ring.overPlan)
    }

    @Test fun aStopwatchWithNoPlanIsTheBareTrack() {
        val ring = ui(session(FocusMode.STOPWATCH, 10 * minute, null), plannedMillis = null).ringAt(now)

        assertEquals(0f, ring.fraction, 0f)
        assertFalse(ring.overPlan)
    }

    @Test fun aBreakRingDrainsToItsEnd() {
        val ring = ui(null, breakEndsAt = now + minute, breakMillis = 4 * minute).ringAt(now)

        assertEquals(0.25f, ring.fraction, 0.001f)
        assertFalse(ring.overPlan)
    }

    @Test fun aBreakThatHasEndedIsAnEmptyRingAndNeverOverrun() {
        val ring = ui(null, breakEndsAt = now - minute, breakMillis = 4 * minute).ringAt(now)

        assertEquals(0f, ring.fraction, 0f)
        assertFalse(ring.overPlan)
    }
}
