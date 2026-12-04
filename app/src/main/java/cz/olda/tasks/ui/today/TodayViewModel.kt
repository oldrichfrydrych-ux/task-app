package cz.olda.tasks.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.DaySections
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWhen
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.day.DayLayout
import cz.olda.tasks.data.day.PlacedBlock
import cz.olda.tasks.data.day.busySpans
import cz.olda.tasks.data.day.dayWindow
import cz.olda.tasks.data.day.freeMinutes
import cz.olda.tasks.data.day.layOutDay
import cz.olda.tasks.data.day.timedTasks
import cz.olda.tasks.ui.components.TaskRowActions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

private data class Pick(val day: LocalDate, val madeOn: LocalDate)

/**
 * What the four flows outside the day's own data settle between them: the real date, the day being
 * shown, and the two remembered choices. A named type rather than a tuple, because `combine` of
 * four would otherwise have nowhere to put them.
 */
private data class Shown(
    val today: LocalDate,
    val day: LocalDate,
    val hideRepeats: Boolean,
    val dayShown: Boolean,
)

/** What the Today screen shows: one day, the week around it and the dots on that week. */
data class TodayState(
    val shownDay: LocalDate,
    /** Overdue and Tomorrow only exist on today, so the screen keys them off this. */
    val isToday: Boolean,
    val sections: DaySections,
    val dots: Map<LocalDate, List<String>>,
    /** The Monday of the week that holds [shownDay]. */
    val weekStart: LocalDate,
    /**
     * How many of the shown day's tasks are already done. They are not in [sections] - completing
     * a task takes it off the screen - so this is the only trace of them, and it is what makes
     * the glance line's "2 of 7 done" possible.
     */
    val doneCount: Int = 0,
    /**
     * How many minutes of the day's window nothing is booked in, or null before the first
     * emission.
     *
     * The window is the grid's — 08:00 to 20:00, stretched by anything outside it — and **not the
     * part of the day that is still to come**: this is the whole day's free time, morning
     * included, which is what makes it agree with the grid's dashed slots. Counted from every task
     * dated to the day, done and repeating included, since an hour spent this morning is gone
     * whether or not it is ticked.
     */
    val freeMinutes: Int? = null,
    /**
     * False only for the placeholder state before the database's first emission. Without it an
     * empty day and a not-yet-loaded one look the same, and "Nothing due today" flashes on start.
     */
    val isLoaded: Boolean = true,
    /**
     * Whether repeating tasks are out of the way. One choice, shared with Upcoming and remembered
     * by the phone: wanting repeats hidden is a mood, not a per-screen preference.
     */
    val hideRepeats: Boolean = false,
    /**
     * Whether the grid is showing rather than the list. Remembered by the phone, as [hideRepeats]
     * is, and across days: Today opens the way he left it.
     */
    val dayShown: Boolean = false,
    /** Where the day's blocks go, or null before the first emission. */
    val dayLayout: DayLayout? = null,
    /** Those blocks with the tasks to write on them, in time order. */
    val dayRows: List<DayBlockRow> = emptyList(),
)

/**
 * One block of the grid: where it goes, and what to write on it. The layout is pure and knows only
 * ids, so this is where it meets the task's title, list and colour again.
 */
data class DayBlockRow(val block: PlacedBlock, val task: TaskWithList)

/**
 * Owns which day Today shows. Unless the user has picked another day it follows the calendar:
 * a ticker reads the date from [clock] and fires again at the next local midnight, and every new
 * date re-collects the repository, which reads its own "today" only when a collection starts.
 */
