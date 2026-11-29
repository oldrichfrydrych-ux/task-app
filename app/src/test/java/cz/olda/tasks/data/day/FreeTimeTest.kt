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

    /** An inverted window is nothing free, not a crash. Half two computes windows of its own. */
    @Test fun anInvertedWindowIsEmptyRatherThanAThrow() =
        assertEquals(0, freeMinutes(listOf(Busy(600, 60)), windowStart = 720, windowEnd = 600))
}

/**
 * The window the day is measured over — the grid's own, so the number and the grid's dashed slots
 * are computed from one thing and cannot disagree.
 */
class DayWindowTest {

    @Test fun aDayInsideTheWorkingHoursIsJustTheWorkingHours() {
        assertEquals(DayWindow(8 * 60, 20 * 60), dayWindow(listOf(Busy(10 * 60, 60))))
        assertEquals(DayWindow(8 * 60, 20 * 60), dayWindow(emptyList()))
    }

    /** The spec: the grid "spans from the earlier of 08:00 and the first task". */
    @Test fun anEarlyTaskStretchesTheStart() =
        assertEquals(DayWindow(6 * 60 + 30, 20 * 60), dayWindow(listOf(Busy(6 * 60 + 30, 60))))

    /** "to the later of 20:00 and the last task's end". */
    @Test fun aLateTaskStretchesTheEnd() =
        assertEquals(DayWindow(8 * 60, 22 * 60), dayWindow(listOf(Busy(21 * 60, 60))))

    @Test fun bothEndsCanStretchAtOnce() =
        assertEquals(DayWindow(6 * 60, 23 * 60), dayWindow(listOf(Busy(6 * 60, 60), Busy(22 * 60, 60))))

    /**
     * The point of stretching: a task outside the working hours used to be invisible to the sum,
     * so a 06:00 meeting left the day reading as twelve hours free. It is now a fourteen-hour
     * window with an hour taken out of it.
     */
    @Test fun anEarlyTaskIsCountedRatherThanIgnored() {
        val spans = listOf(Busy(6 * 60, 60))
        val window = dayWindow(spans)
        assertEquals(13 * 60, freeMinutes(spans, window.startMinute, window.endMinute))
    }

    @Test fun aLateTaskIsCountedRatherThanIgnored() {
        val spans = listOf(Busy(21 * 60, 60))
        val window = dayWindow(spans)
        assertEquals(13 * 60, freeMinutes(spans, window.startMinute, window.endMinute))
    }
}
