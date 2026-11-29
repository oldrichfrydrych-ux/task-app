package cz.olda.tasks.ui.today.day

import cz.olda.tasks.data.day.DAY_END_MINUTE
import cz.olda.tasks.data.day.DAY_START_MINUTE
import cz.olda.tasks.data.day.DayWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where a thumb lands, in minutes. Pure, so the one piece of the drag that can be reasoned about
 * exactly is reasoned about on the PC rather than guessed at on a phone.
 */
class DropTargetTest {

    private val window = DayWindow(DAY_START_MINUTE, DAY_END_MINUTE)

    /** One hour of grid in pixels, at the density the numbers below assume. */
    private val hourPx = 32f

    private fun at(y: Float) = minuteAt(y, hourPx, window)

    @Test fun theTopOfTheGridIsTheWindowStart() = assertEquals(8 * 60, at(0f))

    @Test fun anHourDownIsAnHourLater() = assertEquals(9 * 60, at(hourPx))

    @Test fun aDropIsSnappedToFiveMinutes() {
        // 10:03 is two hours and three minutes down; it lands on 10:05.
        assertEquals(10 * 60 + 5, at(hourPx * 2 + hourPx * 3 / 60))
        assertEquals(5, SNAP_MINUTES)
    }

    @Test fun aDropIsSnappedDownAsWellAsUp() =
        assertEquals(10 * 60, at(hourPx * 2 + hourPx * 1 / 60))

    @Test fun everyDropIsAMultipleOfFive() {
        (0..400).forEach { step ->
            val minute = at(step * 1.37f)
            assertEquals("y=${step * 1.37f} gave $minute", 0, minute % SNAP_MINUTES)
        }
    }

    @Test fun aDropAboveTheGridIsTheWindowStart() {
        assertEquals(8 * 60, at(-1f))
        assertEquals(8 * 60, at(-1000f))
    }

    /** Review Focus 3: never past the window, and never past midnight. */
    @Test fun aDropAtTheVeryBottomStaysInsideTheDay() {
        assertEquals(20 * 60, at(hourPx * 12))
        assertEquals(20 * 60, at(hourPx * 99))
        assertTrue("never past midnight", at(hourPx * 999) <= 24 * 60)
    }

    @Test fun aStretchedWindowIsRespected() {
        val stretched = DayWindow(6 * 60, 22 * 60)
        assertEquals(6 * 60, minuteAt(0f, hourPx, stretched))
        assertEquals(22 * 60, minuteAt(hourPx * 16, hourPx, stretched))
    }

    @Test fun anEmptyWindowGivesItsOwnStart() =
        assertEquals(600, minuteAt(50f, hourPx, DayWindow(600, 600)))

    // ---- the lower-edge resize, Task 7's half of this file ----

    @Test fun draggingTheEdgeDownMakesItLonger() =
        assertEquals(90, lengthFromDrag(startMinute = 600, edgeMinute = 690))

    @Test fun aResizeIsSnappedToFiveMinutes() =
        assertEquals(90, lengthFromDrag(startMinute = 600, edgeMinute = 692))

    @Test fun draggingTheEdgeAboveTheStartFloorsAtFiveMinutes() {
        assertEquals(MIN_LENGTH_MINUTES, lengthFromDrag(startMinute = 600, edgeMinute = 600))
        assertEquals(MIN_LENGTH_MINUTES, lengthFromDrag(startMinute = 600, edgeMinute = 540))
        assertEquals(5, MIN_LENGTH_MINUTES)
    }

    @Test fun aResizeIsNeverLongerThanADay() =
        assertTrue(lengthFromDrag(startMinute = 0, edgeMinute = 99 * 60) <= 24 * 60)
}
