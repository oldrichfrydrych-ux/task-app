package cz.olda.tasks.data.share

/**
 * The names Do-day and this app address the shared Inbox by.
 *
 * **The one document both sides answer to** is
 * `docs/superpowers/specs/2026-12-04-inbox-sharing-design.md`. A name changed on one side only is
 * a column the other side reads as absent, which is why these are constants here rather than
 * literals in a query. Do-day has a file of this name too, but the two are not mirrors: it holds
 * only the names it reads, plus the `Uri` builders this file deliberately has none of. Where they
 * overlap they must agree, and the document — not the other file — is what says what is right.
 *
 * No `Uri` building lives here: that is `android.net`, and `data/` carries no Android imports so
 * Phase 8 can move it to a shared module unchanged. The provider assembles its own addresses.
 */
object InboxContract {

    /** `signature` level: Android grants it only to an app carrying the same signing certificate. */
    const val PERMISSION: String = "cz.olda.tasks.permission.SHARE_INBOX"

    /**
     * What `…/version` answers, and the first one is 1.
     *
     * **Version 1 includes goals.** Do-day gates the goal addresses on the version rather than
     * finding out by exception, and its own `GOALS_FROM_VERSION` is 1, so this app must not offer
     * version 1 without them. A later version may add columns; Do-day reads what it understands
     * and ignores the rest.
     */
    const val VERSION: Int = 1

    /** The authority is the app's own id plus this, so it is a literal on neither side. */
    const val AUTHORITY_SUFFIX: String = ".provider"

    const val PATH_TASKS: String = "tasks"
    const val PATH_ITEMS: String = "items"
    const val PATH_GOALS: String = "goals"
    const val PATH_VERSION: String = "version"

    /** Inclusive local epoch days, on `…/tasks` only. Omitting both means every dated task. */
    const val PARAM_FROM: String = "from"
    const val PARAM_TO: String = "to"

    const val COL_ID: String = "_id"
    const val COL_TITLE: String = "title"
    const val COL_DUE_DATE: String = "due_date"
    const val COL_DUE_MINUTE: String = "due_minute"
    const val COL_DURATION_MINUTES: String = "duration_minutes"
    const val COL_DONE: String = "done"
    const val COL_GOAL_ID: String = "goal_id"
    const val COL_LIST_COLOR: String = "list_color"
    const val COL_LIST_NAME: String = "list_name"
    const val COL_WISHED_FOR_DATE: String = "wished_for_date"
    const val COL_WISHED_FOR_MINUTE: String = "wished_for_minute"
    const val COL_LENGTH_MINUTES: String = "length_minutes"
    const val COL_TIMES_PER_PERIOD: String = "times_per_period"
    const val COL_PERIOD: String = "period"
    const val COL_UPDATED_AT: String = "updated_at"
    const val COL_VERSION: String = "version"

    /** The two values `period` may hold — the names of Do-day's own `GoalPeriod`. */
    val PERIODS: Set<String> = setOf("WEEK", "MONTH")
}
