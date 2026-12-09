package cz.olda.tasks.data.stats

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every number the statistics screen shows, from rows and nothing else.
 *
 * The honesty rules live here: a panel that cannot say anything says nothing, and a period with
 * no completions in it must not produce a NaN, a division by zero, or a row of confident noughts.
 */
class StatsSummaryTest {

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(today.atTime(14, 30).atZone(zone).toInstant(), zone)
    private val week = windowFor(StatsPeriod.Week, clock, earliestMillis = null)
    private val inbox = 1L

    private fun at(date: LocalDate, hour: Int = 9): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun done(
        on: LocalDate = today,
        due: LocalDate? = null,
        list: Long = 2L,
        name: String = "Práce",
        colour: String = "#FF8A65",
        minutes: Int? = null,
    ) = CompletionRow(
        completedAt = at(on),
        dueDate = due?.toEpochDay(),
        listId = list,
        listName = name,
        listColorHex = colour,
        durationMinutes = minutes,
    )

    private fun open(due: LocalDate? = null, list: Long = 2L, minutes: Int? = null) =
        OpenRow(dueDate = due?.toEpochDay(), listId = list, durationMinutes = minutes)

    private fun summaryOf(
        completions: List<CompletionRow> = emptyList(),
        open: List<OpenRow> = emptyList(),
        window: StatsWindow = week,
    ) = summarise(completions, open, inbox, window, clock)

    // --- done ---

    @Test
    fun doneTotalCountsEveryCompletionInTheWindow() {
        val summary = summaryOf(listOf(done(), done(), done(on = LocalDate.of(2026, 12, 5))))

        assertEquals(3, summary.doneTotal)
        assertEquals(7, summary.perDay.size)
        assertEquals(3, summary.perDay.sum())
    }

    @Test
    fun theAverageIsOverTheWindowsDaysNotOverTheCompletions() {
        val summary = summaryOf(List(14) { done() })

        assertEquals(2.0, summary.averagePerDay, 0.001)
    }

    @Test
    fun theStreakComesFromTheCompletionDays() {
        val summary = summaryOf(
            listOf(done(on = today), done(on = LocalDate.of(2026, 12, 7))),
        )

        assertEquals(2, summary.streakDays)
    }

    // --- on time ---

    @Test
    fun aCompletionOnTheDueDayIsOnTime() {
        val summary = summaryOf(listOf(done(on = today, due = today)))

        assertEquals(1, summary.onTime)
        assertEquals(0, summary.late)
    }

    @Test
    fun aCompletionBeforeTheDueDayIsOnTime() {
        val summary = summaryOf(listOf(done(on = today, due = LocalDate.of(2026, 12, 20))))

        assertEquals(1, summary.onTime)
        assertEquals(0, summary.late)
    }

    @Test
    fun aCompletionTheDayAfterIsLateByOne() {
        val summary = summaryOf(listOf(done(on = today, due = LocalDate.of(2026, 12, 7))))

        assertEquals(0, summary.onTime)
        assertEquals(1, summary.late)
        assertEquals(1, summary.medianDaysLate)
    }

    @Test
    fun theMedianIsNotTheMean() {
        val lateBy = listOf(1, 1, 2, 2, 21)
        val summary = summaryOf(lateBy.map { done(on = today, due = today.minusDays(it.toLong())) })

        assertEquals("one task left for three weeks must not move the typical number", 2, summary.medianDaysLate)
    }

    @Test
    fun anEvenNumberOfLateTasksTakesTheLowerMiddle() {
        val summary = summaryOf(
            listOf(2, 6).map { done(on = today, due = today.minusDays(it.toLong())) },
        )

        assertEquals(2, summary.medianDaysLate)
    }

    @Test
    fun nothingLateLeavesTheMedianNull() {
        val summary = summaryOf(listOf(done(on = today, due = today)))

        assertNull(summary.medianDaysLate)
    }

    // --- Review Focus 3: completions with no due date ---

