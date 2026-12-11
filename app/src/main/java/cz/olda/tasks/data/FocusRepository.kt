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
import cz.olda.tasks.data.focus.runIsAbandoned
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.data.focus.TaskRun
import java.time.Clock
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
     * a stopwatch has no bell. Starting also ends any break in progress.
     */
    suspend fun start(taskId: Long?, mode: String, plannedMillis: Long?): Long = lock.withLock {
        if (dao.countRunning() > 0) return 0
        val now = clock.millis()
        settings.setString(SettingsRepository.FOCUS_BREAK_ENDS_AT, null)
        settings.setString(SettingsRepository.FOCUS_BREAK_TASK_ID, null)
        val id = dao.insert(
            FocusSessionEntity(
                taskId = taskId, startedAt = now, endedAt = null, pausedAt = null,
                mode = mode, plannedMillis = plannedMillis,
            ),
        )
        val round = plannedMillis?.takeIf { mode == FocusMode.POMODORO && it > 0 }
        if (round != null) bells.book(now + round) else bells.cancel()
        id
    }

    suspend fun pause(): Unit = lock.withLock {
        val session = running() ?: return
        if (session.pausedAt != null) return
        dao.update(session.copy(pausedAt = clock.millis()))
        bells.cancel()
    }

    /**
     * Ends the open pause and books what the round wants next: the rest of its length, or - once the
     * bell has already rung - the backstop, so a resumed round is never left with nothing booked.
     */
    suspend fun resume(): Unit = lock.withLock {
        val session = running() ?: return
        val now = clock.millis()
        val resumed = foldPause(session, now)
        if (resumed === session) return
        dao.update(resumed)
        nextBooking(resumed, now)?.let { bells.book(it) }
    }

    /**
     * "I heard the bell": closes the session **at this moment**, so a round left running for an
     * hour past its bell records that hour. For a Pomodoro it then starts the break (long after
     * the last round of a set) and counts the round; a stopwatch just closes.
     */
    suspend fun acknowledge(): Unit = lock.withLock {
        val session = running() ?: return
        val now = clock.millis()
        dao.update(close(session, now))
        if (session.mode != FocusMode.POMODORO) {
            bells.cancel()
            return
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
    suspend fun rebookBell(): Unit = lock.withLock {
        val session = running() ?: return
        nextBooking(session, clock.millis())?.let { bells.book(it) }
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
    suspend fun endForgottenRun(): Boolean = lock.withLock {
        val session = running() ?: return false
        if (!runIsAbandoned(session, clock.millis())) return false
        endRun()
        true
    }

    /** Closes the open session, if any, and ends the run: no break, no round count, no bell. */
    suspend fun stop(): Unit = lock.withLock { stopLocked() }

    /** [stop], but only when the open session is on [taskId]; the hook for completing a task. */
    suspend fun stopFor(taskId: Long): Unit = lock.withLock {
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
    suspend fun correct(id: Long, startedAt: Long, endedAt: Long, taskId: Long?): Boolean = lock.withLock {
        if (endedAt <= startedAt) return false
        val session = dao.get(id) ?: return false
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
    suspend fun addPast(taskId: Long?, startedAt: Long, endedAt: Long): Long = lock.withLock {
        if (endedAt <= startedAt) return 0
        dao.insert(
            FocusSessionEntity(
                taskId = taskId, startedAt = startedAt, endedAt = endedAt, pausedAt = null,
                mode = FocusMode.STOPWATCH, plannedMillis = null,
            ),
        )
    }

    /** Removes the row and returns it, so a caller that offers an undo can [restore] it; null if it was gone. */
    suspend fun discard(id: Long): FocusSessionEntity? = lock.withLock { remove(id) }

    /**
     * [discard], and **holds the row for its Undo**: it leaves the table at once, so every total is
     * right the moment he taps, and it waits in [undoable] for a few seconds in case the tap was a
     * mistake. [undoDiscards] puts back everything still waiting.
     *
     * The hold is taken inside the lock, with nothing that can suspend between the delete and it:
     * a cancellation in that gap would leave the row deleted with nothing offering it back, which is
     * the one outcome this screen must never have.
     */
    suspend fun discardAndHold(id: Long): FocusSessionEntity? = lock.withLock {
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

    /** The delete itself, with the lock already held. */
    private suspend fun remove(id: Long): FocusSessionEntity? {
        val session = dao.get(id) ?: return null
        if (session.endedAt == null) bells.cancel()
        dao.delete(session)
        return session
    }

    /**
     * Puts a [discard]ed row back exactly as it was, id and pauses included. A row that was open is
     * not restored while another is: at most one open row is the rule the lock keeps.
     */
    suspend fun restore(session: FocusSessionEntity): Unit = lock.withLock {
        if (session.endedAt == null && dao.countRunning() > 0) return
        dao.insert(session)
    }

    /**
     * Changes only which task a session is on. Unlike [correct] it leaves the times and the pauses
     * alone, so naming a row differently cannot change how much time it is worth. False if it is gone.
     */
    suspend fun setTask(id: Long, taskId: Long?): Boolean = lock.withLock {
        val session = dao.get(id) ?: return false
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
