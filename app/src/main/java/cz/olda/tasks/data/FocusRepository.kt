package cz.olda.tasks.data

import cz.olda.tasks.data.dao.FocusSessionDao
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.FocusRun
import cz.olda.tasks.data.focus.isForgotten
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.data.focus.TaskRun
import cz.olda.tasks.data.focus.remainingMillis
import java.time.Clock
import kotlinx.coroutines.flow.Flow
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
 * the bell is a prompt, not a cut-off.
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

    /** Ends the open pause and books the bell for what is left of the round; none once it has rung. */
    suspend fun resume(): Unit = lock.withLock {
        val session = running() ?: return
        val now = clock.millis()
        val resumed = foldPause(session, now)
        if (resumed === session) return
        dao.update(resumed)
        val left = remainingMillis(resumed, now)
        if (left != null && left > 0) bells.book(now + left)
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

    /** Closes the open session, if any, and ends the run: no break, no round count, no bell. */
    suspend fun stop(): Unit = lock.withLock { stopLocked() }

    /** [stop], but only when the open session is on [taskId]; the hook for completing a task. */
    suspend fun stopFor(taskId: Long): Unit = lock.withLock {
        if (running()?.taskId == taskId) stopLocked()
    }

    /**
     * Rewrites a session's times and task, as the history screen's correction. The worked span is
     * exactly [startedAt] to [endedAt]: pauses are not known for a hand-corrected row, so they are
     * cleared rather than left to subtract from a span the user has just stated.
     */
    suspend fun correct(id: Long, startedAt: Long, endedAt: Long, taskId: Long?): Unit = lock.withLock {
        val session = dao.get(id) ?: return
        if (session.endedAt == null) bells.cancel()
        dao.update(
            session.copy(
                startedAt = startedAt, endedAt = endedAt, taskId = taskId,
                pausedAt = null, pausedMillis = 0,
            ),
        )
    }

    suspend fun discard(id: Long): Unit = lock.withLock {
        val session = dao.get(id) ?: return
        if (session.endedAt == null) bells.cancel()
        dao.delete(session)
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

    /** What the task has already earned: closed sessions only, so a ring can start from it. */
    suspend fun closedMillisForTask(taskId: Long): Long = dao.closedMillisForTask(taskId)

    private suspend fun stopLocked() {
        running()?.let { dao.update(close(it, clock.millis())) }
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
