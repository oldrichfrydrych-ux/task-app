package cz.olda.tasks.ui.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.FocusRun
import cz.olda.tasks.data.focus.RingState
import cz.olda.tasks.data.focus.ringFraction
import cz.olda.tasks.platform.QuietAllowances
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Everything the focus screen draws that does **not** change every second: the rows, the task they
 * are about and the lengths it is measured against. The ticking number lives apart (see
 * [FocusViewModel.now]) so a tick re-draws the screen without asking the database anything.
 *
 * [plannedMillis] is what the ring is drawn against: a round's length for a Pomodoro, the task's own
 * duration for a stopwatch. [priorMillis] is the task's earlier time and only a stopwatch counts it:
 * a round is measured on its own. [breakMillis] is the length of the break in progress.
 */
data class FocusUi(
    val state: FocusState,
    val taskId: Long?,
    val taskTitle: String?,
    val listName: String?,
    val listColorHex: String?,
    val priorMillis: Long,
    val plannedMillis: Long?,
    val roundsPerSet: Int,
    val breakMillis: Long,
) {
    /**
     * What the ring is handed at [now]. One direction throughout: a Pomodoro round, a stopwatch and
     * a break all **fill** toward their length, and past the plan a round or stopwatch is the full
     * overrun ring, which is why the design calls it one display for two modes. A break that has
     * run out is simply full; it is never an overrun.
     */
    fun ringAt(now: Long): RingState {
        val session = state.session
        if (session == null) {
            val ends = state.breakEndsAt ?: return RingState(0f, false, 0L)
            if (breakMillis <= 0) return RingState(0f, false, 0L)
            val left = (ends - now).coerceIn(0, breakMillis)
            return RingState(1f - left.toFloat() / breakMillis, false, 0L)
        }
        return ringFraction(session, priorMillis, plannedMillis, now)
    }
}

