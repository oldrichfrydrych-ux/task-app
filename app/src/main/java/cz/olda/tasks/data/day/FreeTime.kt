package cz.olda.tasks.data.day

/**
 * The working hours the day starts as: 08:00 to 20:00. [dayWindow] stretches them when a task
 * falls outside, so they are the floor of the window rather than the whole of it.
 */
const val DAY_START_MINUTE = 8 * 60
const val DAY_END_MINUTE = 20 * 60

/** The span of one day, in minutes since midnight, with [endMinute] exclusive. */
data class DayWindow(val startMinute: Int, val endMinute: Int)

/**
 * The window a day is measured over: 08:00 to 20:00, **stretched when a task falls outside it** —
 * from the earlier of 08:00 and the first task to the later of 20:00 and the last task's end.
 *
 * This is the grid's own window, which is the point: a 06:00 meeting is drawn as a block, so it
 * has to be counted as time taken too. Before this stretched, such a task was invisible to the
 * sum and a day with one read as twelve hours free while the grid showed it booked — the "grid and
 * list disagree" anti-goal. Half two draws its ruler and its dashed slots from this same function,
 * so the number and the slots are computed once.
 */
fun dayWindow(busy: List<Busy>): DayWindow {
    val real = busy.filter { it.lengthMinutes > 0 }
    val start = real.minOfOrNull { it.startMinute } ?: DAY_START_MINUTE
    // Room for how tall each task is **drawn**, not just how long it is. A ten-minute task at
    // 19:50 ends at 20:00 but is drawn to the block floor, and a window that stopped at its true
    // end would clip it back to a few pixels — a sliver that cannot be read, tapped, lifted or
    // resized, in the one case the floor exists to prevent. Never past the day, though: a
    // `dueMinute` beyond midnight is not a time.
    val end = real.maxOfOrNull {
        it.startMinute + maxOf(it.lengthMinutes, BLOCK_FLOOR_MINUTES)
    } ?: DAY_END_MINUTE
    return DayWindow(
        startMinute = minOf(DAY_START_MINUTE, start),
        endMinute = maxOf(DAY_END_MINUTE, minOf(end, 24 * 60)),
    )
}

/**
 * One span of a day that is taken, in minutes since midnight.
 *
 * Deliberately **not** a task: the rule that a task with no length counts as half an hour, and
 * that a task with no time takes no span at all, belongs to the caller that reads the day. What is
 * left here is a pure interval problem, which is also what half two's dashed free slots need — so
 * they merge the same intervals rather than computing the gaps a second way, and the number and
 * the slots cannot disagree.
 */
data class Busy(val startMinute: Int, val lengthMinutes: Int)

/**
 * The spans of [busy] that fall inside the window, clipped to it, overlaps joined into one, in
 * time order. Two tasks at 10:00 and 10:30, an hour each, come back as one 90-minute span.
 *
 * Both halves of the Day view go through here: [freeMinutes] sums what it returns, and the grid's
 * dashed slots are the gaps between what it returns. One merge over two inputs — the true spans
 * for the number, the drawn ones for the slots — is what stops a second traversal drifting from
 * the first.
 */
fun mergedBusy(busy: List<Busy>, windowStart: Int, windowEnd: Int): List<Busy> {
    // An inverted window holds nothing. Without this, coerceIn below throws on it.
    if (windowEnd <= windowStart) return emptyList()
    val clipped = busy
        .map { span ->
            span.startMinute.coerceIn(windowStart, windowEnd) to
                (span.startMinute + span.lengthMinutes).coerceIn(windowStart, windowEnd)
        }
        .filter { (start, end) -> end > start }
        .sortedBy { it.first }

    // Walk them in order, growing one run while they touch or overlap, and bank it when they stop.
    val merged = mutableListOf<Busy>()
    var runStart: Int? = null
    var runEnd = 0
    clipped.forEach { (start, end) ->
        when {
            runStart == null -> { runStart = start; runEnd = end }
            start > runEnd -> { merged += Busy(runStart!!, runEnd - runStart!!); runStart = start; runEnd = end }
            else -> runEnd = maxOf(runEnd, end)
        }
    }
    runStart?.let { merged += Busy(it, runEnd - it) }
    return merged
}

/**
 * How many minutes of the window nothing is booked in.
 *
 * Overlaps count once: two tasks at 10:00 and 10:30, an hour each, take 90 minutes and not 120.
 * Anything outside the window is clipped to it, so a task from 07:30 to 08:30 takes 30. An
 * overbooked day comes back as 0, never negative.
 *
 * This is counted from the tasks' **true** lengths, so a fifteen-minute task costs fifteen
 * minutes. The grid's blocks have a floor and its dashed slots come from the floored ranges, so on
 * a day of very short tasks the slots total slightly less than this. That is the right way round:
 * the number is what the day really costs, and the picture is approximate where it has to be.
 */
fun freeMinutes(
    busy: List<Busy>,
    windowStart: Int = DAY_START_MINUTE,
    windowEnd: Int = DAY_END_MINUTE,
): Int {
    if (windowEnd <= windowStart) return 0
    val taken = mergedBusy(busy, windowStart, windowEnd).sumOf { it.lengthMinutes }
    return (windowEnd - windowStart - taken).coerceAtLeast(0)
}
