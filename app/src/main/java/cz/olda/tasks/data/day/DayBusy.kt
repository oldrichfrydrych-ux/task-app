package cz.olda.tasks.data.day

import cz.olda.tasks.data.entity.TaskEntity

/**
 * What a task with no length is worth: half an hour, which `docs/design.md` fixes. Most of Olda's
 * tasks will never be given a length, and a day of 15-minute slivers would be a lie in the other
 * direction.
 */
const val DEFAULT_LENGTH_MINUTES = 30

/**
 * These tasks as the day's blocks, each keeping its id so the grid can draw and drag it.
 *
 * **A task with no time takes nothing.** Most of his tasks have no time at all, and one of those
 * has no start to occupy — were it counted, a day of fourteen undated errands would read as fully
 * booked while the grid showed an empty morning.
 *
 * This is the one place that rule and the half-hour default live, which is why [busySpans] is
 * written in terms of it: the free-time number and the grid must agree about what a task occupies,
 * and two implementations of "no length means 30 minutes" would eventually not.
 */
fun List<TaskEntity>.timedTasks(): List<TimedTask> = mapNotNull { task ->
    val start = task.dueMinute ?: return@mapNotNull null
    TimedTask(task.id, start, task.durationMinutes ?: DEFAULT_LENGTH_MINUTES)
}

/** The spans these tasks take out of a day, for the free-time sum. See [timedTasks]. */
fun List<TaskEntity>.busySpans(): List<Busy> =
    timedTasks().map { Busy(it.startMinute, it.lengthMinutes) }
