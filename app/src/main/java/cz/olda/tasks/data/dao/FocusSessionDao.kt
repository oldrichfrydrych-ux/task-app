package cz.olda.tasks.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import cz.olda.tasks.data.entity.FocusSessionEntity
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
}
