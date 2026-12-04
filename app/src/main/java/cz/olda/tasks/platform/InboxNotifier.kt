package cz.olda.tasks.platform

import android.content.Context
import androidx.room.InvalidationTracker
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.share.InboxContract

/**
 * Tells Do-day that something it reads has changed, within a second of it happening.
 *
 * It listens to Room's own invalidation tracker rather than to a list of places that write, and
 * that is the whole design: the write that matters most is the one no call site here knows about —
 * a task ticked in Gmail, pulled down by this app's Google Tasks sync in a worker. The tracker
 * sees that for the same reason it sees a tap on a screen, and a new write path added in some
 * later phase is covered the day it is written.
 *
 * Started by `TasksApplication`, in the process-long way `ReminderSync` and `SyncTrigger` are: a
 * change made with no screen open still has to reach the other app.
 */
class InboxNotifier(context: Context, private val database: AppDatabase) {

    private val resolver = context.contentResolver

    private val tasks = InboxProvider.uriFor(context, InboxContract.PATH_TASKS)
    private val items = InboxProvider.uriFor(context, InboxContract.PATH_ITEMS)
    private val goals = InboxProvider.uriFor(context, InboxContract.PATH_GOALS)

    private val observer = object : InvalidationTracker.Observer(WATCHED) {
        override fun onInvalidated(tables: Set<String>) {
            // A task is both a task and, when it has no day, an Inbox item — one table, two
            // addresses. And a list carries `list_name` and `list_color` for every task on it, so
            // a rename or a recolour changes rows Do-day is drawing even though no task moved.
            if (TASKS_TABLE in tables || LISTS_TABLE in tables) {
                resolver.notifyChange(tasks, null)
                resolver.notifyChange(items, null)
            }
            if (GOALS_TABLE in tables) {
                resolver.notifyChange(goals, null)
            }
        }
    }

    fun start() = database.invalidationTracker.addObserver(observer)

    private companion object {
        const val TASKS_TABLE = "tasks"
        const val LISTS_TABLE = "lists"
        const val GOALS_TABLE = "goals"
        val WATCHED = arrayOf(TASKS_TABLE, LISTS_TABLE, GOALS_TABLE)
    }
}