    @Test
    fun completionsWithNoDueDateCountAsDoneAndNotInOnTime() {
        val summary = summaryOf(listOf(done(due = null), done(due = null), done(on = today, due = today)))

        assertEquals(3, summary.doneTotal)
        assertEquals(1, summary.onTime)
        assertEquals(0, summary.late)
    }

    @Test
    fun withADayReportsOnlyTheCompletionsThatHadOne() {
        val summary = summaryOf(listOf(done(due = null), done(on = today, due = today)))

        assertEquals("the panel says what it counted, not the total", 1, summary.withADay)
        assertEquals(summary.withADay, summary.onTime + summary.late)
    }

    // --- Review Focus 1: an empty period ---

    @Test
    fun anEmptyPeriodIsEmptyAndAveragesZero() {
        val summary = summaryOf()

        assertTrue(summary.isEmpty)
        assertEquals(0.0, summary.averagePerDay, 0.0)
        assertFalse("an average over no completions must not be NaN", summary.averagePerDay.isNaN())
    }

    @Test
    fun anEmptyPeriodLeavesEveryPanelsNumbersAtZeroOrNull() {
        val summary = summaryOf()

        assertEquals(0, summary.doneTotal)
        assertEquals(0, summary.onTime)
        assertEquals(0, summary.late)
        assertEquals(0, summary.withADay)
        assertEquals(0, summary.streakDays)
        assertNull(summary.medianDaysLate)
        assertEquals(emptyList<ListShare>(), summary.shares)
        assertNull(summary.plannedMinutes)
        assertNull(summary.completedPlannedMinutes)
        assertEquals(List(7) { 0 }, summary.perDay)
    }

    @Test
    fun aPeriodWithCompletionsIsNotEmpty() {
        assertFalse(summaryOf(listOf(done())).isEmpty)
    }

    // --- by list ---

    @Test
    fun sharesAreOrderedByCountDescending() {
        val summary = summaryOf(
            List(2) { done(list = 2L, name = "Práce") } +
                List(5) { done(list = 3L, name = "Domácnost") } +
                done(list = 4L, name = "Osobní"),
        )

        assertEquals(listOf("Domácnost", "Práce", "Osobní"), summary.shares.map { it.name })
        assertEquals(listOf(5, 2, 1), summary.shares.map { it.count })
    }

    @Test
    fun aShareCarriesTheListsColour() {
        val summary = summaryOf(listOf(done(list = 3L, name = "Domácnost", colour = "#4DB6AC")))

        assertEquals("#4DB6AC", summary.shares.single().colorHex)
    }

    @Test
    fun twoListsWithTheSameNameStayTwoShares() {
        val summary = summaryOf(
            listOf(done(list = 2L, name = "Práce"), done(list = 3L, name = "Práce")),
        )

        assertEquals("two lists are two shares, whatever they are called", 2, summary.shares.size)
    }

    @Test
    fun aCompletionWithNoListLeftCountsAsDoneButDrawsNoShare() {
        val summary = summaryOf(listOf(done(), done(name = "", colour = "")))

        assertEquals(2, summary.doneTotal)
        assertEquals(1, summary.shares.size)
    }

    // --- waiting ---

    @Test
    fun overdueCountsOpenTasksBeforeTodayOnly() {
        val summary = summaryOf(
            open = listOf(
                open(due = today.minusDays(1)),
                open(due = today),
                open(due = today.plusDays(3)),
                open(due = null),
            ),
        )

        assertEquals("today is not overdue", 1, summary.overdueOpen)
    }

    @Test
    fun oldestOverdueIsInDaysFromToday() {
        val summary = summaryOf(
            open = listOf(open(due = today.minusDays(11)), open(due = today.minusDays(2))),
        )

        assertEquals(11, summary.oldestOverdueDays)
    }

    @Test
    fun nothingOverdueLeavesTheOldestNull() {
        val summary = summaryOf(open = listOf(open(due = today)))

        assertEquals(0, summary.overdueOpen)
        assertNull(summary.oldestOverdueDays)
    }

