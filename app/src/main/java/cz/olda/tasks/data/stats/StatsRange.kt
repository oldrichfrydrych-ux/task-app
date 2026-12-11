package cz.olda.tasks.data.stats

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How far back the statistics screen is looking. [days] is null for "everything there is". */
enum class StatsPeriod(val days: Int?) {
    Week(7),
    Month(30),
    All(null),
}

/**
 * The furthest back [StatsPeriod.All] will look: ten years.
 *
 * Not a limit on Olda's history — the app is days old — but on a broken stamp. `completedAt` is
 * whatever Google's `completed` parsed to, or whatever a restored backup carries, and one row near
 * epoch 0 would make All twenty thousand days wide: an array entry in the pure layer and a drawn
 * column on the screen for every one of them.
 */
const val MAX_HISTORY_DAYS = 3650

/**
 * A period as both the days a chart draws and the millis the database compares against.
 *
 * [fromMillis] and [toMillis] are **inclusive on both ends**, because the query that uses them is
 * `completedAt BETWEEN :fromMillis AND :toMillis`. So [toMillis] is the last millisecond of
 * [toDay] and not the start of tomorrow — otherwise a task ticked at exactly midnight tonight
 * would be counted today as well as tomorrow.
 */
data class StatsWindow(
    val period: StatsPeriod,
    val fromMillis: Long,
    val toMillis: Long,
    val fromDay: Long,
    val toDay: Long,
) {
    /** Days in the window, both ends included; never zero, because [toDay] is always today. */
    val dayCount: Int get() = (toDay - fromDay + 1).toInt()
}

/**
 * The window for [period], ending today.
 *
 * [earliestMillis] is the oldest completion in the database and is used only by
 * [StatsPeriod.All]; a null one (nothing completed yet) and one in the future (a clock askew, or a
 * completion time Google sent) both come out as today alone, never as a window that runs backwards.
 * One further back than [MAX_HISTORY_DAYS] is a broken stamp rather than history, and is clamped.
 *
 * The zone is read from [clock] once, so a flight mid-call cannot land the two ends in different
 * places.
 */
fun windowFor(period: StatsPeriod, clock: Clock, earliestMillis: Long?): StatsWindow {
    val zone = clock.zone
    val today = LocalDate.ofInstant(clock.instant(), zone)
    val from = when (val days = period.days) {
        null -> earliestMillis?.let { localDateOf(it, zone) }
            ?.coerceIn(today.minusDays(MAX_HISTORY_DAYS - 1L), today)
            ?: today
        else -> today.minusDays(days - 1L)
    }
    return StatsWindow(
        period = period,
        fromMillis = from.atStartOfDay(zone).toInstant().toEpochMilli(),
        toMillis = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1,
        fromDay = from.toEpochDay(),
        toDay = today.toEpochDay(),
    )
}

/** Shared with [dayOf], which is the public one-instant version of the same reading. */
internal fun localDateOf(millis: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

/**
 * This window, reaching back to [earliestMillis] when that is earlier: how far the Focus panel
 * looks under [StatsPeriod.All].
 *
 * [windowFor] starts All at the first **completion**, which is right for the panels that count
 * completions and wrong for time worked: focus that began before his first tick, or with nothing
 * ever ticked, would be missing from a total labelled "all". So the Focus panel gets this wider
 * window of its own and the Done panel's average keeps its denominator. Only All reaches back, the
 * same ten-year clamp applies, and the end of the window is the one [windowFor] already read, so
 * this is not a second reading of the clock.
 */
fun StatsWindow.reachingBack(earliestMillis: Long?, zone: ZoneId): StatsWindow {
    if (period != StatsPeriod.All || earliestMillis == null) return this
    val from = localDateOf(earliestMillis, zone)
        .coerceIn(LocalDate.ofEpochDay(toDay).minusDays(MAX_HISTORY_DAYS - 1L), LocalDate.ofEpochDay(toDay))
    if (from.toEpochDay() >= fromDay) return this
    return copy(
        fromMillis = from.atStartOfDay(zone).toInstant().toEpochMilli(),
        fromDay = from.toEpochDay(),
    )
}
