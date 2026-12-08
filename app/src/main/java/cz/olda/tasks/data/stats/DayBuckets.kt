package cz.olda.tasks.data.stats

import java.time.Clock
import java.time.LocalDate

/**
 * Which local day an instant fell on.
 *
 * **Read as a moment and asked which local day it lands on — never arithmetic on millis.** A day
 * is 23 hours when the clocks go forward and 25 when they go back, so dividing by 86 400 000 slides
 * every day after a change by one. It is the mirror of `TaskMapper.dueDateOf`, which must *not*
 * read its value as a moment: a due date is a day Google writes as midnight UTC, while a completion
 * time is a real instant.
 */
fun dayOf(millis: Long, clock: Clock): Long = localDateOf(millis, clock.zone).toEpochDay()

/**
 * How many completions fell on each day of [window], from `fromDay` to `toDay` inclusive — one
 * entry per day, zero included, so a chart can draw the gaps.
 *
 * Anything outside the window is ignored rather than clamped onto an end: the query normally
 * supplies only rows inside it, and a stray row is a row about another period, not about this one.
 *
 * The zone is read once for the whole call, so a clock that moves underneath cannot drop a day out
 * of one half of the list and add it to the other.
 */
fun completionsPerDay(completedAt: List<Long>, window: StatsWindow, clock: Clock): List<Int> {
    val zone = clock.zone
    val counts = IntArray(window.dayCount)
    completedAt.forEach { millis ->
        val index = (localDateOf(millis, zone).toEpochDay() - window.fromDay).toInt()
        if (index in counts.indices) counts[index]++
    }
    return counts.toList()
}

/**
 * Days in a row, ending today, on which something was completed.
 *
 * **Today counts only once something has been completed today**, so the number does not fall to
 * zero every morning and climb back during the day — a streak that punishes you for getting up is
 * worse than no streak. With nothing yet today the count ends at yesterday; with nothing yesterday
 * either, it is zero.
 */
fun streakEndingToday(completedAt: List<Long>, clock: Clock): Int {
    val zone = clock.zone
    val days = completedAt.mapTo(mutableSetOf()) { localDateOf(it, zone).toEpochDay() }
    if (days.isEmpty()) return 0
    val today = LocalDate.ofInstant(clock.instant(), zone).toEpochDay()
    var day = if (today in days) today else today - 1
    var streak = 0
    while (day in days) {
        streak++
        day--
    }
    return streak
}
