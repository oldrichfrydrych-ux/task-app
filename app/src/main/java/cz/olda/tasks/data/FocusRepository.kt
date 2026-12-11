package cz.olda.tasks.data

import cz.olda.tasks.data.dao.FocusSessionDao
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.DiscardedSessions
import cz.olda.tasks.data.focus.FocusRun
import cz.olda.tasks.data.focus.isForgotten
import cz.olda.tasks.data.focus.nextBooking
import cz.olda.tasks.data.focus.pausesAfterCorrection
import cz.olda.tasks.data.focus.place
import cz.olda.tasks.data.focus.runIsAbandoned
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.data.focus.TaskRun
import java.time.Clock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What the focus screen and the chip both read, as one value: the open session (running or
 * paused), when the current break ends, how many rounds of the set are done, and whether the open
 * session looks forgotten (see `isForgotten`). [forgotten] is worked out when the state is
 * collected, so a consumer that ticks must re-read it.
 */
data class FocusState(
    val session: FocusSessionEntity?,
    val breakEndsAt: Long?,
    val roundsDone: Int,
    val forgotten: Boolean,
    val breakTaskId: Long? = null,
)

/**
 * The single writer of `focus_session`, and the one place that decides what a start, a pause, an
 * acknowledgement and a stop mean. The screen, the service and the statistics go through it.
 *
 * **Nothing here closes a session because time ran out.** A Pomodoro round that passes its planned
 * length keeps running, and the ring shows the overrun, until [acknowledge] (or [stop]) is called:
 * the bell is a prompt, not a cut-off. That holds for the backstop too: [endForgottenRun] ends the
 * *run* of a session nobody came back to and leaves its row open, so no figure is ever invented.
 *
 * Every write takes [lock], which is what makes two quick Start taps one row: the check for a
 * running session and the insert happen together, so the second tap sees the first one's row.
 * That holds for as long as this is the only instance in the process, which `AppContainer`
 * guarantees; `focus_session` cannot express "at most one open row" as a constraint.
 */
