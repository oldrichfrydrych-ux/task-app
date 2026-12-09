package cz.olda.tasks.data.stats

import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The period a statistic covers, in days and in millis.
 *
 * The millis boundaries are what the database compares `completedAt` against with an inclusive
 * `BETWEEN`, so the sharp cases are both ends of a day: a tick at 00:00:00.000 and one at
 * 23:59:59.999 both belong to the day they happened on, and neither leaks into the neighbour.
 */
class StatsRangeTest {

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(today.atTime(14, 30).atZone(zone).toInstant(), zone)

    private fun startOf(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun aWeekIsSevenDaysEndingTodayInclusive() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)

        assertEquals(LocalDate.of(2026, 12, 2).toEpochDay(), window.fromDay)
        assertEquals(today.toEpochDay(), window.toDay)
        assertEquals(7, window.dayCount)
    }

    @Test
    fun aMonthIsThirtyDaysEndingTodayInclusive() {
        val window = windowFor(StatsPeriod.Month, clock, earliestMillis = null)

        assertEquals(LocalDate.of(2026, 11, 9).toEpochDay(), window.fromDay)
        assertEquals(30, window.dayCount)
    }

    @Test
    fun theWindowStartsAtLocalMidnightNotAtNowMinusSevenDays() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)

        assertEquals(startOf(LocalDate.of(2026, 12, 2)), window.fromMillis)
    }

    @Test
    fun theWindowEndsAtTheLastMillisecondOfTodayNotAtNow() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)

        assertEquals(startOf(LocalDate.of(2026, 12, 9)) - 1, window.toMillis)
    }

    @Test
    fun aTickAtMidnightTonightIsOutsideTheWindow() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)

        assertTrue(
            "an inclusive BETWEEN must not reach into tomorrow",
            startOf(LocalDate.of(2026, 12, 9)) > window.toMillis,
        )
    }

    @Test
    fun allRunsFromTheEarliestCompletionToToday() {
        val earliest = LocalDate.of(2026, 11, 23).atTime(21, 5).atZone(zone).toInstant().toEpochMilli()

        val window = windowFor(StatsPeriod.All, clock, earliestMillis = earliest)

        assertEquals(LocalDate.of(2026, 11, 23).toEpochDay(), window.fromDay)
        assertEquals(startOf(LocalDate.of(2026, 11, 23)), window.fromMillis)
        assertEquals(today.toEpochDay(), window.toDay)
        assertEquals(16, window.dayCount)
    }

    @Test
    fun allWithNoCompletionsIsTodayAlone() {
        val window = windowFor(StatsPeriod.All, clock, earliestMillis = null)

        assertEquals(today.toEpochDay(), window.fromDay)
        assertEquals(today.toEpochDay(), window.toDay)
        assertEquals(1, window.dayCount)
    }

    /** A completion stamped in the future — a clock askew, or Google's own time — never shortens the window. */
    @Test
    fun allWithAnEarliestInTheFutureIsStillTodayAlone() {
        val tomorrow = LocalDate.of(2026, 12, 9).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

        val window = windowFor(StatsPeriod.All, clock, earliestMillis = tomorrow)

        assertEquals(today.toEpochDay(), window.fromDay)
        assertEquals(1, window.dayCount)
    }

    /**
     * A broken stamp must not become an endless window. `completedAt` is whatever Google's
     * `completed` parsed to, or whatever a restored backup carries; one row near epoch 0 would make
     * All twenty thousand days wide, and every day of it is an array entry and a drawn column.
     */
    @Test
    fun allIgnoresACompletionStampedBeyondTheHistoryLimit() {
        val window = windowFor(StatsPeriod.All, clock, earliestMillis = 0L)

        assertEquals(MAX_HISTORY_DAYS, window.dayCount)
        assertEquals(today.minusDays(MAX_HISTORY_DAYS - 1L).toEpochDay(), window.fromDay)
    }

    @Test
    fun thePeriodsCarryTheirOwnLengths() {
        assertEquals(7, StatsPeriod.Week.days)
        assertEquals(30, StatsPeriod.Month.days)
        assertEquals(null, StatsPeriod.All.days)
    }
}
