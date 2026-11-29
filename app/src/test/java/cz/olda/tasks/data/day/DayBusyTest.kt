package cz.olda.tasks.data.day

import cz.olda.tasks.data.entity.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The two rules that turn a day's tasks into spans: no time means no span, no length means 30. */
class DayBusyTest {

    private fun task(dueMinute: Int?, durationMinutes: Int? = null) = TaskEntity(
        title = "x",
        titleNormalised = "x",
        notesNormalised = "",
        listId = 1,
        dueMinute = dueMinute,
        durationMinutes = durationMinutes,
    )

    @Test fun aTaskWithATimeAndALengthIsOneSpan() {
        assertEquals(listOf(Busy(600, 45)), listOf(task(600, 45)).busySpans())
    }

    /** Most of his tasks have no time, and one of those has no start to occupy. */
    @Test fun aTaskWithNoTimeTakesNoSpan() {
        assertEquals(emptyList<Busy>(), listOf(task(null, 45)).busySpans())
        assertEquals(emptyList<Busy>(), listOf(task(null)).busySpans())
    }

    @Test fun aTaskWithNoLengthCountsAsHalfAnHour() {
        assertEquals(listOf(Busy(600, 30)), listOf(task(600)).busySpans())
        assertEquals(30, DEFAULT_LENGTH_MINUTES)
    }

    /** The whole point of the pair: a day of untimed errands is not a booked day. */
    @Test fun aDayOfUntimedTasksIsStillFree() {
        assertEquals(12 * 60, freeMinutes(List(14) { task(null) }.busySpans()))
    }
}