/**
 * The focus screen's state and its one-second tick.
 *
 * [ui] is read from the database and changes when a row does; [now] is a clock that only the screen
 * collects, so nothing ticks while the screen is away (and nothing is written by ticking). A round
 * is never closed here because its time ran out: that is the repository's rule, and the bell is a
 * prompt, so the ring simply shows the overrun until [acknowledge].
 *
 * The task the next session is for comes from wherever the screen was opened ([openFor]). After a
 * round the break has no session to name it, so the repository keeps the task with the break (see
 * `FocusState.breakTaskId`) and it survives the process.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FocusViewModel(
    private val repository: FocusRepository,
    private val tasks: TaskRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    /** What his Do Not Disturb policy lets through; read when the screen needs it, not at start. */
    private val allowedThrough: () -> QuietAllowances? = { null },
    /** Whether the phone's filter is on priority-only now; default true for a test that stores the key alone. */
    private val quietFilterOn: () -> Boolean = { true },
) : ViewModel() {

    private val openedFor = MutableStateFlow<Long?>(null)

    /** What the screen draws; null until the first read, which is not "nothing running". */
    val ui: StateFlow<FocusUi?> = combine(repository.observeState(), openedFor) { state, opened ->
        state to opened
    }.mapLatest { (state, opened) -> build(state, opened) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Wall-clock millis, once a second while the screen is collecting. */
    val now: StateFlow<Long> = flow {
        while (true) {
            emit(clock.millis())
            delay(1_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), clock.millis())

    /**
     * Whether the phone really is on quiet: quiet mode stored the filter it replaced **and** the
     * filter is still priority-only. The second half is read from the system on every tick, so if he
     * turns Do Not Disturb off by hand mid-session the line stops saying it is on.
     */
    val quietOn: StateFlow<Boolean> = combine(
        settings.observeString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, null),
        now,
    ) { stored, _ -> stored != null && quietFilterOn() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** While quiet is on, what his own policy still lets through; null when it is not on. */
    val quietAllowed: StateFlow<QuietAllowances?> = quietOn
        .map { on -> if (on) runCatching { allowedThrough() }.getOrNull() else null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The task a session started from this screen is for; null when it was opened from the tab. */
    fun openFor(taskId: Long?) {
        openedFor.value = taskId
    }

    fun start(mode: String) = viewModelScope.launch {
        val planned = if (mode == FocusMode.POMODORO) readLong(SettingsRepository.FOCUS_POMODORO_MILLIS, FocusRun.DEFAULT_POMODORO_MILLIS) else null
        // The task the screen is showing, which is already the break's own task during a break and
        // is null for a task that no longer exists - see [build]. Not `openedFor`, which is whatever
        // the screen was asked for and can name a task that is gone.
        repository.start(ui.value?.taskId, mode, planned)
    }

    fun pause() = viewModelScope.launch { repository.pause() }

    fun resume() = viewModelScope.launch { repository.resume() }

    /**
     * "I heard the bell" while a round is open. In a break there is no session to acknowledge, and
     * the same button there means *skip the break*: the next round starts now, on the same task.
     */
    fun acknowledge() = viewModelScope.launch {
        // Before the first read there is nothing to acknowledge and nothing to skip.
        val state = ui.value?.state ?: return@launch
        if (state.session == null) start(FocusMode.POMODORO).join() else repository.acknowledge()
    }

    fun stop() = viewModelScope.launch { repository.stop() }

    /**
     * One way out of a forgotten session. [FocusFix.TypeTheEnd] opens the by-hand editor on the open
     * row, asking only when it ended; saving it closes the session at that time.
     */
    fun fix(fix: FocusFix) = viewModelScope.launch {
        when (fix) {
            FocusFix.StopNow -> repository.stop()
            FocusFix.Discard -> ui.value?.state?.session?.let { repository.discard(it.id) }
            FocusFix.TypeTheEnd -> typeTheEnd()
        }
    }

    // --- past sessions, and fixing them by hand ---

    /** The zone the past sessions are grouped and typed in: the clock's, which follows the phone. */
    val zone: ZoneId get() = clock.zone

    /** Closed sessions, newest first, each named by its task as it is now. */
    val past: StateFlow<List<PastSession>> = repository.observeClosed()
        .mapLatest { rows ->
            val named = HashMap<Long, TaskWithList?>()
            rows.map { row ->
                val task = row.taskId?.let { id -> named.getOrPut(id) { tasks.getTaskWithList(id) } }
                PastSession(
                    id = row.id,
                    startedAt = row.startedAt,
                    endedAt = row.endedAt ?: row.startedAt,
                    taskTitle = task?.task?.title,
                    listColorHex = task?.listColorHex,
                    pausedMillis = row.pausedMillis,
                    taskId = row.taskId,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val editing = MutableStateFlow<SessionDraft?>(null)

    /** The editor that is open, or null. */
    val editor: StateFlow<SessionDraft?> = editing

    private val taskQuery = MutableStateFlow("")

    /** Open tasks matching what is typed in the editor's task search; at most [MAX_TASK_CHOICES]. */
    val taskChoices: StateFlow<List<TaskChoice>> = taskQuery
        .flatMapLatest { query -> tasks.search(query) }
        .map { found -> found.take(MAX_TASK_CHOICES).map { TaskChoice(it.task.id, it.task.title, it.listName) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun searchTasks(query: String) {
        taskQuery.value = query
    }

    /** Opens the editor on a session that was never timed: the last half hour, to be typed over. */
    fun addByHand() {
        val now = clock.millis()
        openEditor(SessionDraft(id = null, startedAt = now - DEFAULT_ADDED_MILLIS, endedAt = now, taskId = null, taskTitle = null))
    }

    /** Opens the editor on a past session. */
    fun edit(id: Long) {
        val session = past.value.firstOrNull { it.id == id } ?: return
        openEditor(
            SessionDraft(
                id, session.startedAt, session.endedAt, session.taskId, session.taskTitle,
                pausedMillis = session.pausedMillis,
            ),
        )
    }

    private fun typeTheEnd() {
        val current = ui.value ?: return
        val session = current.state.session ?: return
        val endedAt = clock.millis()
        openEditor(
            SessionDraft(
                id = session.id, startedAt = session.startedAt, endedAt = endedAt,
                taskId = session.taskId, taskTitle = current.taskTitle, askingForEnd = true,
                // The pauses it already took, so the one field he is asked for cannot quietly
                // convert them into worked time - and **the pause still open folded in**, the same
                // two lines `FocusRepository.correct` uses. Without the fold this said "2 h" over a
                // record about to keep 2 h 10 m: the figure saved was right and the one he was shown
                // was short, which is how he learns not to trust the totals.
                pausedMillis = session.pausedAt
                    ?.let { session.pausedMillis + (endedAt - it).coerceAtLeast(0) }
                    ?: session.pausedMillis,
            ),
        )
    }

    private fun openEditor(draft: SessionDraft) {
        taskQuery.value = ""
        editing.value = draft
    }

    fun dismissEditor() {
        editing.value = null
    }

    /**
     * Writes what the editor was given and closes it. The editor refuses a bad span before it gets
     * here, and the repository refuses it again; either way no row is written.
     */
    fun saveEditor(startedAt: Long, endedAt: Long, taskId: Long?) = viewModelScope.launch {
        val draft = editing.value ?: return@launch
        val untouchedTimes = draft.id != null && !draft.askingForEnd &&
            startedAt == draft.startedAt && endedAt == draft.endedAt
        when {
            draft.id == null -> repository.addPast(taskId, startedAt, endedAt)
            // Only the task changed: `correct` would clear his pauses and the row would grow.
            untouchedTimes -> repository.setTask(draft.id, taskId)
            else -> repository.correct(draft.id, startedAt, endedAt, taskId)
        }
        // Closed whatever the answer: a row that has vanished leaves nothing to keep editing, and the
        // editor has already refused every span the repository would.
        editing.value = null
    }

    /**
     * Past sessions discarded a moment ago, still offered back - **the repository's** list, not one
     * of ours. Nothing about the offer belongs to this ViewModel: it is cleared when the Focus entry
     * is popped (Back out of a Focus opened from Today's chip or a task), and the row is already
     * deleted by then. The screen shows one snackbar for all of them and Undo returns every one.
     */
    val undoable: StateFlow<List<FocusSessionEntity>> = repository.undoable

    /** Removes a past session: the list and every total lose it at once, and it is offered back for a few seconds. */
    fun discard(id: Long) = viewModelScope.launch { repository.discardAndHold(id) }

    /**
     * Puts back every session discarded inside the window, exactly as it was. Not launched here: the
     * repository restores them in its own scope, because this one may be about to be cleared.
     */
    fun undoDiscards() = repository.undoDiscards()

    private suspend fun build(state: FocusState, opened: Long?): FocusUi {
        val session = state.session
        val wanted = session?.taskId ?: if (state.breakEndsAt != null) state.breakTaskId else opened
        val task = wanted?.let { tasks.getTaskWithList(it) }
        // A task that is gone is no task: the start face names nothing and a start writes no task.
        // The row's foreign key would refuse the id, and a screen opened for a task that was deleted
        // in the meantime (a widget, a notification, a back stack) is not worth a crash. A session
        // that is already running keeps its own id - the table sets it to null when its task goes.
        val taskId = wanted.takeIf { task != null || session != null }
        val stopwatch = session?.mode == FocusMode.STOPWATCH
        val taskPlan = task?.task?.durationMinutes?.takeIf { it > 0 }?.let { it * 60_000L }
        val roundsDone = state.roundsDone
        return FocusUi(
            state = state,
            taskId = taskId,
            taskTitle = task?.task?.title,
            listName = task?.listName,
            listColorHex = task?.listColorHex,
            priorMillis = if (stopwatch && taskId != null) repository.closedMillisForTask(taskId) else 0L,
            plannedMillis = if (stopwatch) taskPlan else session?.plannedMillis,
            roundsPerSet = readLong(SettingsRepository.FOCUS_ROUNDS_PER_SET, FocusRun.DEFAULT_ROUNDS_PER_SET.toLong()).toInt(),
            // After the last round of a set the count is back to zero and the break was the long one.
            breakMillis = if (roundsDone == 0) {
                readLong(SettingsRepository.FOCUS_LONG_BREAK_MILLIS, FocusRun.DEFAULT_LONG_BREAK_MILLIS)
            } else {
                readLong(SettingsRepository.FOCUS_SHORT_BREAK_MILLIS, FocusRun.DEFAULT_SHORT_BREAK_MILLIS)
            },
        )
    }

    private suspend fun readLong(key: String, default: Long): Long =
        settings.getString(key)?.toLongOrNull()?.takeIf { it > 0 } ?: default
}

private const val MAX_TASK_CHOICES = 6

/** A session added by hand starts out as the last half hour, which he types over. */
private const val DEFAULT_ADDED_MILLIS = 30 * 60_000L
