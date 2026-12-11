package cz.olda.tasks.data

import cz.olda.tasks.data.dao.TaskDao
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.recurrence.nextOccurrence
import cz.olda.tasks.data.reminder.Ring
import cz.olda.tasks.data.reminder.nextRing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate

/**
 * The sections of one day; [overdue] and [tomorrow] are empty unless the day is today.
 *
 * [hiddenRepeats] holds the repeating tasks taken out of [timed] and [anytime] when repeats are
 * hidden. They are moved aside rather than dropped, so the folded row can count them and a tap can
 * show them without a second read — and so nothing can disappear silently, which is what
 * docs/design.md asks for.
 */
data class DaySections(
    val overdue: List<TaskWithList>,
    val timed: List<TaskWithList>,
    val anytime: List<TaskWithList>,
    val tomorrow: List<TaskWithList>,
    val hiddenRepeats: List<TaskWithList> = emptyList(),
)

/**
 * When a task was, before something moved it. What [TaskRepository.reschedule] and
 * [TaskRepository.resize] hand back and [TaskRepository.putBack] takes, which is how the Day
 * view's undo returns a block to where it was.
 */
/**
 * When a task is, as the undo behind a gesture needs it back: its day, its hour, its length, and
 * — for a repeat that has been slipped — where its series was. All four together, because a move
 * that put one of them back and not the others would be an undo that undid most of it.
 */
data class TaskWhen(
    val dueDate: LocalDate?,
    val dueMinute: Int?,
    val durationMinutes: Int?,
    val seriesAnchor: LocalDate?,
)

data class UpcomingDay(
    val date: LocalDate,
    val tasks: List<TaskWithList>,
    val hiddenRepeats: List<TaskWithList> = emptyList(),
)

