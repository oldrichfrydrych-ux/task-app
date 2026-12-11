package cz.olda.tasks.data.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusRunTest {

    @Test fun theShortBreakFollowsRoundsOneToThree() {
        for (done in 0..2) {
            val step = FocusRun.next(roundsDone = done, roundsPerSet = 4)
            assertFalse("round ${done + 1} gets the short break", step.longBreak)
            assertEquals(FocusRun.DEFAULT_SHORT_BREAK_MILLIS, step.breakMillis)
            assertEquals(done + 1, step.roundsDoneAfter)
        }
    }

    @Test fun theLongBreakFollowsTheFourthRound() {
        val step = FocusRun.next(roundsDone = 3, roundsPerSet = 4)
        assertTrue(step.longBreak)
        assertEquals(FocusRun.DEFAULT_LONG_BREAK_MILLIS, step.breakMillis)
    }

    @Test fun theCountStartsAgainAfterASet() {
        assertEquals(0, FocusRun.next(roundsDone = 3, roundsPerSet = 4).roundsDoneAfter)
        assertFalse(FocusRun.next(roundsDone = 0, roundsPerSet = 4).longBreak)
    }

    @Test fun aSetOfOneIsAlwaysALongBreak() {
        assertTrue(FocusRun.next(roundsDone = 0, roundsPerSet = 1).longBreak)
    }

    @Test fun aSetShortenedMidwayEndsAtTheNextBreak() {
        // The setting was lowered in the middle of a set: 5 rounds done, sets of 4 now.
        val step = FocusRun.next(roundsDone = 5, roundsPerSet = 4)
        assertTrue(step.longBreak)
        assertEquals(0, step.roundsDoneAfter)
    }

    @Test fun theBreakLengthsCanBeGiven() {
        assertEquals(3L, FocusRun.next(0, 4, shortBreakMillis = 3, longBreakMillis = 9).breakMillis)
        assertEquals(9L, FocusRun.next(3, 4, shortBreakMillis = 3, longBreakMillis = 9).breakMillis)
    }
}
