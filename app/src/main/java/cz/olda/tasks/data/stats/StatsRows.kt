package cz.olda.tasks.data.stats

/**
 * The rows the statistics screen is counted from.
 *
 * They live here rather than in the DAO because the counting is what owns them: the pure functions
 * in this package take these and nothing else, and Room merely projects its queries into them. A
 * row is deliberately narrower than a task — a statistic that could reach a task's title would
 * grow into a second task list.
 */

/**
 * One completed task inside the period.
 *
 * [listName] and [listColorHex] come from the list **as it is now**, not as it was when the task
 * was ticked, which is what a rename or a recolour should do to a chart. They are empty strings
 * when the list row is gone: the query joins leniently so a completion still counts in the total,
 * and [listName] being empty is how `summarise` knows to leave it out of the by-list shares. See
 * the ledger's ruling for Task 4.
 */
data class CompletionRow(
    val completedAt: Long,
    val dueDate: Long?,
    /** Grouped by, rather than by [listName]: nothing stops two lists sharing a name. */
    val listId: Long,
    val listName: String,
    val listColorHex: String,
    val durationMinutes: Int?,
)

/** One task still open, for the panel that reads the present rather than the period. */
data class OpenRow(
    val dueDate: Long?,
    val listId: Long,
    val durationMinutes: Int?,
)

/**
 * One focus session that started inside the period, with the task and list it belongs to **as they
 * are now**. [endedAt] is null for the session that is running, which `summarise` leaves out: a
 * running session is shown live elsewhere and is never folded into a total.
 *
 * The task and list fields are empty and [taskId] null for a session started on its own, and the
 * list fields are empty for a task whose list row is gone — the join is lenient, like
 * [CompletionRow]'s, so the time still counts in the total.
 */
data class FocusRow(
    val taskId: Long?,
    val taskTitle: String,
    val listId: Long,
    val listName: String,
    val listColorHex: String,
    val startedAt: Long,
    val endedAt: Long?,
    val pausedMillis: Long,
)
