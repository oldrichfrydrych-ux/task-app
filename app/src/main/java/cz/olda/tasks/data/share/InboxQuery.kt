package cz.olda.tasks.data.share

/** One statement and the arguments it binds, ready for `SupportSQLiteDatabase.query`. */
data class InboxSql(val sql: String, val args: List<Any?>)

/**
 * The contract's three readable kinds, as statements over the tables this app already has.
 *
 * Pure text, so it is testable without a phone, and the mapping from a column Do-day asks for to
 * a column this app stores lives in exactly one place. The provider runs what comes out of here
 * and hands the cursor back; it decides nothing about the query itself.
 */
object InboxQuery {

    /**
     * A contract column and where it comes from. Order is the spec's order, which is what a
     * caller that passes no projection gets.
     */
    private val TASK_SOURCES: List<Pair<String, String>> = listOf(
        InboxContract.COL_ID to "tasks.id",
        InboxContract.COL_TITLE to "tasks.title",
        InboxContract.COL_DUE_DATE to "tasks.dueDate",
        InboxContract.COL_DUE_MINUTE to "tasks.dueMinute",
        InboxContract.COL_DURATION_MINUTES to "tasks.durationMinutes",
        InboxContract.COL_DONE to "tasks.done",
        InboxContract.COL_GOAL_ID to "tasks.goalId",
        InboxContract.COL_LIST_COLOR to "lists.colorHex",
        InboxContract.COL_LIST_NAME to "lists.name",
        InboxContract.COL_UPDATED_AT to "tasks.updatedAt",
    )

    private val ITEM_SOURCES: List<Pair<String, String>> = listOf(
        InboxContract.COL_ID to "tasks.id",
        InboxContract.COL_TITLE to "tasks.title",
        InboxContract.COL_DURATION_MINUTES to "tasks.durationMinutes",
        InboxContract.COL_WISHED_FOR_DATE to "tasks.wishedForDate",
        InboxContract.COL_WISHED_FOR_MINUTE to "tasks.wishedForMinute",
        InboxContract.COL_UPDATED_AT to "tasks.updatedAt",
    )

    private val GOAL_SOURCES: List<Pair<String, String>> = listOf(
        InboxContract.COL_ID to "goals.id",
        InboxContract.COL_TITLE to "goals.title",
        InboxContract.COL_LENGTH_MINUTES to "goals.lengthMinutes",
        InboxContract.COL_TIMES_PER_PERIOD to "goals.timesPerPeriod",
        InboxContract.COL_PERIOD to "goals.period",
        InboxContract.COL_UPDATED_AT to "goals.updatedAt",
    )

    val TASK_COLUMNS: List<String> = TASK_SOURCES.map { it.first }
    val ITEM_COLUMNS: List<String> = ITEM_SOURCES.map { it.first }
    val GOAL_COLUMNS: List<String> = GOAL_SOURCES.map { it.first }

    /**
     * A **left** join, so a task whose list row has gone arrives with a null colour rather than
     * being dropped: a task missing from Do-day is the stale-task anti-goal wearing another hat.
     */
    private const val TASK_FROM = "tasks LEFT JOIN lists ON lists.id = tasks.listId"

    /** Timed before untimed within a day, exactly as this app's own day queries order. */
    private const val TASK_ORDER =
        "tasks.dueDate, tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id"

    /**
     * Live tasks that have a day, **done ones included** — the `done` column is what Do-day draws
     * a ticked capsule from, and a row that vanished on being ticked would be a task gone missing.
     */
    fun tasks(
        projection: List<String>?,
        from: Long? = null,
        to: Long? = null,
        rowId: Long? = null,
        selection: String? = null,
        selectionArgs: List<String>? = null,
        sortOrder: String? = null,
    ): InboxSql {
        val clauses = mutableListOf("tasks.deletedAt IS NULL", "tasks.dueDate IS NOT NULL")
        val args = mutableListOf<Any?>()
        rowId?.let { clauses += "tasks.id = ?"; args += it }
        when {
            from != null && to != null -> {
                clauses += "tasks.dueDate BETWEEN ? AND ?"
                args += from
                args += to
            }
            from != null -> { clauses += "tasks.dueDate >= ?"; args += from }
            to != null -> { clauses += "tasks.dueDate <= ?"; args += to }
        }
        return build(TASK_SOURCES, projection, TASK_FROM, clauses, args, selection, selectionArgs, sortOrder, TASK_ORDER)
    }

    /**
     * Inbox items: the live, open, top-level tasks of the Inbox list that have no day.
     *
     * Not every undated task in the app — an undated line in a list of his own is that list's
     * business, and the spec leaves lists to this app. This is the Inbox, which is the one place
     * Do-day's *Někdy* section is about.
     */
    fun items(
        projection: List<String>?,
        rowId: Long? = null,
        selection: String? = null,
        selectionArgs: List<String>? = null,
        sortOrder: String? = null,
    ): InboxSql {
        val clauses = mutableListOf(
            "tasks.deletedAt IS NULL",
            "tasks.done = 0",
            "tasks.dueDate IS NULL",
            "tasks.parentTaskId IS NULL",
            "lists.isInbox = 1",
        )
        val args = mutableListOf<Any?>()
        rowId?.let { clauses += "tasks.id = ?"; args += it }
        return build(ITEM_SOURCES, projection, TASK_FROM, clauses, args, selection, selectionArgs, sortOrder, TASK_ORDER)
    }

    fun goals(projection: List<String>?, rowId: Long? = null, sortOrder: String? = null): InboxSql {
        val clauses = mutableListOf("goals.deletedAt IS NULL")
        val args = mutableListOf<Any?>()
        rowId?.let { clauses += "goals.id = ?"; args += it }
        return build(GOAL_SOURCES, projection, "goals", clauses, args, null, null, sortOrder, "goals.id")
    }

    /**
     * Assembles one statement.
     *
     * The projection is filtered against the kind's own columns and anything else dropped, which
     * is what keeps a name this contract has never heard of out of SQLite: there it would throw,
     * across the process boundary, into a flow Do-day is collecting. A projection that leaves
     * nothing behind is treated as none at all, because answering a cursor with no columns is a
     * less useful lie than answering the whole row.
     */
    private fun build(
        sources: List<Pair<String, String>>,
        projection: List<String>?,
        from: String,
        clauses: List<String>,
        args: List<Any?>,
        selection: String?,
        selectionArgs: List<String>?,
        sortOrder: String?,
        defaultOrder: String,
    ): InboxSql {
        val wanted = projection
            ?.let { asked -> sources.filter { it.first in asked } }
            ?.takeIf { it.isNotEmpty() }
            ?: sources
        val columns = wanted.joinToString(", ") { (name, source) -> "$source AS `$name`" }
        val where = (clauses + listOfNotNull(selection?.takeIf { it.isNotBlank() }?.let { "($it)" }))
            .joinToString(" AND ")
        val bound = args + (selectionArgs?.takeIf { !selection.isNullOrBlank() } ?: emptyList())
        val order = sortOrder?.takeIf { it.isNotBlank() } ?: defaultOrder
        return InboxSql("SELECT $columns FROM $from WHERE $where ORDER BY $order", bound)
    }
}