    @Test
    fun inboxWithoutADayCountsOnlyTheInboxList() {
        val summary = summaryOf(
            open = listOf(
                open(due = null, list = inbox),
                open(due = null, list = inbox),
                open(due = null, list = 2L),
                open(due = today, list = inbox),
            ),
        )

        assertEquals(2, summary.inboxWithoutADay)
    }

    /**
     * `liveZoneClock` re-reads the zone on every call, so a flight can move it between two
     * statements of one summary. A completion counted in `doneTotal` and missing from `perDay`
     * would be the screen contradicting itself, which is the one thing the spec says it must
     * never do — so the zone is read once and carried.
     */
    @Test
    fun oneSummaryReadsTheZoneOnce() {
        val zones = listOf(zone, ZoneId.of("America/New_York"))
        var asked = 0
        val shifting = object : Clock() {
            override fun getZone(): ZoneId = zones[asked++ % zones.size]
            override fun withZone(zone: ZoneId?): Clock = this
            override fun instant(): Instant = clock.instant()
        }
        // Half past midnight on the window's first morning. Six hours earlier in New York, which
        // is the day before the window opens.
        val justAfterMidnight = LocalDate.ofEpochDay(week.fromDay)
            .atTime(0, 30).atZone(zone).toInstant().toEpochMilli()

        val summary = summarise(
            listOf(done().copy(completedAt = justAfterMidnight)),
            emptyList(),
            inbox,
            week,
            shifting,
        )

        assertEquals(1, summary.doneTotal)
        assertEquals("counted in the total, so it has to be in the chart too", 1, summary.perDay.sum())
    }

    // --- planned time ---

    @Test
    fun plannedTimeIsNullUnderFiveLengths() {
        val summary = summaryOf(List(4) { done(minutes = 30) })

        assertNull("four lengths is a sentence about four tasks, not a statistic", summary.plannedMinutes)
        assertNull(summary.completedPlannedMinutes)
    }

    @Test
    fun plannedTimeAppearsAtFiveLengths() {
        val summary = summaryOf(List(5) { done(minutes = 30) })

        assertEquals(150, summary.completedPlannedMinutes)
        assertEquals(150, summary.plannedMinutes)
    }

    @Test
    fun plannedTimeCountsTheOpenWorkTheWindowStillHolds() {
        val summary = summaryOf(
            completions = List(5) { done(minutes = 75) },
            open = listOf(open(due = today, minutes = 45), open(due = today.plusDays(90), minutes = 60)),
        )

        assertEquals(375, summary.completedPlannedMinutes)
        assertEquals("only the open work due inside the window", 420, summary.plannedMinutes)
    }

    /**
     * The threshold and the total have to count the same tasks. The spec puts the panel's
     * condition at five *tasks in the period* with a length, and the total it then shows is the
     * completions plus the open work due inside the window — so a threshold that counted only
     * completions could hide a panel with fifteen tasks behind it.
     */
    @Test
    fun threeCompletionsAndTwelveOpenLengthsAreEnough() {
        val summary = summaryOf(
            completions = List(3) { done(minutes = 30) },
            open = List(12) { open(due = today, minutes = 15) },
        )

        assertEquals(90, summary.completedPlannedMinutes)
        assertEquals(270, summary.plannedMinutes)
    }

    @Test
    fun plannedTimeOfZeroMinutesDoesNotDivideByZero() {
        val summary = summaryOf(List(5) { done(minutes = 0) })

        assertEquals(0, summary.plannedMinutes)
        assertEquals(0, summary.completedPlannedMinutes)
    }

    @Test
    fun completionsWithoutALengthDoNotCountTowardsTheThreshold() {
        val summary = summaryOf(List(4) { done(minutes = 30) } + List(10) { done(minutes = null) })

        assertNull(summary.plannedMinutes)
    }

    @Test
    fun thePeriodTravelsWithTheSummary() {
        assertEquals(StatsPeriod.Week, summaryOf().period)
    }
}
