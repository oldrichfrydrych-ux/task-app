package cz.olda.tasks.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import cz.olda.tasks.data.entity.GoalEntity

/**
 * The goals table's reads and its three writes.
 *
 * Every read filters `deletedAt IS NULL`, and both writes are guarded on it too and answer how
 * many rows they touched — the provider hands that count straight back to Do-day, which is how a
 * goal already deleted on this side comes back as "nothing happened" instead of as an error.
 *
 * An `abstract class` rather than an interface, the way every DAO here is: the JVM tests subclass
 * DAOs to serve queries without a database, and an interface leaves nothing to subclass.
 */
@Dao
abstract class GoalDao {

    @Query("SELECT * FROM goals WHERE deletedAt IS NULL ORDER BY id")
    abstract suspend fun allLive(): List<GoalEntity>

    @Query("SELECT * FROM goals WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun goal(id: Long): GoalEntity?

    @Insert
    abstract suspend fun insert(goal: GoalEntity): Long

    @Query(
        "UPDATE goals SET title = :title, lengthMinutes = :lengthMinutes, " +
            "timesPerPeriod = :timesPerPeriod, period = :period, updatedAt = :now " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    abstract suspend fun edit(
        id: Long,
        title: String,
        lengthMinutes: Int,
        timesPerPeriod: Int,
        period: String,
        now: Long,
    ): Int

    @Query("UPDATE goals SET deletedAt = :now, updatedAt = :now WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun markDeleted(id: Long, now: Long): Int
}
