package cz.olda.tasks.data.stats

import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The focus numbers of the statistics screen, from rows and nothing else.
 *
 * The three rules a sum of sessions can get wrong are each pinned here: the running session is not
 * time yet, a session belongs to the day it **started**, and a session with no task is still time.
 */
class FocusStatsTest {

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(today.atTime(14, 30).atZone(zone).toInstant(), zone)
    private val week = windowFor(StatsPeriod.Week, clock, earliestMillis = null)
    private val minute = 60_000L

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun session(
        start: Long,
        end: Long?,
        paused: Long = 0,
        taskId: Long? = 7,
        title: String = "Write the report",
        listId: Long = 2,
        listName: String = "Práce",
        colour: String = "#FF8A65",
    ) = FocusRow(
        taskId = taskId,
        taskTitle = if (taskId == null) "" else title,
        listId = if (taskId == null) 0 else listId,
        listName = if (taskId == null) "" else listName,
        listColorHex = if (taskId == null) "" else colour,
        startedAt = start,
        endedAt = end,
        pausedMillis = paused,
    )

    private fun summaryOf(vararg rows: FocusRow, window: StatsWindow = week) =
        summarise(emptyList(), emptyList(), 1L, window, clock, rows.toList())

    @Test
    fun focusTimeCountsOnlyClosedSessions() {
        val closed = session(at(today, 9), at(today, 9, 25))
        val running = session(at(today, 13), end = null)

        val summary = summaryOf(closed, running)

        assertEquals(25 * minute, summary.focusMillis)
        assertEquals(25 * minute, summary.focusPerDayMillis.sum())
        assertEquals(listOf(25 * minute), summary.focusByList.map { it.millis })
        assertEquals(listOf(25 * minute), summary.focusBusiestTasks.map { it.millis })
    }

    @Test
    fun pausedTimeIsNotFocusedTimeAndNeverMakesATotalNegative() {
        val paused = session(at(today, 9), at(today, 9, 25), paused = 5 * minute)
        // A row whose pauses outrun its span would be negative if nothing clamped it.
        val skewed = session(at(today, 11), at(today, 11, 10), paused = 50 * minute)

        val summary = summaryOf(paused, skewed)

        assertEquals(20 * minute, summary.focusMillis)
    }

    @Test
    fun aSessionCrossingMidnightCountsOnTheDayItStarted() {
        val yesterday = today.minusDays(1)
        val crossing = session(at(yesterday, 23, 40), at(today, 0, 10))
        // Started the day before the window and ended inside it: that is not this window's.
        val before = session(at(week.fromDay.let(LocalDate::ofEpochDay).minusDays(1), 23, 40), at(week.fromDay.let(LocalDate::ofEpochDay), 0, 10))
        // The input that tells a zone-aware day apart from `millis / 86_400_000`: 00:30 in Prague is
        // 23:30 UTC the day *before*, so a naive division files it under yesterday. 23:40 alone does
        // not discriminate - in December that is 22:40 UTC on the same date either way.
        val justAfterMidnight = session(at(today, 0, 30), at(today, 1, 0))

        val summary = summaryOf(crossing, before, justAfterMidnight)

        val yesterdayIndex = (yesterday.toEpochDay() - week.fromDay).toInt()
        val todayIndex = (today.toEpochDay() - week.fromDay).toInt()
        assertEquals(30 * minute, summary.focusPerDayMillis[yesterdayIndex])
        assertEquals("the half hour worked after local midnight counts today", 30 * minute, summary.focusPerDayMillis[todayIndex])
        assertEquals(60 * minute, summary.focusMillis)
    }

    @Test
    fun focusTimeByListReadsTheListThroughTheTask() {
        val work1 = session(at(today, 9), at(today, 9, 20), taskId = 7, listId = 2, listName = "Práce", colour = "#FF8A65")
        val work2 = session(at(today, 10), at(today, 10, 30), taskId = 8, title = "Call", listId = 2, listName = "Práce", colour = "#FF8A65")
        val home = session(at(today, 11), at(today, 11, 40), taskId = 9, title = "Tidy", listId = 3, listName = "Domácnost", colour = "#4DB6AC")

        val summary = summaryOf(work1, work2, home)

        assertEquals(
            listOf(
                FocusListTime("Práce", "#FF8A65", 50 * minute),
                FocusListTime("Domácnost", "#4DB6AC", 40 * minute),
            ),
            summary.focusByList,
        )
        assertEquals(listOf(9L, 8L, 7L), summary.focusBusiestTasks.map { it.taskId })
    }

    @Test
    fun theBusiestTasksAreTheFewBusiestNotAllOfThem() {
        val rows = (1L..5L).map { id ->
            session(at(today, 8 + id.toInt()), at(today, 8 + id.toInt(), id.toInt() * 5), taskId = id, title = "Task $id")
        }

        val summary = summaryOf(*rows.toTypedArray())

        assertEquals(listOf(5L, 4L, 3L), summary.focusBusiestTasks.map { it.taskId })
    }

    @Test
    fun aSessionWithNoTaskCountsAsTimeWithoutAList() {
        val stray = session(at(today, 9), at(today, 9, 31), taskId = null)

        val summary = summaryOf(stray)

        assertEquals(31 * minute, summary.focusMillis)
        assertTrue(summary.focusByList.isEmpty())
        assertTrue(summary.focusBusiestTasks.isEmpty())
    }

    @Test
    fun aListWithABlankNameStillHasItsTimeInTheByListFigures() {
        val blank = session(at(today, 9), at(today, 9, 20), taskId = 7, listId = 5, listName = "")
        val named = session(at(today, 10), at(today, 10, 10), taskId = 8, title = "Call", listId = 2)

        val summary = summaryOf(blank, named)

        assertEquals(summary.focusMillis, summary.focusByList.sumOf { it.millis })
    }

    @Test
    fun focusBeforeTheCompletionsWindowIsCountedWhenTheFocusWindowReachesBack() {
        val early = today.minusDays(20)
        val all = windowFor(StatsPeriod.All, clock, earliestMillis = at(today, 9))
        val focusWindow = all.reachingBack(at(early, 9), zone)

        val summary = summarise(
            emptyList(), emptyList(), 1L, all, clock,
            listOf(session(at(early, 9), at(early, 9, 40))), focusWindow,
        )

        assertEquals(40 * minute, summary.focusMillis)
        assertEquals(early.toEpochDay(), summary.focusFromDay)
        assertEquals(21, summary.focusPerDayMillis.size)
        assertEquals(40 * minute, summary.focusPerDayMillis[0])
    }
}
