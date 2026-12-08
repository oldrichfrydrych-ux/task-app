package cz.olda.tasks.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.reminder.ReminderInput
import cz.olda.tasks.data.stats.CompletionRow
import cz.olda.tasks.data.stats.OpenRow
import kotlinx.coroutines.flow.Flow

/** One list's open-task count; the row type behind [TaskDao.observeOpenCounts]. */
data class ListOpenCount(val listId: Long, val openCount: Int)

/** One list colour that has an open task on [dueDate]; the row type behind [TaskDao.observeDots]. */
data class DayDot(val dueDate: Long, val colorHex: String)

/**
 * Every read query excludes soft-deleted rows (deletedAt IS NULL), with two deliberate exceptions:
 * [nextPosition] counts deleted siblings too, so a restored task never collides with a live one, and
 * [deletedAtOf] must see the stamp of a deleted row. Writes are guarded individually (see each one).
 * Day queries (overdue, a day, a range, dots), the list, search and count queries return open tasks
 * only; subtask and single-task queries also return done ones.
 */
@Dao
abstract class TaskDao {
    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 0 AND tasks.dueDate < :epochDay " +
            "ORDER BY tasks.dueDate, tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id",
    )
    abstract fun observeOverdue(epochDay: Long): Flow<List<TaskWithList>>

    /** Open tasks due from [fromDay] to [toDay] inclusive; timed ones first within a day. */
    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 0 AND tasks.dueDate BETWEEN :fromDay AND :toDay " +
            "ORDER BY tasks.dueDate, tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id",
    )
    abstract fun observeDueBetween(fromDay: Long, toDay: Long): Flow<List<TaskWithList>>

    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 0 AND tasks.dueDate > :epochDay " +
            "ORDER BY tasks.dueDate, tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id",
    )
    abstract fun observeDueAfter(epochDay: Long): Flow<List<TaskWithList>>

    /** Open top-level tasks of a list. */
    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 0 AND tasks.parentTaskId IS NULL AND tasks.listId = :listId " +
            "ORDER BY tasks.position, tasks.id",
    )
    abstract fun observeInList(listId: Long): Flow<List<TaskWithList>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL AND parentTaskId = :parentId ORDER BY position, id")
    abstract fun observeSubtasks(parentId: Long): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id AND deletedAt IS NULL")
    abstract fun observeTask(id: Long): Flow<TaskEntity?>

    @Query("SELECT * FROM tasks WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun getTask(id: Long): TaskEntity?

    /**
     * One task with the name of its list, read once. A reminder says which list a task is in, and
     * the notification has no screen to read that from.
     */
    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId WHERE tasks.id = :id AND tasks.deletedAt IS NULL",
    )
    abstract suspend fun getTaskWithList(id: Long): TaskWithList?

    @Query(
        "SELECT DISTINCT tasks.dueDate AS dueDate, lists.colorHex AS colorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 0 AND tasks.dueDate BETWEEN :fromDay AND :toDay " +
            "ORDER BY tasks.dueDate, lists.colorHex",
    )
    abstract fun observeDots(fromDay: Long, toDay: Long): Flow<List<DayDot>>

    /**
     * How many tasks due on [epochDay] are already done - the only query here that looks for done
     * tasks by day. Today's glance line reads "2 of 7 done", and the seven are the open rows on
     * screen plus these, so the day needs a number for what has left the screen.
     */
    @Query("SELECT COUNT(*) FROM tasks WHERE deletedAt IS NULL AND done = 1 AND dueDate = :epochDay")
    abstract fun observeDoneCount(epochDay: Long): Flow<Int>

    /**
     * Every completion between [fromMillis] and [toMillis], **inclusive at both ends**, for the
     * statistics screen.
     *
     * The second query here to look for done tasks, and the only one that counts by **when they
     * were completed**. [observeDoneCount] counts by **the day they were due**, which is why
     * Today's glance and the statistics screen give different numbers for the same day on purpose:
     * a task from last week ticked today is in one and not the other. Each screen says which it is.
     *
     * `LEFT JOIN`, and no filter on the list's own `deletedAt`: the name and colour are the list's
     * **as it is now**, so a rename or a recolour reaches the chart, and a completion whose list
     * has since been deleted keeps its name instead of dropping out of the total. The `COALESCE`
     * is insurance for a list row that is gone altogether — an empty name is how the summary knows
     * to leave it out of the by-list shares while still counting it as done.
     */
    @Query(
        "SELECT tasks.completedAt AS completedAt, tasks.dueDate AS dueDate, " +
            "tasks.listId AS listId, COALESCE(lists.name, '') AS listName, " +
            "COALESCE(lists.colorHex, '') AS listColorHex, " +
            "tasks.durationMinutes AS durationMinutes FROM tasks " +
            "LEFT JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 1 AND tasks.completedAt IS NOT NULL " +
            "AND tasks.completedAt BETWEEN :fromMillis AND :toMillis " +
            "ORDER BY tasks.completedAt",
    )
    abstract fun observeCompletions(fromMillis: Long, toMillis: Long): Flow<List<CompletionRow>>

    /**
     * Every open task, for the statistics screen's one panel that reads the present: what is
     * overdue, how old the oldest is, and what waits in the Inbox with no day.
     *
     * Subtasks are **not** excluded, unlike [observeOpenCounts], because this has to agree with
     * what Olda sees: [observeOverdue] does not exclude them either, so a dated subtask that is
     * late shows on Today and must be in this count too.
     */
    @Query(
        "SELECT dueDate, listId, durationMinutes FROM tasks " +
            "WHERE deletedAt IS NULL AND done = 0",
    )
    abstract fun observeOpenForStats(): Flow<List<OpenRow>>

    /** The oldest completion there is, or null before the first one; the "All" period starts here. */
    @Query("SELECT MIN(completedAt) FROM tasks WHERE deletedAt IS NULL AND done = 1")
    abstract fun earliestCompletion(): Flow<Long?>

    /** [pattern] is a LIKE pattern over already-normalised text, with backslash as the escape character. */
    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.done = 0 " +
            "AND (tasks.titleNormalised LIKE :pattern ESCAPE '\\' OR tasks.notesNormalised LIKE :pattern ESCAPE '\\') " +
            "ORDER BY tasks.id",
    )
    abstract fun search(pattern: String): Flow<List<TaskWithList>>

    @Query(
        "SELECT listId, COUNT(*) AS openCount FROM tasks " +
            "WHERE deletedAt IS NULL AND done = 0 AND parentTaskId IS NULL GROUP BY listId",
    )
    abstract fun observeOpenCounts(): Flow<List<ListOpenCount>>

    /** Next free position among the siblings that share list, heading and parent. */
    @Query(
        "SELECT COALESCE(MAX(position), -1) + 1 FROM tasks " +
            "WHERE listId = :listId AND headingId IS :headingId AND parentTaskId IS :parentTaskId",
    )
    abstract suspend fun nextPosition(listId: Long, headingId: Long?, parentTaskId: Long?): Int

    @Insert
    abstract suspend fun insert(task: TaskEntity): Long

    /**
     * Writes only the editable columns, and only to a live row: a stale snapshot can neither
     * revert done, completedAt, position or deletedAt nor edit a soft-deleted task.
     *
     * [clearAnchor] drops `seriesAnchor` in this same statement, which is what an edit that
     * moves a slipped repeat has to do. Two statements left the row, for as long as they took,
     * holding its old date with no anchor - and holding that as its final state if the process
     * died between them.
     */
    @Query(
        "UPDATE tasks SET title = :title, titleNormalised = :titleNormalised, notes = :notes, " +
            "notesNormalised = :notesNormalised, listId = :listId, headingId = :headingId, dueDate = :dueDate, " +
            "dueMinute = :dueMinute, priority = :priority, recurrence = :recurrence, " +
            "durationMinutes = :durationMinutes, " +
            "seriesAnchor = CASE WHEN :clearAnchor THEN NULL ELSE seriesAnchor END, " +
            "updatedAt = :now WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun updateEditable(
        id: Long,
        title: String,
        titleNormalised: String,
        notes: String,
        notesNormalised: String,
        listId: Long,
        headingId: Long?,
        dueDate: Long?,
        dueMinute: Int?,
        priority: Int,
        recurrence: String?,
        durationMinutes: Int?,
        clearAnchor: Boolean,
        now: Long,
    )

    /**
     * Puts every live subtask of [parentId] in the list and heading the parent now has. Only subtasks
     * that are somewhere else are touched, so an edit that leaves the place alone rewrites nothing.
     */
    @Query(
        "UPDATE tasks SET " +
            "listId = (SELECT p.listId FROM tasks p WHERE p.id = :parentId), " +
            "headingId = (SELECT p.headingId FROM tasks p WHERE p.id = :parentId), updatedAt = :now " +
            "WHERE parentTaskId = :parentId AND deletedAt IS NULL AND (" +
            "listId IS NOT (SELECT p.listId FROM tasks p WHERE p.id = :parentId) OR " +
            "headingId IS NOT (SELECT p.headingId FROM tasks p WHERE p.id = :parentId))",
    )
    abstract suspend fun followParent(parentId: Long, now: Long)

    /** [updateEditable], then the live subtasks follow the task: they always sit where their parent sits. */
    @Transaction
    open suspend fun updateEditableAndFollow(
        id: Long,
        title: String,
        titleNormalised: String,
        notes: String,
        notesNormalised: String,
        listId: Long,
        headingId: Long?,
        dueDate: Long?,
        dueMinute: Int?,
        priority: Int,
        recurrence: String?,
        durationMinutes: Int?,
        clearAnchor: Boolean,
        now: Long,
    ) {
        updateEditable(
            id, title, titleNormalised, notes, notesNormalised, listId, headingId,
            dueDate, dueMinute, priority, recurrence, durationMinutes, clearAnchor, now,
        )
        followParent(id, now)
    }

    /** A no-op when the task is already in the requested state, so completedAt keeps its first value. */
    @Query(
        "UPDATE tasks SET done = :done, completedAt = :completedAt, updatedAt = :now WHERE id = :id AND done != :done",
    )
    abstract suspend fun markDone(id: Long, done: Boolean, completedAt: Long?, now: Long)

    @Query("SELECT completedAt FROM tasks WHERE id = :id")
    abstract suspend fun completedAtOf(id: Long): Long?

    /** Reopens the task and the live subtasks completed with it (same completedAt stamp). */
    @Query(
        "UPDATE tasks SET done = 0, completedAt = NULL, updatedAt = :now " +
            "WHERE (id = :id OR parentTaskId = :id) AND done = 1 AND completedAt = :stamp AND deletedAt IS NULL",
    )
    abstract suspend fun reopenStamped(id: Long, stamp: Long, now: Long)

    /** Undoes a completion, cascade included. A fixed clock cannot tell a subtask completed earlier apart. */
    @Transaction
    open suspend fun undoCompletion(id: Long, now: Long) {
        val stamp = completedAtOf(id) ?: return
        reopenStamped(id, stamp, now)
    }

    /** Only live, still-open subtasks: ones already done keep their original completion time. */
    @Query(
        "UPDATE tasks SET done = 1, completedAt = :completedAt, updatedAt = :now " +
            "WHERE parentTaskId = :parentId AND done = 0 AND deletedAt IS NULL",
    )
    abstract suspend fun completeOpenSubtasks(parentId: Long, completedAt: Long, now: Long)

    @Query("SELECT deletedAt FROM tasks WHERE id = :id")
    abstract suspend fun deletedAtOf(id: Long): Long?

    /** Stamps the task and its live subtasks with one shared [stamp]. */
    @Query("UPDATE tasks SET deletedAt = :stamp, updatedAt = :stamp WHERE (id = :id OR parentTaskId = :id) AND deletedAt IS NULL")
    abstract suspend fun stampDeleted(id: Long, stamp: Long)

    /** Clears only rows carrying [stamp], so subtasks deleted on their own earlier stay deleted. */
    @Query("UPDATE tasks SET deletedAt = NULL, updatedAt = :now WHERE (id = :id OR parentTaskId = :id) AND deletedAt = :stamp")
    abstract suspend fun clearDeleted(id: Long, stamp: Long, now: Long)

    /**
     * Deleting a parent deletes its live subtasks with the same timestamp. That shared stamp is the only
     * link [restore] has: a subtask deleted on its own in the same millisecond as its parent would be
     * revived with it. A real clock makes that effectively impossible; Phase 4 revisits it for sync.
     */
    @Transaction
    open suspend fun softDelete(id: Long, now: Long) = stampDeleted(id, now)

    /**
     * Undoes [softDelete]: clears the task and every subtask carrying the same stamp.
     *
     * It deliberately **keeps** the Google identity. A soft-deleted row that still has a `googleId`
     * is one whose deletion has not been pushed yet — `TaskSync.pushDeletions` clears both the
     * moment it tells Google — so Google still has that task and forgetting it here would orphan it
     * there while the next push inserted a second copy. Once the deletion *has* been pushed there
     * is no id left to keep, and the push inserts the restored task afresh, which is right.
     *
     * The design doc describes this the other way round; it was written before `pushDeletions`
     * cleared the ids, and the whole-branch review caught the discrepancy.
     */
    @Transaction
    open suspend fun restore(id: Long, now: Long) {
        val stamp = deletedAtOf(id) ?: return
        clearDeleted(id, stamp, now)
    }

    /** The live subtasks of a task; [restore] clears each one's Google identity too. */
    @Query("SELECT id FROM tasks WHERE parentTaskId = :parentId AND deletedAt IS NULL")
    abstract suspend fun subtaskIdsOf(parentId: Long): List<Long>

    /**
     * Completing also completes open subtasks; reopening touches only the task itself.
     *
     * [completedAt] defaults to [now] and is passed separately only by the sync engine, which
     * knows when Google says the task was really ticked — a Monday tick arriving on Wednesday
     * must not be stamped Wednesday, or the statistics screen counts it on the wrong day. The
     * cascade gets the same stamp as its parent, which is what [undoCompletion] matches on.
     */
    @Transaction
    open suspend fun setDone(id: Long, done: Boolean, now: Long, completedAt: Long = now) {
        markDone(id, done, if (done) completedAt else null, now)
        if (done) completeOpenSubtasks(id, completedAt, now)
    }

    /**
     * The four columns the reminder planner needs, for every task that could still ring: open, not
     * deleted, and carrying a date. At this size that is a handful of rows, and Room re-runs it on
     * every write to `tasks`, which is what keeps the booked alarm in step with the data.
     */
    @Query(
        "SELECT id AS taskId, dueDate, dueMinute, snoozedUntil FROM tasks " +
            "WHERE deletedAt IS NULL AND done = 0 AND dueDate IS NOT NULL",
    )
    abstract fun observeReminderInputs(): Flow<List<ReminderInput>>

    /**
     * Moves a task's reminder without touching when the task is due. Its own query rather than a
     * column in [updateEditable], so editing a task cannot silently cancel a snooze.
     */
    @Query("UPDATE tasks SET snoozedUntil = :until, updatedAt = :now WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun setSnooze(id: Long, until: Long?, now: Long)

    /**
     * Moves a task's clock and nothing else — the Day view's drag.
     *
     * Its own query rather than going through [updateEditable], for two reasons: that one writes a
     * whole snapshot, so a drag would clobber a title edited elsewhere between the read and the
     * write, and it cascades list and heading to subtasks, which is not what a dropped block asked
     * for.
     */
    @Query(
        "UPDATE tasks SET dueDate = :dueDate, dueMinute = :dueMinute, updatedAt = :now " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun setTime(id: Long, dueDate: Long?, dueMinute: Int?, now: Long)

    /**
     * Puts a task's day, time and length back in **one** statement — the Day view's undo.
     *
     * One rather than a [setTime] and a [setDuration] in sequence: restoring is meant to return
     * the task to exactly where it was, and two statements can leave half of it behind if anything
     * interrupts them between the two.
     */
    @Query(
        "UPDATE tasks SET dueDate = :dueDate, dueMinute = :dueMinute, " +
            "durationMinutes = :durationMinutes, seriesAnchor = :seriesAnchor, updatedAt = :now " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun setWhen(
        id: Long,
        dueDate: Long?,
        dueMinute: Int?,
        durationMinutes: Int?,
        seriesAnchor: Long?,
        now: Long,
    )

    /**
     * Sets a task's day and its series anchor, leaving the hour and the length alone — the row
     * gesture's write, where [setTime] is the grid's.
     *
     * Both columns in one statement because they are one fact: this occurrence is here now, and
     * the series it belongs to is there. Written even when [seriesAnchor] is null, which is what a
     * task that does not repeat gets.
     */
    @Query(
        "UPDATE tasks SET dueDate = :dueDate, seriesAnchor = :seriesAnchor, updatedAt = :now " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun setDay(id: Long, dueDate: Long?, seriesAnchor: Long?, now: Long)

    /** Sets how long a task takes and nothing else — the Day view's lower-edge drag. */
    @Query(
        "UPDATE tasks SET durationMinutes = :durationMinutes, updatedAt = :now " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun setDuration(id: Long, durationMinutes: Int?, now: Long)

    /** Gives the new task every tag the old one carries. */
    @Query("INSERT INTO task_tags (taskId, tagId) SELECT :toId, tagId FROM task_tags WHERE taskId = :fromId")
    abstract suspend fun copyTags(fromId: Long, toId: Long)

    /**
     * The open occurrence that [completedTaskId]'s completion created, if it is still there.
     *
     * Phase 3 held this link in memory, because only the on-screen undo needed it. Phase 4 needs it
     * from the sync process too, so it is a column — and that closes two ways to end up with the
     * same repeating task twice: a completion replayed by the pull overlap finds its occurrence
     * already here, and an untick arriving from Google can find the occurrence to take back.
     */
    @Query(
        "SELECT id FROM tasks WHERE rolledFromTaskId = :completedTaskId AND done = 0 " +
            "AND deletedAt IS NULL LIMIT 1",
    )
    abstract suspend fun occurrenceRolledFrom(completedTaskId: Long): Long?

    /**
     * Records what this row and Google have agreed on.
     *
     * **It deliberately does not touch `updatedAt`**: agreeing with Google is not a change Olda
     * made, and a row that looked edited by its own sync would be pushed again on the next run.
     */
    @Query("UPDATE tasks SET googleId = :googleId, syncShadow = :shadow WHERE id = :id")
    abstract suspend fun setSyncState(id: Long, googleId: String?, shadow: String?)

    /**
     * The row that is this Google task, **soft-deleted ones included**.
     *
     * Deleted ones included on purpose: a deletion arriving from Google has to find the row it
     * refers to even when the phone deleted it first, or it would be mistaken for a task this app
     * has never seen and created afresh.
     */
    @Query("SELECT * FROM tasks WHERE googleId = :googleId LIMIT 1")
    abstract suspend fun withGoogleId(googleId: String): TaskEntity?

    /**
     * Every task on one day, **done ones included** — which every other day query filters out.
     *
     * The Day view draws a finished task quietly rather than erasing it, and the time it took is
     * still time that is gone: a day with its done work removed is not a picture of the day.
     */
    @Query(
        "SELECT tasks.*, lists.name AS listName, lists.colorHex AS listColorHex FROM tasks " +
            "JOIN lists ON lists.id = tasks.listId " +
            "WHERE tasks.deletedAt IS NULL AND tasks.dueDate = :epochDay " +
            "ORDER BY tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id",
    )
    abstract fun observeDayIncludingDone(epochDay: Long): Flow<List<TaskWithList>>

    /**
     * The latest local change to any task, so something can notice the table was written to.
     *
     * Room invalidates per table, so this re-emits on every write to `tasks` whatever the value
     * does — which is exactly what a sync trigger wants. The same shape Phase 3 used for
     * `observeReminderInputs`.
     */
    @Query("SELECT MAX(updatedAt) FROM tasks")
    abstract fun observeLastChange(): Flow<Long?>

    /**
     * Every live row of a list, done ones included, read once.
     *
     * Named `liveIn` and not `dirtyIn`: SQL cannot compare a row against its own JSON shadow, and
     * the phase's central decision does not belong in an untested SQL expression. The engine reads
     * these and filters in Kotlin, where [diff] is tested.
     */
    @Query("SELECT * FROM tasks WHERE listId = :listId AND deletedAt IS NULL ORDER BY position, id")
    abstract suspend fun liveIn(listId: Long): List<TaskEntity>

    /** Live rows deleted here that Google still has, so the deletion can be pushed. */
    @Query("SELECT * FROM tasks WHERE deletedAt IS NOT NULL AND googleId IS NOT NULL")
    abstract suspend fun deletedWithGoogleId(): List<TaskEntity>

    /**
     * Writes what Google won, and **nothing else**.
     *
     * `done` is absent on purpose: a completion goes through `TaskRepository.setDone`, the one door
     * every completion in this app uses, so a repeat ticked in Gmail creates its next occurrence
     * here. Priority, tags, the heading, the duration, the goal link, the repeat rule, the snooze
     * and the order are absent too, because Google has never heard of them.
     *
     * `seriesAnchor` is the one exception, and only in one direction: a gesture slips an
     * occurrence, an edit decides where the series is, and a date set in Gmail is an edit - so a
     * day that arrives different from the stored one takes the slip with it. A pull that leaves
     * the date alone leaves the slip alone. Google never sees the column either way.
     */
    @Query(
        "UPDATE tasks SET title = :title, titleNormalised = :titleNormalised, notes = :notes, " +
            "notesNormalised = :notesNormalised, listId = :listId, dueDate = :dueDate, " +
            "dueMinute = :dueMinute, parentTaskId = :parentTaskId, " +
            "seriesAnchor = CASE WHEN dueDate IS :dueDate THEN seriesAnchor ELSE NULL END, " +
            "updatedAt = :now " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun applyFromGoogle(
        id: Long,
        title: String,
        titleNormalised: String,
        notes: String,
        notesNormalised: String,
        listId: Long,
        dueDate: Long?,
        dueMinute: Int?,
        parentTaskId: Long?,
        now: Long,
    )

    /**
     * Moves a task to another list, which a drag in Gmail's panel can do.
     *
     * The heading is cleared, because a heading belongs to the list it was made in — the same thing
     * `ListDao.moveTasks` does when a list is deleted. List membership is not one of the five
     * synced fields, so this is its own write rather than part of [applyFromGoogle].
     */
    @Query("UPDATE tasks SET listId = :listId, headingId = NULL, updatedAt = :now WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun moveToList(id: Long, listId: Long, now: Long)

    /**
     * Forgets which Google task this row is, so the next push inserts it afresh.
     *
     * A soft delete here is a real delete in Google, so once that delete has been pushed the stored
     * id points at a task Google considers gone. Restoring therefore clears both, rather than
     * leaving a row whose every patch would fail.
     */
    @Query("UPDATE tasks SET googleId = NULL, syncShadow = NULL WHERE id = :id")
    abstract suspend fun clearSyncIdentity(id: Long)

    /**
     * The same for every task, for when Olda signs in to a different Google account: his tasks are
     * his whichever account he uses, but the record of what Google knows about them is not.
     */
    @Query("UPDATE tasks SET googleId = NULL, syncShadow = NULL")
    abstract suspend fun clearAllSyncState()

    /**
     * The same for one list's tasks, for when the Google task list they lived in has vanished:
     * deleting a Google task list deletes its tasks, so their ids point at nothing.
     */
    @Query("UPDATE tasks SET googleId = NULL, syncShadow = NULL WHERE listId = :listId")
    abstract suspend fun forgetSyncStateIn(listId: Long)

    /**
     * Removes a row outright, which nothing else in this app does - every other delete is a soft
     * one. It exists for undoing a completion that created the next occurrence of a repeat: from
     * Olda's point of view that row never existed, and a soft-deleted sibling would sit in the way
     * of [nextPosition], which counts deleted siblings on purpose. Guarded on `done = 0` so it can
     * only ever take the fresh occurrence, never a task with a history.
     */
    @Query("DELETE FROM tasks WHERE id = :id AND done = 0")
    abstract suspend fun deleteHard(id: Long)

    /**
     * [setDone] with done = true, and the next occurrence of a repeat in the same transaction, so a
     * crash between the two cannot leave Olda with neither a done task nor its successor. Returns
     * the new task's id, or 0 when the task was already gone.
     *
     * The successor is the task itself, copied: `copy` rather than a column list, so a column added
     * in a later phase travels with it by default instead of being silently dropped here. What it
     * deliberately does not inherit is everything that belongs to the occurrence that just ended -
     * its completion, its snooze, its Google id - and its subtasks, which stay with the task they
     * were written under.
     *
     * It **does** inherit its parent, so a repeat set on a subtask comes back as a subtask of the
     * same task. Clearing it would turn one tick into a task at the top of the list that Olda never
     * created; for a task that has no parent, which is almost all of them, this changes nothing.
     */
    @Transaction
    open suspend fun completeAndCreateNext(
        id: Long,
        nextDueDate: Long,
        now: Long,
        completedAt: Long = now,
    ): Long {
        val task = getTask(id) ?: return 0
        // Review Focus 1. Every sync re-reads the last minute on purpose, so a completion made in
        // Gmail arrives again on the next run. setDone is already a no-op on a task that is done,
        // but this insert is not, so without the guard the replay would add a second occurrence.
        if (occurrenceRolledFrom(id) != null) {
            setDone(id, true, now, completedAt)
            return 0
        }
        setDone(id, true, now, completedAt)
        val newId = insert(
            task.copy(
                id = 0,
                dueDate = nextDueDate,
                done = false,
                completedAt = null,
                snoozedUntil = null,
                googleId = null,
                syncShadow = null,
                // Its due date **is** a series date, worked out from the anchor rather than from
                // where a slip left the task it came from, so it is its own anchor and needs none.
                seriesAnchor = null,
                rolledFromTaskId = id,
                position = nextPosition(task.listId, task.headingId, task.parentTaskId),
                updatedAt = now,
            ),
        )
        copyTags(id, newId)
        return newId
    }
}