class TaskRepository(
    private val taskDao: TaskDao,
    private val clock: Clock,
    private val focus: FocusRepository? = null,
) {
    private fun today(): LocalDate = LocalDate.now(clock)

    private fun now(): Long = clock.millis()

    /**
     * "Today" is read when the flow is collected, not when it is created.
     *
     * With [hideRepeats], a task that repeats leaves [DaySections.timed] and
     * [DaySections.anytime] for [DaySections.hiddenRepeats], keeping the order it had.
     * [DaySections.overdue] is never filtered — something already missed is exactly what hiding
     * must not swallow — and neither is [DaySections.tomorrow], which is one line standing for a
     * whole day and would otherwise disagree with that day when it is opened.
     */
    fun observeDay(day: LocalDate, hideRepeats: Boolean = false): Flow<DaySections> = flow {
        val today = today()
        val isToday = day == today
        val overdue = if (isToday) taskDao.observeOverdue(today.toEpochDay()) else flowOf(emptyList())
        val tomorrow = if (isToday) {
            taskDao.observeDueBetween(today.toEpochDay() + 1, today.toEpochDay() + 1)
        } else {
            flowOf(emptyList())
        }
        val onDay = taskDao.observeDueBetween(day.toEpochDay(), day.toEpochDay())
        emitAll(
            combine(overdue, onDay, tomorrow) { o, d, t ->
                val shown = if (hideRepeats) d.filter { it.task.recurrence == null } else d
                DaySections(
                    overdue = o,
                    timed = shown.filter { it.task.dueMinute != null },
                    anytime = shown.filter { it.task.dueMinute == null },
                    tomorrow = t,
                    hiddenRepeats = if (hideRepeats) d.filter { it.task.recurrence != null } else emptyList(),
                )
            },
        )
    }

    /**
     * Open tasks due after today, grouped by day, earliest first. With [hideRepeats] each day's
     * repeating tasks move to [UpcomingDay.hiddenRepeats], so every day gets its own folded row and
     * a day of nothing but repeats still appears.
     */
    fun observeUpcoming(hideRepeats: Boolean = false): Flow<List<UpcomingDay>> = flow {
        emitAll(
            taskDao.observeDueAfter(today().toEpochDay()).map { rows ->
                rows.groupBy { it.task.dueDate!! }
                    .map { (epochDay, tasks) ->
                        UpcomingDay(
                            date = LocalDate.ofEpochDay(epochDay),
                            tasks = if (hideRepeats) tasks.filter { it.task.recurrence == null } else tasks,
                            hiddenRepeats = if (hideRepeats) {
                                tasks.filter { it.task.recurrence != null }
                            } else {
                                emptyList()
                            },
                        )
                    }
            },
        )
    }

    /**
     * Open top-level tasks only. Day views, dots and search also include subtasks, so a subtask can
     * show on Today without appearing here.
     */
    fun observeInList(listId: Long): Flow<List<TaskWithList>> = taskDao.observeInList(listId)

    fun observeSubtasks(parentId: Long): Flow<List<TaskEntity>> = taskDao.observeSubtasks(parentId)

    fun observeTask(id: Long): Flow<TaskEntity?> = taskDao.observeTask(id)

    /** One read of a live task, without opening a flow: for code that needs the current row once. */
    suspend fun getTask(id: Long): TaskEntity? = taskDao.getTask(id)

    /** The same, with the name of the task's list, which a reminder has to say and cannot look up. */
    suspend fun getTaskWithList(id: Long): TaskWithList? = taskDao.getTaskWithList(id)

    /** The distinct list colours with an open task (subtasks included) on each day in [from]..[to] inclusive. */
    fun observeDots(from: LocalDate, to: LocalDate): Flow<Map<LocalDate, List<String>>> =
        taskDao.observeDots(from.toEpochDay(), to.toEpochDay()).map { rows ->
            rows.groupBy({ LocalDate.ofEpochDay(it.dueDate) }, { it.colorHex })
        }

    /** How many of [day]'s tasks are already done; the open ones come from [observeDay]. */
    fun observeDoneCount(day: LocalDate): Flow<Int> = taskDao.observeDoneCount(day.toEpochDay())

    /**
     * Everything dated to [day], **done and repeating included**, which is what free time has to
     * be counted from: an hour spent this morning is gone whether or not the task is ticked, and
     * flipping the repeats chip must not make the day look emptier than it is.
     */
    fun observeDayIncludingDone(day: LocalDate): Flow<List<TaskWithList>> =
        taskDao.observeDayIncludingDone(day.toEpochDay())

    /**
     * The one ring to book: the earliest moment a reminder is due, with every task that shares it.
     *
     * Room re-runs the query behind this on every write to `tasks`, so adding a task, moving its
     * date, snoozing it, completing it or deleting it all re-emit here, and whatever books the
     * alarm never has to be told. "Now" is read at each emission, and a ring whose minute has
     * already passed is left out, which is what makes re-booking idempotent — see
     * [cz.olda.tasks.data.reminder.nextRing].
     */
    fun observeNextReminder(): Flow<Ring?> = taskDao.observeReminderInputs()
        .map { nextRing(it, clock.millis(), clock.zone) }
        // Room invalidates per table, so editing a title re-runs the query above — but if the ring
        // has not moved there is nothing to re-book. That is not only tidiness: Android allows an
        // app only a handful of allow-while-idle alarms an hour before it starts deferring them
        // into a window, and spending that allowance on keystrokes is how a reminder ends up late.
        .distinctUntilChanged()

    /**
     * Moves this task's reminder to [untilMillis], or clears the snooze when it is null. It never
     * touches the task's own due date or time: snooze moves the ring, and the task stays due when
     * it was due and goes overdue normally.
     */
    suspend fun snooze(id: Long, untilMillis: Long?) = taskDao.setSnooze(id, untilMillis, now())

    /**
     * Moves a task to [date] at [minute], returning when it was — or null if it is gone or
     * deleted, in which case nothing is written.
     *
     * The Day view's drop. Only the clock columns change: a dropped block must not disturb the
     * title, the length, the list or the subtasks.
     */
    suspend fun reschedule(id: Long, date: LocalDate, minute: Int): TaskWhen? {
        val previous = whenOf(id) ?: return null
        taskDao.setTime(id, date.toEpochDay(), minute, now())
        return previous
    }

    /**
     * Moves a task to [date] **keeping the hour**, returning when it was — or null if it is gone
     * or deleted, in which case nothing is written.
     *
     * The gesture's write, beside [reschedule]'s. Two functions rather than one with a nullable
     * minute, because the two mean different things: the grid's drop always knows an hour, and a
     * swipe never does. *Přeplánovat* moves the day; the hour is Olda's.
     *
     * **A repeat slips rather than moving.** The first slip records where the series was in
     * `seriesAnchor`, which is what [setDone] then counts the next occurrence from, so a Monday
     * chore pushed to Tuesday is a Tuesday chore this once and a Monday chore next week. A later
     * slip of the same occurrence leaves the anchor alone — it is where the series was, not where
     * the last thumb left it.
     */
    suspend fun moveDay(id: Long, date: LocalDate): TaskWhen? {
        val task = taskDao.getTask(id) ?: return null
        val previous = whenOf(task)
        val anchor = if (task.recurrence != null) task.seriesAnchor ?: task.dueDate else null
        taskDao.setDay(id, date.toEpochDay(), anchor, now())
        return previous
    }

    /** Sets how long a task takes, returning when it was. The Day view's lower-edge drag. */
    suspend fun resize(id: Long, durationMinutes: Int): TaskWhen? {
        val previous = whenOf(id) ?: return null
        taskDao.setDuration(id, durationMinutes, now())
        return previous
    }

    /**
     * Puts a task's day, time, length and series back to [previous]. The undo behind all three
     * of the writes above — including the anchor, so undoing a slip leaves nothing behind for the
     * next completion to count from.
     */
    suspend fun putBack(id: Long, previous: TaskWhen) = taskDao.setWhen(
        id = id,
        dueDate = previous.dueDate?.toEpochDay(),
        dueMinute = previous.dueMinute,
        durationMinutes = previous.durationMinutes,
        seriesAnchor = previous.seriesAnchor?.toEpochDay(),
        now = now(),
    )

    private suspend fun whenOf(id: Long): TaskWhen? = taskDao.getTask(id)?.let(::whenOf)

    private fun whenOf(task: TaskEntity) = TaskWhen(
        dueDate = task.dueDate?.let(LocalDate::ofEpochDay),
        dueMinute = task.dueMinute,
        durationMinutes = task.durationMinutes,
        seriesAnchor = task.seriesAnchor?.let(LocalDate::ofEpochDay),
    )

    /** Matches title or notes, ignoring case and diacritics; [query] is treated as plain text. */
    fun search(query: String): Flow<List<TaskWithList>> {
        val needle = normalise(query).trim()
        if (needle.isEmpty()) return flowOf(emptyList())
        val escaped = needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return taskDao.search("%$escaped%")
    }

    /**
     * Open top-level tasks per list. Lists with no open tasks are absent from the map, so callers
     * must default to 0. Subtasks are not counted, matching what [observeInList] shows.
     */
    fun observeOpenCounts(): Flow<Map<Long, Int>> =
        taskDao.observeOpenCounts().map { rows -> rows.associate { it.listId to it.openCount } }

    /** Appends after the last sibling in the same list, heading and parent. */
    suspend fun add(
        title: String,
        listId: Long,
        dueDate: LocalDate?,
        dueMinute: Int?,
        priority: Int,
        parentTaskId: Long? = null,
        headingId: Long? = null,
        recurrence: String? = null,
        durationMinutes: Int? = null,
        notes: String = "",
        /**
         * The day a captured line mentioned, which only the shared Inbox sends. See
         * `TaskEntity.wishedForDate`: a wish, and nothing in this app acts on it.
         */
        wishedForDate: LocalDate? = null,
        wishedForMinute: Int? = null,
    ): Long = taskDao.insert(
        TaskEntity(
            title = title,
            titleNormalised = normalise(title),
            notes = notes,
            // Normalised the way the title is, so search finds a task by its note too.
            notesNormalised = normalise(notes),
            listId = listId,
            headingId = headingId,
            parentTaskId = parentTaskId,
            dueDate = dueDate?.toEpochDay(),
            dueMinute = dueMinute,
            priority = priority,
            recurrence = recurrence,
            durationMinutes = durationMinutes,
            wishedForDate = wishedForDate?.toEpochDay(),
            wishedForMinute = wishedForMinute,
            position = taskDao.nextPosition(listId, headingId, parentTaskId),
            updatedAt = now(),
        ),
    )

    /**
     * Writes only the editable columns of a live task; a stale or deleted snapshot changes nothing else.
     * A parent's live subtasks follow it to its list and heading.
     */
    suspend fun update(task: TaskEntity) {
        // An edit decides where the series is; a gesture only slips one occurrence off it. So
        // changing the date here throws away what a slip remembered - and nothing else does,
        // because renaming a task Olda pushed to tomorrow says nothing about its rhythm.
        val stored = taskDao.getTask(task.id)
        val slipped = stored != null && stored.seriesAnchor != null && stored.dueDate != task.dueDate
        updateEditable(task, clearAnchor = slipped)
    }

    private suspend fun updateEditable(task: TaskEntity, clearAnchor: Boolean) = taskDao.updateEditableAndFollow(
        id = task.id,
        title = task.title,
        titleNormalised = normalise(task.title),
        notes = task.notes,
        notesNormalised = normalise(task.notes),
        listId = task.listId,
        headingId = task.headingId,
        dueDate = task.dueDate,
        dueMinute = task.dueMinute,
        priority = task.priority,
        recurrence = task.recurrence,
        durationMinutes = task.durationMinutes,
        clearAnchor = clearAnchor,
        now = now(),
    )

    /**
     * Completing also completes open subtasks; reopening touches only the task itself.
     *
     * **A repeating task creates its next occurrence here**, which is why every screen and the
     * notification's Done button get that behaviour without knowing about it: this is the one door
     * every completion in the app goes through. Returns the new occurrence's id, or null when
     * nothing was created — the task does not repeat, it is being reopened, or its rule cannot be
     * read, in which case it is completed like any other task rather than landing on a guessed day.
     *
     * [completedAt] is for the one caller that knows better than the clock: the sync engine, which
     * has the moment Google says the task was really ticked. Everything else leaves it null and is
     * stamped now. It changes only the completion stamp, never `updatedAt` — from the phone's point
     * of view the row did just change, whenever the tick happened.
     */
    suspend fun setDone(id: Long, done: Boolean, completedAt: Long? = null): Long? {
        if (!done) {
            // Unticking takes back the occurrence the tick created. Task detail has no undo
            // snackbar, so without this one tap and one change of mind leave two open copies of
            // the same task, both still repeating.
            dropRolledOccurrence(id)
            taskDao.setDone(id, false, now())
            return null
        }
        stopFocusFor(id)
        val task = taskDao.getTask(id) ?: return null
        // Counted from where the series is, which is the due date until a gesture has slipped
        // this occurrence off it. That is the whole difference between a slip and a move.
        val anchor = task.seriesAnchor ?: task.dueDate
        val next = task.recurrence
            ?.let { nextOccurrence(it, anchor?.let(LocalDate::ofEpochDay), today()) }
        val now = now()
        val stamp = completedAt ?: now
        if (next == null) {
            taskDao.setDone(id, true, now, stamp)
            return null
        }
        return taskDao.completeAndCreateNext(id, next.toEpochDay(), now, stamp).takeIf { it != 0L }
    }

    /**
     * Ending a task ends the focus session on it, and on any subtask completed with it: a timer
     * left running on a finished task is time that belongs to nothing. [setDone] is the one door
     * every completion goes through, so this is the only call site.
     */
    private suspend fun stopFocusFor(id: Long) {
        val focus = focus ?: return
        focus.stopFor(id)
        taskDao.observeSubtasks(id).first().forEach { focus.stopFor(it.id) }
    }

    /**
     * Undo for [setDone] with done = true: reopens the task and the subtasks completed with it (same
     * completedAt stamp), so a cascade completion is reversed in full. [setDone] with false still
     * reopens only the task itself.
     *
     * When that completion created the next occurrence of a repeat, this removes it outright: it
     * was never a task Olda saw, so leaving it behind would turn one undone tick into two tasks.
     */
    suspend fun undoCompletion(id: Long) {
        dropRolledOccurrence(id)
        taskDao.undoCompletion(id, now())
    }

    /**
     * Removes the occurrence [id]'s completion created, if it is still open.
     *
     * A hard delete, and guarded on `done = 0` in the DAO: from Olda's point of view that row never
     * existed, and a soft-deleted sibling would sit in the way of `nextPosition`.
     *
     * **Found through `tasks.rolledFromTaskId` and not a field in memory.** Phase 3 held the link
     * on this object, because the only thing that needed it was the undo snackbar on screen. Phase
     * 4's sync runs in another process, so an untick arriving from Gmail would have found nothing
     * and left two open copies of the same repeating task — and a tick, the app being killed, and
     * an untick on screen had the same bug.
     */
    private suspend fun dropRolledOccurrence(id: Long) {
        val created = taskDao.occurrenceRolledFrom(id) ?: return
        if (taskDao.getTask(created)?.googleId == null) {
            // Never been to Google, so nobody else knows it existed: remove it outright.
            taskDao.deleteHard(created)
            return
        }
        // It **has** been to Google, which a tick from Gmail arranges inside a single sync run: the
        // pull rolls the repeat and the push sends the new occurrence up. A hard delete here would
        // leave that task in Google with nothing pointing at it, and the very next pull would bring
        // it back as a task Olda never created — two open copies of the same repeat. A soft delete
        // instead, so the push pass tells Google about it.
        taskDao.softDelete(created, now())
    }

    /** Also deletes the live subtasks; [restore] brings back exactly those. */
    suspend fun softDelete(id: Long) = taskDao.softDelete(id, now())

    suspend fun restore(id: Long) = taskDao.restore(id, now())
}
