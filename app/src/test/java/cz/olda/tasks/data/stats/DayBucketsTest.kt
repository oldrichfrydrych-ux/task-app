package cz.olda.tasks.data.stats

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Millis into local days, which is where a statistics screen quietly lies: an off-by-one at
 * midnight, a day eaten by daylight saving, or a streak that counts straight through a hole.
 *
 * Every case here is a day boundary, because that is the only thing these functions decide.
 */
class DayBucketsTest {

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(today.atTime(14, 30).atZone(zone).toInstant(), zone)

    private fun at(date: LocalDate, hour: Int, minute: Int, second: Int = 0, nano: Int = 0): Long =
        LocalDateTime.of(date.year, date.monthValue, date.dayOfMonth, hour, minute, second, nano)
            .atZone(zone).toInstant().toEpochMilli()

    private fun fixedAt(date: LocalDate, hour: Int, zone: ZoneId = this.zone): Clock =
        Clock.fixed(date.atTime(hour, 0).atZone(zone).toInstant(), zone)

    // --- one instant, one day ---

    @Test
    fun aCompletionJustBeforeMidnightBelongsToTheDayEnding() {
        val millis = at(LocalDate.of(2026, 12, 7), 23, 59, 59, 999_000_000)

        assertEquals(LocalDate.of(2026, 12, 7).toEpochDay(), dayOf(millis, clock))
    }

    @Test
    fun aCompletionJustAfterMidnightBelongsToTheDayStarting() {
        val millis = at(LocalDate.of(2026, 12, 8), 0, 0)

        assertEquals(LocalDate.of(2026, 12, 8).toEpochDay(), dayOf(millis, clock))
    }

    /**
     * The trap `TaskMapper.dueDateOf` records from the other direction: Prague is ahead of UTC, so
     * an instant at 00:30 local is still the previous day in UTC. The local day is what counts.
     */
    @Test
    fun aCompletionAfterMidnightInPragueIsNotYesterdayInUtc() {
        val millis = at(LocalDate.of(2026, 12, 8), 0, 30)

        assertEquals(LocalDate.of(2026, 12, 8).toEpochDay(), dayOf(millis, clock))
        assertEquals(
            "the same instant is the 7th in UTC, which is why the zone is not optional",
            LocalDate.of(2026, 12, 7).toEpochDay(),
            dayOf(millis, Clock.fixed(Instant.ofEpochMilli(millis), ZoneId.of("UTC"))),
        )
    }

    // --- days across a window ---

