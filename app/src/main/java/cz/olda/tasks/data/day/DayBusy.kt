package cz.olda.tasks.data.day

import cz.olda.tasks.data.entity.TaskEntity

/**
 * What a task with no length is worth: half an hour, which `docs/design.md` fixes. Most of Olda's
 * tasks will never be given a length, and a day of 15-minute slivers would be a lie in the other
 * direction.
 */
const val DEFAULT_LENGTH_MINUTES = 30

/**
 * The spans these tasks take out of a day.
 *
 * **A task with no time takes nothing.** Most of his tasks have no time at all, and one of those
 * has no start to occupy — were it counted, a day of fourteen undated errands would read as fully
 * booked while the grid showed an empty morning.
 */
fun List<TaskEntity>.busySpans(): List<Busy> = mapNotNull { task ->
    val start = task.dueMinute ?: return@mapNotNull null
    Busy(start, task.durationMinutes ?: DEFAULT_LENGTH_MINUTES)
}
