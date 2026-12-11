package cz.olda.tasks.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One sitting of focused time, from Start to Stop.
 *
 * **`endedAt == null` means the session is running** (or paused, when [pausedAt] is set). There is
 * no separate "running" flag to drift out of step with it; at most one row is open at a time, which
 * the repository enforces because SQLite cannot express "only one null" as a constraint.
 *
 * The task link is `ON DELETE SET NULL`: a hard delete of a task must not destroy measured time, so
 * the session keeps its minutes and loses its name.
 *
 * [plannedMillis] is stored per row and not read from a setting, because the setting may change
 * between sittings and a row that knows its own intended length stays exact. It is the round's
 * length for a Pomodoro and null for a stopwatch (whose plan is the task's own duration).
 */
@Entity(
    tableName = "focus_session",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("startedAt"), Index("taskId"), Index("endedAt")],
)
data class FocusSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The task being focused on; null for a session started on its own. */
    val taskId: Long?,
    /** Epoch millis. */
    val startedAt: Long,
    /** Epoch millis; null while the session is running. */
    val endedAt: Long?,
    /** Epoch millis of the open pause; null when not paused. */
    val pausedAt: Long?,
    /** Paused time already accumulated by pauses that have ended. */
    val pausedMillis: Long = 0,
    /** A [FocusMode] name. */
    val mode: String,
    val plannedMillis: Long?,
)

/**
 * The two ways to focus, as text and not an enum — the way `GoalEntity.period` is — so one spelling
 * is what is stored, what travels and what the code compares against.
 */
object FocusMode {
    const val POMODORO = "POMODORO"
    const val STOPWATCH = "STOPWATCH"
}