class FocusRepository(
    private val dao: FocusSessionDao,
    private val settings: SettingsRepository,
    private val bells: BellBooking,
    private val clock: Clock,
    /**
     * Where a row discarded by hand waits for its Undo; see [DiscardedSessions] for why it waits
     * here, beside the table, and not on the screen that discarded it. The app hands in one built
     * on the process-long scope; the default is one of the same length for a test that does not
     * care about undo.
     */
    private val discards: DiscardedSessions = DiscardedSessions(),
) {
    private val lock = Mutex()

    /**
     * Every write: under [lock], and **uncancellable once it has started**.
     *
     * Several of these are more than one step and the *later* steps are the promise. [acknowledge]
     * closes the row and then books the break's bell and writes three keys; [stop] and a [correct]
     * of the open session close the row and then [endRun]. The Focus screen's buttons run in
     * `viewModelScope`, which dies with the navigation entry that Back out of Focus pops, and the
     * notification's End makes the service stop itself - so a cancellation landing between two
     * steps could record a round and never start the break he had just earned, or leave a bell
     * booked for a session that was over.
     *
     * `FocusService` already pays for this with a scope of its own, which a test found the hard way:
     * with the service's scope, End left the bell booked. Doing it here covers every caller at once
     * - the screen, the service and the receivers - rather than once per caller.
     *
     * *Acquiring* the lock is still cancellable: a write that has not begun loses nothing by not
     * beginning. These are all sub-millisecond writes to a local database, so nothing waits long.
     */
    private suspend fun <T> write(body: suspend () -> T): T =
        lock.withLock { withContext(NonCancellable) { body() } }

    fun observeState(): Flow<FocusState> = combine(
        dao.observeRunning(),
        settings.observeString(SettingsRepository.FOCUS_BREAK_ENDS_AT, null),
        settings.observeString(SettingsRepository.FOCUS_ROUNDS_DONE, null),
        settings.observeString(SettingsRepository.FOCUS_BREAK_TASK_ID, null),
    ) { session, breakEndsAt, roundsDone, breakTaskId ->
        FocusState(
            session = session,
            breakEndsAt = breakEndsAt?.toLongOrNull(),
            roundsDone = roundsDone?.toIntOrNull() ?: 0,
            forgotten = session?.let { isForgotten(it, clock.millis()) } ?: false,
            breakTaskId = breakTaskId?.toLongOrNull(),
        )
    }

    /**
     * Starts a session and returns its id, or **0 when one is already open**: the second of two
     * quick taps is refused and changes nothing. A Pomodoro books the bell for the end of its round;
     * a stopwatch has no bell and books the **backstop** instead, because it too holds the quiet and
     * something has to be due to end it. Starting also ends any break in progress.
     */
    suspend fun start(taskId: Long?, mode: String, plannedMillis: Long?): Long = write {
        if (dao.countRunning() > 0) return@write 0
        val now = clock.millis()
        settings.setString(SettingsRepository.FOCUS_BREAK_ENDS_AT, null)
        settings.setString(SettingsRepository.FOCUS_BREAK_TASK_ID, null)
        val started = FocusSessionEntity(
            taskId = taskId, startedAt = now, endedAt = null, pausedAt = null,
            mode = mode, plannedMillis = plannedMillis,
        )
        val id = dao.insert(started)
        // Cancelled first because a break's bell may still be booked and [nextBooking] has no
        // cancel to give; then the slot goes to whatever this row wants, by the one rule every
        // other booking here follows.
        bells.cancel()
        nextBooking(started, now)?.let { bells.place(it) }
        id
    }

    suspend fun pause(): Unit = write {
        val session = running() ?: return@write
        if (session.pausedAt != null) return@write
        dao.update(session.copy(pausedAt = clock.millis()))
        bells.cancel()
    }

    /**
     * Ends the open pause and books what the round wants next: the rest of its length, or - once the
     * bell has already rung - the backstop, so a resumed round is never left with nothing booked.
     */
    suspend fun resume(): Unit = write {
        val session = running() ?: return@write
        val now = clock.millis()
        val resumed = foldPause(session, now)
        if (resumed === session) return@write
        dao.update(resumed)
        nextBooking(resumed, now)?.let { bells.place(it) }
    }

    /**
     * "I heard the bell": closes the session **at this moment**, so a round left running for an
     * hour past its bell records that hour. For a Pomodoro it then starts the break (long after
     * the last round of a set) and counts the round; a stopwatch just closes.
     */
    suspend fun acknowledge(): Unit = write {
        val session = running() ?: return@write
        val now = clock.millis()
        dao.update(close(session, now))
        if (session.mode != FocusMode.POMODORO) {
            bells.cancel()
            return@write
        }
        val step = FocusRun.next(
            roundsDone = readInt(SettingsRepository.FOCUS_ROUNDS_DONE, 0),
            roundsPerSet = readInt(SettingsRepository.FOCUS_ROUNDS_PER_SET, FocusRun.DEFAULT_ROUNDS_PER_SET),
            shortBreakMillis = readLong(SettingsRepository.FOCUS_SHORT_BREAK_MILLIS, FocusRun.DEFAULT_SHORT_BREAK_MILLIS),
            longBreakMillis = readLong(SettingsRepository.FOCUS_LONG_BREAK_MILLIS, FocusRun.DEFAULT_LONG_BREAK_MILLIS),
        )
        val breakEndsAt = now + step.breakMillis
        settings.setString(SettingsRepository.FOCUS_BREAK_ENDS_AT, breakEndsAt.toString())
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, step.roundsDoneAfter.toString())
        settings.setString(SettingsRepository.FOCUS_BREAK_TASK_ID, session.taskId?.toString())
        bells.book(breakEndsAt)
    }

    /**
     * Books whatever the open session wants next, and nothing when it wants nothing; see
     * [nextBooking]. What the bell calls after ringing a round: the alarm slot it has just emptied
     * goes to the **backstop**, so a round he never comes back to is ended by
     * [endForgottenRun] instead of leaving the phone quiet until he next opens the app.
     */
    suspend fun rebookBell(): Unit = write {
        val session = running() ?: return@write
        nextBooking(session, clock.millis())?.let { bells.place(it) }
    }

    /**
     * The backstop. Ends the **run** of a session nobody came back to - the bell cancelled, the
     * break keys and the round count cleared - and **leaves the row open**, which is what releases
     * the quiet: `QuietMode` reads the same [runIsAbandoned] and stops owing the phone its silence.
     *
     * Returns false and changes nothing while the session is still inside the threshold, or when
     * none is open. It never closes a row: an `endedAt` stamped eight hours after a 25-minute round
     * would invent focus time he never spent, so what the sitting was worth stays his to say,
     * through the forgotten panel's Stop now / Type when it ended / Discard.
     */
    suspend fun endForgottenRun(): Boolean = write {
        val session = running() ?: return@write false
        if (!runIsAbandoned(session, clock.millis())) return@write false
        endRun()
        true
    }

    /** Closes the open session, if any, and ends the run: no break, no round count, no bell. */
    suspend fun stop(): Unit = write { stopLocked() }

    /** [stop], but only when the open session is on [taskId]; the hook for completing a task. */
    suspend fun stopFor(taskId: Long): Unit = write {
        if (running()?.taskId == taskId) stopLocked()
    }

    /**
     * Rewrites a session's times and task, as the history screen's correction, from [startedAt] to
     * [endedAt].
     *
     * **His pauses come with it**, less whatever the new span has no room for; see
     * [pausesAfterCorrection] for why, and for what the editor shows him so that neither outcome is
     * silent. An open pause is folded up to the typed end first, exactly as closing a session folds
     * it, so the stretch he spent paused is not handed back as worked time.
     *
     * Returns false and changes nothing when [endedAt] is not after [startedAt] (or the row is gone).
     * The statistics clamp a negative span to zero, so such a row would not crash anything; it would
     * quietly count as nothing and nobody would know why a total was short. Correcting the **open**
     * session closes it, which ends the run exactly as [stop] does: bell, break and round count.
     */
    suspend fun correct(id: Long, startedAt: Long, endedAt: Long, taskId: Long?): Boolean = write {
        if (endedAt <= startedAt) return@write false
        val session = dao.get(id) ?: return@write false
        val paused = session.pausedAt
            ?.let { session.pausedMillis + (endedAt - it).coerceAtLeast(0) }
            ?: session.pausedMillis
        dao.update(
            session.copy(
                startedAt = startedAt, endedAt = endedAt, taskId = taskId,
                pausedAt = null, pausedMillis = pausesAfterCorrection(paused, startedAt, endedAt),
            ),
        )
        if (session.endedAt == null) endRun()
        true
    }

    /**
     * Records a session that was never timed: one he forgot to start, or that happened away from the
     * phone. It is a **closed stopwatch row** from [startedAt] to [endedAt] on [taskId], no pauses,
     * and returns its id, or **0 when [endedAt] is not after [startedAt]** (nothing is written).
     *
     * It is not [start]: it does not look at the running session, book a bell or touch a break, so
     * adding to the past while something runs leaves that session as it was.
     */
    suspend fun addPast(taskId: Long?, startedAt: Long, endedAt: Long): Long = write {
        if (endedAt <= startedAt) return@write 0
        dao.insert(
            FocusSessionEntity(
                taskId = taskId, startedAt = startedAt, endedAt = endedAt, pausedAt = null,
                mode = FocusMode.STOPWATCH, plannedMillis = null,
            ),
        )
    }

    /** Removes the row and returns it, so a caller that offers an undo can [restore] it; null if it was gone. */
    suspend fun discard(id: Long): FocusSessionEntity? = write { remove(id) }

    /**
     * [discard], and **holds the row for its Undo**: it leaves the table at once, so every total is
     * right the moment he taps, and it waits in [undoable] for a few seconds in case the tap was a
     * mistake. [undoDiscards] puts back everything still waiting.
     *
     * The hold is taken inside the same uncancellable [write] as the delete - `remove` suspends on
     * both `dao.get` and `dao.delete`, so "nothing can suspend in between" was never true, and what
     * actually holds the promise is that nothing can *cancel* in between. A cancellation in that gap
     * would leave the row deleted with nothing offering it back, which is the one outcome this
     * screen must never have.
     */
    suspend fun discardAndHold(id: Long): FocusSessionEntity? = write {
        remove(id)?.also { discards.hold(it) }
    }

    /** The rows discarded inside the last window, still offered back; see [discardAndHold]. */
    val undoable: StateFlow<List<FocusSessionEntity>> get() = discards.held

    /**
     * Puts back every row still held, exactly as it was, and stops offering them. Returns at once:
     * the work runs in the hold's own scope, not the caller's, so the screen the Undo was tapped on
     * can leave without taking the restore with it.
     */
    fun undoDiscards() {
        discards.restoreEach { restore(it) }
    }

    /**
     * The delete itself, with the lock already held.
     *
     * Throwing away the **open** session ends the run, exactly as [stop] does: not only its bell but
     * its place in the set. Cancelling the bell alone left `FOCUS_ROUNDS_DONE` behind, so the next
     * round he acknowledged counted as the discarded set continuing and handed him a long break
     * early. A closed row is just a record, and removing one ends nothing.
     */
    private suspend fun remove(id: Long): FocusSessionEntity? {
        val session = dao.get(id) ?: return null
        if (session.endedAt == null) endRun()
        dao.delete(session)
        return session
    }

    /**
     * Puts a [discard]ed row back exactly as it was, id and pauses included. A row that was open is
     * not restored while another is: at most one open row is the rule the lock keeps.
     *
     * **Without its task, if the task went while the undo was being offered.** A hard delete inside
     * that window leaves the foreign key with nothing to point at, and the insert would be refused -
     * costing him a record of time he really worked because of something unrelated he did next to
     * it. The table itself says the same thing a different way: the link is `ON DELETE SET NULL`,
     * so a session keeps its minutes and loses its name.
     *
     * **An open row gets its alarm back too**, by the same rule [start] uses, since [remove] ended
     * the run and cancelled it. Unreachable today - the past list holds closed rows only and the
     * forgotten panel discards without an undo - but a restored open session with nothing booked is
     * the hole [start] had for a stopwatch, waiting for the day that panel gains one.
     */
    suspend fun restore(session: FocusSessionEntity): Unit = write {
        if (session.endedAt == null && dao.countRunning() > 0) return@write
        val taskId = session.taskId?.takeIf { dao.taskExists(it) }
        val restored = session.copy(taskId = taskId)
        dao.insert(restored)
        if (restored.endedAt == null) nextBooking(restored, clock.millis())?.let { bells.place(it) }
    }

    /**
     * Changes only which task a session is on. Unlike [correct] it leaves the times and the pauses
     * alone, so naming a row differently cannot change how much time it is worth. False if it is gone.
     */
    suspend fun setTask(id: Long, taskId: Long?): Boolean = write {
        val session = dao.get(id) ?: return@write false
        dao.update(session.copy(taskId = taskId))
        true
    }

    /**
     * What task detail says about focus on [taskId]: the closed total and whether a session on it is
     * open. The total is the one query that already clamps and subtracts pauses, re-asked whenever
     * one of the task's rows changes; the open row is read from the same emission and kept out of it.
     */
    fun observeTaskFocus(taskId: Long): Flow<TaskFocus> = dao.observeForTask(taskId).map { rows ->
        val open = rows.firstOrNull { it.endedAt == null }
        TaskFocus(
            closedMillis = dao.closedMillisForTask(taskId),
            run = when {
                open == null -> TaskRun.Idle
                open.pausedAt != null -> TaskRun.Paused
                else -> TaskRun.Running
            },
        )
    }

    /**
     * Every session that is over, newest first: what the list of past sessions reads. `observeBetween`
     * returns the open row too (the session running now); it is left out here because it has its own
     * face on the screen and is not yet a record.
     */
    fun observeClosed(): Flow<List<FocusSessionEntity>> = dao.observeBetween(0, Long.MAX_VALUE)
        .map { rows -> rows.filter { it.endedAt != null }.sortedByDescending { it.startedAt } }

    /** What the task has already earned: closed sessions only, so a ring can start from it. */
    suspend fun closedMillisForTask(taskId: Long): Long = dao.closedMillisForTask(taskId)

    private suspend fun stopLocked() {
        running()?.let { dao.update(close(it, clock.millis())) }
        endRun()
    }

    /** No break, no round count, no bell: what is left of a run once its session is closed. */
    private suspend fun endRun() {
        settings.setString(SettingsRepository.FOCUS_BREAK_ENDS_AT, null)
        settings.setString(SettingsRepository.FOCUS_BREAK_TASK_ID, null)
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, null)
        bells.cancel()
    }

    private suspend fun running(): FocusSessionEntity? = dao.observeRunning().first()

    /**
     * [session] ended at [now] with any open pause folded into `pausedMillis` first. Without the
     * fold, a session stopped while paused would keep `pausedAt` set and the paused stretch would
     * be counted as worked time.
     */
    private fun close(session: FocusSessionEntity, now: Long): FocusSessionEntity =
        foldPause(session, now).copy(endedAt = now)

    /** [session] with its open pause added to `pausedMillis` and cleared; the same object if none. */
    private fun foldPause(session: FocusSessionEntity, now: Long): FocusSessionEntity {
        val pausedAt = session.pausedAt ?: return session
        return session.copy(
            pausedAt = null,
            pausedMillis = session.pausedMillis + (now - pausedAt).coerceAtLeast(0),
        )
    }

    private suspend fun readLong(key: String, default: Long): Long =
        settings.getString(key)?.toLongOrNull()?.takeIf { it > 0 } ?: default

    private suspend fun readInt(key: String, default: Int): Int =
        settings.getString(key)?.toIntOrNull()?.takeIf { it >= 0 } ?: default
}
