package cz.olda.tasks.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.stats.FocusRow
import kotlinx.coroutines.flow.Flow

/**
 * The focus_session table's reads and writes. An `abstract class`, like every DAO here, so the JVM
 * tests can subclass it.
 *
 * [observeBetween] and [observeForTask] return open rows too: a consumer that sums time must filter
 * on `endedAt != null`, because the running session is shown live and never folded into a total.
 */
@Dao
abstract class FocusSessionDao {

    /** The one open session, or null. */
    @Query("SELECT * FROM focus_session WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    abstract fun observeRunning(): Flow<FocusSessionEntity?>

    @Insert
    abstract suspend fun insert(session: FocusSessionEntity): Long

    @Update
    abstract suspend fun update(session: FocusSessionEntity)

    @Delete
    abstract suspend fun delete(session: FocusSessionEntity)

    /** Sessions that started in `[fromMillis, toMillis)`, oldest first. */
    @Query(
        "SELECT * FROM focus_session WHERE startedAt >= :fromMillis AND startedAt < :toMillis " +
            "ORDER BY startedAt",
    )
    abstract fun observeBetween(fromMillis: Long, toMillis: Long): Flow<List<FocusSessionEntity>>

    /**
     * The statistics screen's sessions: those that started in `[fromMillis, toMillis]` (inclusive,
     * like the completions query beside it), each with its task and that task's list **as they are
     * now**. Open rows come back too, with a null `endedAt`; `summarise` is where they are left out.
     *
     * Both joins are lenient, so a session whose task is gone (the foreign key nulls it) or whose
     * list is gone still counts in the total, with empty names. `listId` is the **list's** id, 0 when
     * there is no list row, so "has a list" is `listId != 0` whatever the list is called.
     */
    @Query(
        "SELECT focus_session.taskId AS taskId, COALESCE(tasks.title, '') AS taskTitle, " +
            "COALESCE(lists.id, 0) AS listId, COALESCE(lists.name, '') AS listName, " +
            "COALESCE(lists.colorHex, '') AS listColorHex, focus_session.startedAt AS startedAt, " +
            "focus_session.endedAt AS endedAt, focus_session.pausedMillis AS pausedMillis " +
            "FROM focus_session LEFT JOIN tasks ON tasks.id = focus_session.taskId " +
            "LEFT JOIN lists ON lists.id = tasks.listId " +
            "WHERE focus_session.startedAt BETWEEN :fromMillis AND :toMillis " +
            "ORDER BY focus_session.startedAt",
    )
    abstract fun observeFocusRows(fromMillis: Long, toMillis: Long): Flow<List<FocusRow>>

    /** The oldest session there is, or null before the first: where the Focus panel's "All" may start. */
    @Query("SELECT MIN(startedAt) FROM focus_session")
    abstract fun earliestStart(): Flow<Long?>

    @Query("SELECT * FROM focus_session WHERE taskId = :taskId ORDER BY startedAt DESC")
    abstract fun observeForTask(taskId: Long): Flow<List<FocusSessionEntity>>

    /** One row by id, or null; for the writes that change a row they did not just read. */
    @Query("SELECT * FROM focus_session WHERE id = :id")
    abstract suspend fun get(id: Long): FocusSessionEntity?

    /** Time already recorded for a task: closed sessions only, pauses left out. */
    @Query(
        "SELECT COALESCE(SUM(MAX(0, endedAt - startedAt - pausedMillis)), 0) FROM focus_session " +
            "WHERE taskId = :taskId AND endedAt IS NOT NULL",
    )
    abstract suspend fun closedMillisForTask(taskId: Long): Long

    @Query("SELECT COUNT(*) FROM focus_session WHERE endedAt IS NULL")
    abstract suspend fun countRunning(): Int

    /**
     * Whether [taskId] is still a row in `tasks`. A query about another table, and here rather than
     * in the task DAO, because the one thing that asks is `FocusRepository.restore`: a session whose
     * task was hard-deleted while its undo was being offered has to come back without the task,
     * since the foreign key would refuse the insert and he would lose a record of real work.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM tasks WHERE id = :taskId)")
    abstract suspend fun taskExists(taskId: Long): Boolean
}
