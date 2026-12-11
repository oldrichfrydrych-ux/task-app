package cz.olda.tasks.data.stats

import java.time.Clock

/** How many of a period's completions went to one list, in that list's own colour. */
data class ListShare(val name: String, val colorHex: String, val count: Int)

/** Focus time that went to one list, in that list's own colour. */
data class FocusListTime(val name: String, val colorHex: String, val millis: Long)

/** Focus time that went to one task. */
data class FocusTaskTime(val taskId: Long, val title: String, val millis: Long)

/** How many tasks the focus panel names: the busiest few, not a second task list. */
const val FOCUS_BUSIEST_TASKS = 3

/**
 * Fewest tasks in the period with a length before the planned-time panel will say anything.
 *
 * Counted over the same tasks the panel sums: the completions plus the open work due inside the
 * window. Under this it would be a sentence about three tasks wearing the clothes of a statistic,
 * and the length is optional in this app — three ways in, none of them compulsory.
 */
const val PLANNED_TIME_MINIMUM = 5

/**
 * Every number the statistics screen draws, and nothing it does not.
 *
 * Five of the panels look back over the window; [overdueOpen], [oldestOverdueDays] and
 * [inboxWithoutADay] are the one panel that reads the present instead, which is why they ignore it.
 *
 * The nullable fields are the honesty rules: [medianDaysLate] is null when nothing was late, and
 * the two planned-time fields are null together when too few tasks carry a length. A null means
 * *the panel does not draw*, never *zero*.
 */
data class StatsSummary(
    val period: StatsPeriod,
    val doneTotal: Int,
    /** One entry per day of the window, zeroes included, so a chart can draw its gaps. */
    val perDay: List<Int>,
    /**
     * The epoch day [perDay]'s first entry stands for, so the chart can name its own columns.
     *
     * The window is built once per subscription and the summary is what the screen is handed, so
     * without it the UI would have to read a clock of its own to work out which column is which day
     * — a second reading of "now" on a screen whose whole point is that its numbers agree.
     */
    val fromDay: Long,
    val averagePerDay: Double,
    val streakDays: Int,
    val onTime: Int,
    val late: Int,
    /** The median, never the mean: one task left for three weeks must not move the typical number. */
    val medianDaysLate: Int?,
    /** Completions that had a due day at all — what the on-time panel actually counted. */
    val withADay: Int,
    val shares: List<ListShare>,
    val overdueOpen: Int,
    val oldestOverdueDays: Int?,
    val inboxWithoutADay: Int,
    val plannedMinutes: Int?,
    val completedPlannedMinutes: Int?,
    /**
     * Focused time in the window, closed sessions only and pauses left out. Zero means the panel
     * does not draw.
     */
    val focusMillis: Long,
    /** [focusMillis] per day of the window, on the day each session **started**; same days as [perDay]. */
    val focusPerDayMillis: List<Long>,
    /** The epoch day [focusPerDayMillis]'s first entry stands for; earlier than [fromDay] under All when focus began before any completion. */
    val focusFromDay: Long,
    /** Focus time by list, biggest first; a session with no task, or no list, is in [focusMillis] only. */
    val focusByList: List<FocusListTime>,
    /** The busiest tasks, biggest first, at most [FOCUS_BUSIEST_TASKS]. */
    val focusBusiestTasks: List<FocusTaskTime>,
)

/**
 * Nothing was completed in this period, so the screen is one sentence rather than a row of
 * noughts. The waiting panel's numbers are deliberately not consulted: a period with no
 * completions has nothing to say about itself, whatever today's list looks like.
 */
val StatsSummary.isEmpty: Boolean get() = doneTotal == 0

/**
 * The whole screen, counted from [completions] inside [window] and from the [open] tasks as they
 * are now.
 *
 * On time is a comparison of **days**, not instants: a task due today and ticked at 23:50 is on
 * time. Late is counted in whole days past the due day.
 */
