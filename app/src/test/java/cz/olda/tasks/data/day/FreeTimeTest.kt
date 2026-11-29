package cz.olda.tasks.data.day

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * How much of the day is still free. The exact numbers here **are** the specification: the window
 * is 08:00 to 20:00, twelve hours, and everything below is minutes out of those 720.
 */
class FreeTimeTest {

    @Test fun anEmptyDayIsAllFree() = assertEquals(12 * 60, freeMinutes(emptyList()))

    @Test fun oneTaskTakesItsLength() =
        assertEquals(12 * 60 - 60, freeMinutes(listOf(Busy(10 * 60, 60))))

    /** Overlapping tasks must not be counted twice: 10:00-11:00 and 10:30-11:30 take 90 minutes. */
    @Test fun overlappingTasksAreCountedOnce() =
        assertEquals(12 * 60 - 90, freeMinutes(listOf(Busy(600, 60), Busy(630, 60))))

    @Test fun touchingTasksDoNotDoubleCount() =
        assertEquals(12 * 60 - 120, freeMinutes(listOf(Busy(600, 60), Busy(660, 60))))

    /** An overbooked day is zero free, never negative. */
    @Test fun anOverbookedDayHasNoFreeTimeRatherThanNegative() =
        assertEquals(0, freeMinutes(List(30) { Busy(DAY_START_MINUTE, 12 * 60) }))

    @Test fun timeOutsideTheWindowDoesNotCount() {
        assertEquals("before 08:00", 12 * 60, freeMinutes(listOf(Busy(6 * 60, 60))))
        assertEquals("after 20:00", 12 * 60, freeMinutes(listOf(Busy(21 * 60, 60))))
    }

    @Test fun aTaskStraddlingTheEdgeCountsOnlyTheInsidePart() {
        assertEquals("07:30-08:30", 12 * 60 - 30, freeMinutes(listOf(Busy(7 * 60 + 30, 60))))
        assertEquals("19:30-20:30", 12 * 60 - 30, freeMinutes(listOf(Busy(19 * 60 + 30, 60))))
    }

    /** One contained inside another is still just the longer one. */
    @Test fun aTaskInsideAnotherAddsNothing() =
        assertEquals(12 * 60 - 120, freeMinutes(listOf(Busy(600, 120), Busy(630, 30))))

    /** Out of order in, same answer out: the sum must not depend on the day's reading order. */
    @Test fun theOrderOfTheListDoesNotMatter() = assertEquals(
        freeMinutes(listOf(Busy(600, 60), Busy(700, 30), Busy(900, 45))),
        freeMinutes(listOf(Busy(900, 45), Busy(600, 60), Busy(700, 30))),
    )

    /** A zero-length or negative interval takes nothing, rather than confusing the merge. */
    @Test fun anEmptyIntervalTakesNothing() {
        assertEquals(12 * 60, freeMinutes(listOf(Busy(600, 0))))
        assertEquals(12 * 60, freeMinutes(listOf(Busy(600, -30))))
    }

    @Test fun theWindowCanBeNarrowed() =
        assertEquals(60, freeMinutes(listOf(Busy(600, 60)), windowStart = 600, windowEnd = 720))
}