    @Test
    fun daysWithNoCompletionAreZeroNotAbsent() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)
        val completions = listOf(at(today, 9, 0), at(LocalDate.of(2026, 12, 4), 9, 0))

        val perDay = completionsPerDay(completions, window, clock)

        assertEquals(7, perDay.size)
        assertEquals(listOf(0, 0, 1, 0, 0, 0, 1), perDay)
    }

    @Test
    fun thirtyOneCompletionsAtOneInstantAreOneDay() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)
        val imported = at(LocalDate.of(2026, 12, 3), 18, 12)

        val perDay = completionsPerDay(List(31) { imported }, window, clock)

        assertEquals(31, perDay[1])
        assertEquals("31 at one moment is one day, not 31", 31, perDay.sum())
    }

    @Test
    fun aCompletionOutsideTheWindowIsNotBucketedAtAll() {
        val window = windowFor(StatsPeriod.Week, clock, earliestMillis = null)
        val old = at(LocalDate.of(2026, 11, 23), 9, 0)

        val perDay = completionsPerDay(listOf(old, at(today, 9, 0)), window, clock)

        assertEquals(7, perDay.size)
        assertEquals(1, perDay.sum())
    }

    // --- Review Focus 5: the clock's own edges ---

    /** 29 March 2026 is 23 hours long in Prague. Millis arithmetic would slide the days after it. */
    @Test
    fun aSpringForwardDayIsStillOneDay() {
        val springClock = fixedAt(LocalDate.of(2026, 3, 30), 12)
        val window = windowFor(StatsPeriod.Week, springClock, earliestMillis = null)
        val completions = listOf(
            at(LocalDate.of(2026, 3, 28), 10, 0),
            at(LocalDate.of(2026, 3, 29), 10, 0),
            at(LocalDate.of(2026, 3, 30), 10, 0),
        )

        val perDay = completionsPerDay(completions, window, springClock)

        assertEquals(7, perDay.size)
        assertEquals("the short day must not swallow its neighbour", listOf(1, 1, 1), perDay.takeLast(3))
    }

    /** 25 October 2026 is 25 hours long: two completions an hour apart across the fold are one day. */
    @Test
    fun anAutumnDayIsStillOneDay() {
        val autumnClock = fixedAt(LocalDate.of(2026, 10, 26), 12)
        val window = windowFor(StatsPeriod.Week, autumnClock, earliestMillis = null)
        val beforeTheFold = LocalDateTime.of(2026, 10, 25, 2, 30)
            .atZone(zone).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val afterTheFold = LocalDateTime.of(2026, 10, 25, 2, 30)
            .atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()

        val perDay = completionsPerDay(listOf(beforeTheFold, afterTheFold), window, autumnClock)

        assertEquals(LocalDate.of(2026, 10, 25).toEpochDay(), dayOf(beforeTheFold, autumnClock))
        assertEquals(LocalDate.of(2026, 10, 25).toEpochDay(), dayOf(afterTheFold, autumnClock))
        assertEquals("the long day is one day, twice over", 2, perDay.sum())
    }

    /**
     * A clock whose zone moves under the call, which `liveZoneClock` really does mid-flight. One
     * call must read the zone once: nothing may be dropped or counted twice.
     */
    @Test
    fun aZoneChangeMidPeriodDoesNotDoubleADay() {
        val zones = listOf(ZoneId.of("Europe/Prague"), ZoneId.of("America/New_York"))
        var asked = 0
        val shifting = object : Clock() {
            override fun getZone(): ZoneId = zones[asked++ % zones.size]
            override fun withZone(zone: ZoneId?): Clock = this
            override fun instant(): Instant = clock.instant()
        }
        val completions = List(5) { at(today, 9, 0) } + List(3) { at(LocalDate.of(2026, 12, 5), 9, 0) }
        val window = windowFor(StatsPeriod.Week, shifting, earliestMillis = null)

        val perDay = completionsPerDay(completions, window, shifting)

        assertEquals(window.dayCount, perDay.size)
        assertEquals("every completion is counted once, under one zone", 8, perDay.sum())
    }

    // --- the streak ---

    @Test
    fun theStreakStopsAtTheFirstEmptyDay() {
        val completions = listOf(
            at(today, 9, 0),
            at(LocalDate.of(2026, 12, 7), 9, 0),
            at(LocalDate.of(2026, 12, 6), 9, 0),
            // 5 December missing
            at(LocalDate.of(2026, 12, 4), 9, 0),
        )

        assertEquals(3, streakEndingToday(completions, clock))
    }

    @Test
    fun todayWithNothingYetDoesNotBreakYesterdaysStreak() {
        val completions = listOf(
            at(LocalDate.of(2026, 12, 7), 9, 0),
            at(LocalDate.of(2026, 12, 6), 9, 0),
        )

        assertEquals("a streak must not fall to zero every morning", 2, streakEndingToday(completions, clock))
    }

    @Test
    fun aGapOfTwoDaysEndsTheStreakEvenWithNothingToday() {
        val completions = listOf(at(LocalDate.of(2026, 12, 6), 9, 0))

        assertEquals(0, streakEndingToday(completions, clock))
    }

    @Test
    fun severalCompletionsOnOneDayAreOneDayOfStreak() {
        val completions = List(4) { at(today, 9, it) }

        assertEquals(1, streakEndingToday(completions, clock))
    }

    @Test
    fun noCompletionsAtAllIsAStreakOfZero() {
        assertEquals(0, streakEndingToday(emptyList(), clock))
    }
}
