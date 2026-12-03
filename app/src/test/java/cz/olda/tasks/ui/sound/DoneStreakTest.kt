package cz.olda.tasks.ui.sound

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The streak is the one piece of the sound design that remembers anything, so its window and its
 * ceiling are pinned here. The clock is handed in, so none of this waits four seconds.
 */
class DoneStreakTest {

    private var clock = 0L
    private val streak = DoneStreak { clock }

    @Test
    fun theFirstDoneIsStepZero() {
        assertEquals(0, streak.next())
    }

    @Test
    fun aSecondDoneWithinFourSecondsIsStepOne() {
        streak.next()
        clock += 1_000
        assertEquals(1, streak.next())
    }

    @Test
    fun theStepStopsClimbingAtFour() {
        val steps = (0..6).map {
            val step = streak.next()
            clock += 500
            step
        }
        assertEquals(listOf(0, 1, 2, 3, 4, 4, 4), steps)
    }

    @Test
    fun aGapOfMoreThanFourSecondsStartsAgainAtZero() {
        streak.next()
        clock += 4_001
        assertEquals(0, streak.next())
    }

    @Test
    fun fourSecondsExactlyStillCounts() {
        streak.next()
        clock += 4_000
        assertEquals(1, streak.next())
    }

    @Test
    fun resetSendsTheNextOneBackToZero() {
        streak.next()
        clock += 500
        assertEquals(1, streak.next())
        streak.reset()
        clock += 500
        assertEquals(0, streak.next())
    }
}
