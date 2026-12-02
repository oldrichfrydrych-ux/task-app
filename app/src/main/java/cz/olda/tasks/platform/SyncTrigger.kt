package cz.olda.tasks.platform

import cz.olda.tasks.data.dao.ListDao
import cz.olda.tasks.data.dao.TaskDao
import java.util.concurrent.atomic.AtomicBoolean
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
 *
 * Nothing is asked for **while a sync is running**: the run answers the write itself. See
 * [whileSyncing].
 */
class SyncTrigger(
    private val scope: CoroutineScope,
    private val taskDao: TaskDao,
    private val listDao: ListDao,
    private val onChange: () -> Unit,
) {
    private var collecting = false

    /** Set for the length of a run, so the run's own writes cannot ask for another one. */
    private val syncing = AtomicBoolean(false)

    /** A write that landed during a run, which that run goes round again to pick up. */
    private val held = AtomicBoolean(false)

    /** Idempotent: a second call does not collect the flows twice. */
    fun start() {
        if (collecting) return
        collecting = true
        scope.launch { taskDao.observeLastChange().drop(1).collect { ask() } }
        scope.launch { listDao.observeLastChange().drop(1).collect { ask() } }
    }

    /**
     * Runs one sync, asking for nothing while it goes.
     *
     * Without this the debounced run killed itself. `SyncScheduling.enqueueAfterEdit` is REPLACE —
     * it has to be, so a burst of typing is one sync after the typing stops — and a run writes to
     * `tasks` as it goes: `setSyncState` after each push, whole rows on a pull. Room invalidates
     * the table, the collectors above ask, REPLACE cancels the run that made the write. On the
     * phone on 2 December that happened to **both** edit-triggered runs and neither of the
     * app-open ones, which use a different work name and so were never the thing replaced.
     *
     * Held and answered **inside the run**, not asked for afterwards. The trigger cannot tell the
     * engine's writes from Olda's, so dropping would silently lose a task he typed while the sync
     * was going — the quiet loss this phase exists to prevent. Asking afterwards does not work
     * either, and the first attempt at this fix proved it on the phone: the ask still landed while
     * `doWork` was writing its settings rows and returning, so `REPLACE` still had a live run to
     * kill. It won that race once and lost it once, 38 ms apart. Anything that asks from inside
     * the worker races the worker.
     *
     * Room's invalidation is asynchronous, so an emission can still land just after the run ends
     * and ask then. That is harmless: the run is over, and nothing is left to cancel.
     */
    suspend fun <T> whileSyncing(block: suspend () -> T): T {
        syncing.set(true)
        try {
            val first = block()
            // A write that landed mid-run is not in what the run already read, and asking for it
            // is not an option: the ask REPLACEs this very work and kills it. So the run goes
            // round once more itself. Once, and not until the database is quiet — the second pass
            // writes shadows of its own, so "repeat until nothing changed" would never stop.
            return if (held.getAndSet(false)) block() else first
        } finally {
            syncing.set(false)
            held.set(false)
        }
    }

    private fun ask() {
        if (syncing.get()) held.set(true) else onChange()
    }
}
