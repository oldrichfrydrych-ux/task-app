package cz.olda.tasks.platform

import cz.olda.tasks.data.dao.ListDao
import cz.olda.tasks.data.dao.TaskDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Asks for a sync when the database is written to, so nothing in the app has to remember to.
 *
 * The same shape as Phase 3's [ReminderSync]: Room invalidates per table, so collecting a flow over
 * `tasks` re-emits on every write to it, and no call site can be the one that forgot. What arrives
 * here is only a request — the minute of waiting, and the collapsing of a burst into one run, are
 * WorkManager's job (see [SyncScheduling.enqueueAfterEdit]).
 *
 * The **first** emission is dropped. A flow hands over its current value the moment it is
 * collected, and treating that as a change would mean every app start asked for a sync here as well
 * as from the activity. Phase 3's reminders arrived late for a near-identical reason — re-booking on
 * every write spent an allowance Android grants only a handful of times an hour — so a trigger that
 * fires on nothing happening is a mistake this project has already paid for once.
 */
class SyncTrigger(
    private val scope: CoroutineScope,
    private val taskDao: TaskDao,
    private val listDao: ListDao,
    private val onChange: () -> Unit,
) {
    private var collecting = false

    /** Idempotent: a second call does not collect the flows twice. */
    fun start() {
        if (collecting) return
        collecting = true
        scope.launch { taskDao.observeLastChange().drop(1).collect { onChange() } }
        scope.launch { listDao.observeLastChange().drop(1).collect { onChange() } }
    }
}