fun summarise(
    completions: List<CompletionRow>,
    open: List<OpenRow>,
    inboxListId: Long,
    window: StatsWindow,
    clock: Clock,
    focus: List<FocusRow> = emptyList(),
    focusWindow: StatsWindow = window,
): StatsSummary {
    val zone = clock.zone
    // Today comes from the window, not from a second reading of the clock. The window is built
    // once per subscription; a screen left open across midnight would otherwise have the waiting
    // numbers on the new day and the chart still on the old one.
    val today = window.toDay

    val lateDays = completions.mapNotNull { row ->
        val due = row.dueDate ?: return@mapNotNull null
        (localDateOf(row.completedAt, zone).toEpochDay() - due).takeIf { it > 0 }?.toInt()
    }.sorted()
    val withADay = completions.count { it.dueDate != null }

    val shares = completions
        .filter { it.listName.isNotEmpty() }
        .groupBy { it.listId }
        .map { (_, rows) -> ListShare(rows.first().listName, rows.first().listColorHex, rows.size) }
        .sortedWith(compareByDescending<ListShare> { it.count }.thenBy { it.name })

    val overdue = open.mapNotNull { row -> row.dueDate?.takeIf { it < today } }

    val completedLengths = completions.mapNotNull { it.durationMinutes }
    val openLengthsInWindow = open
        .filter { it.dueDate != null && it.dueDate in window.fromDay..window.toDay }
        .mapNotNull { it.durationMinutes }
    // The threshold counts the same tasks the total sums: the spec puts the panel's condition at
    // five tasks in the period with a length, and the period holds open work as well as finished.
    val enoughLengths = completedLengths.size + openLengthsInWindow.size >= PLANNED_TIME_MINIMUM

    // Time the sessions were worked, one entry per closed session that started inside the window.
    // The same zone as everything above, read once: a session is filed under the day it *started*
    // (the way `dayOf` reads an instant), so one that runs past midnight stays whole on that day.
    val focusTime = focus.mapNotNull { row ->
        val day = localDateOf(row.startedAt, zone).toEpochDay()
        if (day !in focusWindow.fromDay..focusWindow.toDay) return@mapNotNull null
        row.workedMillis()?.let { FocusTime(row, day, it) }
    }
    val focusPerDay = LongArray(focusWindow.dayCount).also { days ->
        focusTime.forEach { days[(it.day - focusWindow.fromDay).toInt()] += it.millis }
    }.toList()
    val focusByList = focusTime
        // By id, not by name: the query turns a missing list into 0, and a list whose name is blank
        // is still a list - dropping it would leave the by-list figures short of the total.
        .filter { it.row.listId != 0L }
        .groupBy { it.row.listId }
        .map { (_, times) -> FocusListTime(times.first().row.listName, times.first().row.listColorHex, times.sumOf { it.millis }) }
        .sortedWith(compareByDescending<FocusListTime> { it.millis }.thenBy { it.name })
    val focusBusiestTasks = focusTime
        .filter { it.row.taskId != null }
        .groupBy { it.row.taskId!! }
        .map { (taskId, times) -> FocusTaskTime(taskId, times.first().row.taskTitle, times.sumOf { it.millis }) }
        .sortedWith(compareByDescending<FocusTaskTime> { it.millis }.thenBy { it.title })
        .take(FOCUS_BUSIEST_TASKS)

    return StatsSummary(
        period = window.period,
        doneTotal = completions.size,
        perDay = completionsPerDay(completions.map { it.completedAt }, window, zone),
        fromDay = window.fromDay,
        averagePerDay = completions.size.toDouble() / window.dayCount,
        streakDays = streakEndingToday(completions.map { it.completedAt }, zone, today),
        onTime = withADay - lateDays.size,
        late = lateDays.size,
        // The lower middle of an even count. One convention, stated once, so the test and the code
        // cannot drift apart over which middle it was.
        medianDaysLate = lateDays.takeIf { it.isNotEmpty() }?.get((lateDays.size - 1) / 2),
        withADay = withADay,
        shares = shares,
        overdueOpen = overdue.size,
        oldestOverdueDays = overdue.minOrNull()?.let { (today - it).toInt() },
        inboxWithoutADay = open.count { it.listId == inboxListId && it.dueDate == null },
        plannedMinutes = (completedLengths.sum() + openLengthsInWindow.sum()).takeIf { enoughLengths },
        completedPlannedMinutes = completedLengths.sum().takeIf { enoughLengths },
        focusMillis = focusTime.sumOf { it.millis },
        focusPerDayMillis = focusPerDay,
        focusFromDay = focusWindow.fromDay,
        focusByList = focusByList,
        focusBusiestTasks = focusBusiestTasks,
    )
}

/** A closed session with the day it started on and the time it was worked, worked out once. */
private class FocusTime(val row: FocusRow, val day: Long, val millis: Long)

/**
 * What this session was worked: its span less its pauses, never below zero; null while it is open.
 *
 * The same sum as `FocusSessionDao.closedMillisForTask`, clamped for the same reason — a row whose
 * pauses outrun its span has been seen, and must cost nothing rather than subtract from a total.
 */
private fun FocusRow.workedMillis(): Long? =
    endedAt?.let { (it - startedAt - pausedMillis).coerceAtLeast(0) }
