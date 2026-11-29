package cz.olda.tasks.data.day

/**
 * The day the grid draws, and the window free time is measured inside: 08:00 to 20:00. The hours
 * before and after exist — a task can be dated to 06:00 — but they are not part of the day Olda
 * plans, so work out there neither shows in the grid nor eats into "2 h 30 free".
 */
const val DAY_START_MINUTE = 8 * 60
const val DAY_END_MINUTE = 20 * 60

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
 * How many minutes of the window nothing is booked in.
 *
 * Overlaps count once: two tasks at 10:00 and 10:30, an hour each, take 90 minutes and not 120.
 * Anything outside the window is clipped to it, so a task from 07:30 to 08:30 takes 30. An
 * overbooked day comes back as 0, never negative.
 */
fun freeMinutes(
    busy: List<Busy>,
    windowStart: Int = DAY_START_MINUTE,
    windowEnd: Int = DAY_END_MINUTE,
): Int {
    val window = (windowEnd - windowStart).coerceAtLeast(0)
    val clipped = busy
        .map { span ->
            span.startMinute.coerceIn(windowStart, windowEnd) to
                (span.startMinute + span.lengthMinutes).coerceIn(windowStart, windowEnd)
        }
        .filter { (start, end) -> end > start }
        .sortedBy { it.first }

    // Walk them in order, growing one run while they touch or overlap, and bank it when they stop.
    var taken = 0
    var runStart: Int? = null
    var runEnd = 0
    clipped.forEach { (start, end) ->
        when {
            runStart == null -> { runStart = start; runEnd = end }
            start > runEnd -> { taken += runEnd - runStart!!; runStart = start; runEnd = end }
            else -> runEnd = maxOf(runEnd, end)
        }
    }
    runStart?.let { taken += runEnd - it }

    return (window - taken).coerceAtLeast(0)
}