class TodayViewModel(
    private val repository: TaskRepository,
    private val clock: Clock,
    private val settings: SettingsRepository,
) : ViewModel(), TaskRowActions {

    private val hideRepeats = settings.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false)

    private val dayShown = settings.observeBoolean(SettingsRepository.DAY_VIEW, default = false)

    /**
     * Null follows today. A pick remembers the date it was made on and only counts while that is
     * still today, so crossing midnight returns to today instead of stranding the user on a day
     * whose week may no longer hold today.
     */
    private val picked = MutableStateFlow<Pick?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TodayState> =
        combine(todayTicker(), picked, hideRepeats, dayShown) { today, pick, hide, day ->
            Shown(today, pick?.takeIf { it.madeOn == today }?.day ?: today, hide, day)
        }
        .flatMapLatest { (today, shown, hide, day) ->
            val weekStart = shown.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            combine(
                repository.observeDay(shown, hideRepeats = hide),
                // The dots are deliberately not filtered: a day is coloured by what is due on it,
                // not by what is currently on screen.
                repository.observeDots(weekStart, weekStart.plusDays(6)),
                repository.observeDoneCount(shown),
                // Free time and the grid are both the whole day, not what is on screen: a done
                // task keeps its block, and a hidden repeat keeps its time.
                repository.observeDayIncludingDone(shown),
            ) { sections, dots, doneCount, wholeDay ->
                // The grid's window, stretched by anything outside the working hours, so a 06:00
                // meeting is counted rather than ignored - and so the slots agree with the number.
                val tasks = wholeDay.map { it.task }
                val timed = tasks.timedTasks()
                val window = dayWindow(tasks.busySpans())
                val layout = layOutDay(timed, window)
                val byId = wholeDay.associateBy { it.task.id }
                TodayState(
                    shownDay = shown,
                    isToday = shown == today,
                    sections = sections,
                    dots = dots,
                    weekStart = weekStart,
                    doneCount = doneCount,
                    freeMinutes = freeMinutes(
                        tasks.busySpans(),
                        window.startMinute,
                        window.endMinute,
                    ),
                    hideRepeats = hide,
                    dayShown = day,
                    dayLayout = layout,
                    dayRows = layout.blocks.mapNotNull { block ->
                        byId[block.id]?.let { DayBlockRow(block, it) }
                    },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialState())

    /** Picking today itself goes back to following the calendar. */
    fun showDay(date: LocalDate) {
        val today = LocalDate.now(clock)
        picked.value = if (date == today) null else Pick(date, madeOn = today)
    }

    /** The way back from any picked day. */
    fun showToday() = showDay(LocalDate.now(clock))

    /** The chip. Written to the settings table, so Upcoming follows and the phone remembers it. */
    fun setHideRepeats(hide: Boolean) {
        viewModelScope.launch { settings.setBoolean(SettingsRepository.HIDE_REPEATS, hide) }
    }

    /** The List / Day switch. Written to settings, so the phone opens the way he left it. */
    fun setDayShown(shown: Boolean) {
        viewModelScope.launch { settings.setBoolean(SettingsRepository.DAY_VIEW, shown) }
    }

    /**
     * Moves a task to [minute] on the day being shown, returning what it replaced so the undo can
     * put it back. Suspending, because the snackbar must not be offered before the write landed.
     *
     * The day comes from the state rather than the caller: a block dropped in the grid lands on
     * the day the grid is showing, which is the whole of what a drop means here.
     *
     * The write runs in [viewModelScope], as `QuickAddViewModel.save` does and for the same
     * reason: dropping a block and immediately leaving the screen must not cut the write in half.
     */
    suspend fun reschedule(id: Long, minute: Int): TaskWhen? = viewModelScope.async {
        repository.reschedule(id, state.value.shownDay, minute)
    }.await()

    /** Sets how long a task takes, returning what it replaced. The lower-edge drag. */
    suspend fun resize(id: Long, durationMinutes: Int): TaskWhen? = viewModelScope.async {
        repository.resize(id, durationMinutes)
    }.await()

    /** The undo behind both. */
    override fun putBack(id: Long, previous: TaskWhen) {
        viewModelScope.launch { repository.putBack(id, previous) }
    }

    /** Completes the task. Screens call it through rememberCompletionUndo, never directly. */
    override fun complete(id: Long) {
        viewModelScope.launch { repository.setDone(id, true) }
    }

    /** Reverses [complete], subtasks included. */
    override fun undoCompletion(id: Long) {
        viewModelScope.launch { repository.undoCompletion(id) }
    }

    /** Emits the current date, then again at each following local midnight. */
    private fun todayTicker(): Flow<LocalDate> = flow {
        while (true) {
            val now = ZonedDateTime.now(clock)
            emit(now.toLocalDate())
            val midnight = now.toLocalDate().plusDays(1).atStartOfDay(clock.zone)
            delay(Duration.between(now, midnight).toMillis().coerceAtLeast(1))
        }
    }.distinctUntilChanged()

    private fun initialState(): TodayState {
        val today = LocalDate.now(clock)
        return TodayState(
            shownDay = today,
            isToday = true,
            sections = DaySections(emptyList(), emptyList(), emptyList(), emptyList()),
            dots = emptyMap(),
            weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
            isLoaded = false,
        )
    }

    /** Moves the task to another day, slipping a repeat rather than moving its series. */
    override suspend fun moveDay(id: Long, date: LocalDate): TaskWhen? =
        viewModelScope.async { repository.moveDay(id, date) }.await()

    /** The gesture's delete. Soft, and one tap from coming back - which is why it does not ask. */
    override fun delete(id: Long) {
        viewModelScope.launch { repository.softDelete(id) }
    }

    /** Reverses [delete]. */
    override fun restore(id: Long) {
        viewModelScope.launch { repository.restore(id) }
    }
}
