package cz.olda.tasks.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import cz.olda.tasks.data.entity.ListEntity
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.toHex
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ListDao {
    @Query("SELECT * FROM lists WHERE deletedAt IS NULL ORDER BY isInbox DESC, position, id")
    abstract fun observeAll(): Flow<List<ListEntity>>

    @Query("SELECT id FROM lists WHERE isInbox = 1 AND deletedAt IS NULL LIMIT 1")
    abstract suspend fun inboxId(): Long

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM lists WHERE deletedAt IS NULL")
    abstract suspend fun nextPosition(): Int

    @Query("SELECT isInbox FROM lists WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun isInbox(id: Long): Boolean?

    @Insert
    abstract suspend fun insert(list: ListEntity): Long

    @Query("UPDATE lists SET name = :name, updatedAt = :now WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun rename(id: Long, name: String, now: Long)

    @Query("UPDATE lists SET colorHex = :colorHex, updatedAt = :now WHERE id = :id AND deletedAt IS NULL")
    abstract suspend fun recolour(id: Long, colorHex: String, now: Long)

    /** Inbox never joins a group, so the guard is in the statement itself. */
    @Query("UPDATE lists SET groupId = :groupId, updatedAt = :now WHERE id = :id AND isInbox = 0 AND deletedAt IS NULL")
    abstract suspend fun setGroup(id: Long, groupId: Long?, now: Long)

    /** Moves, never cascades: live tasks only; trashed ones are left alone. */
    @Query("UPDATE tasks SET listId = :toListId, headingId = NULL WHERE listId = :fromListId AND deletedAt IS NULL")
    abstract suspend fun moveTasks(fromListId: Long, toListId: Long)

    @Query("DELETE FROM headings WHERE listId = :listId")
    abstract suspend fun deleteHeadingsOf(listId: Long)

    /** Soft delete: the row stays so the sync phase can see the deletion. */
    @Query("UPDATE lists SET deletedAt = :now, updatedAt = :now WHERE id = :id AND isInbox = 0 AND deletedAt IS NULL")
    abstract suspend fun markDeleted(id: Long, now: Long)

    // Phase 4. Sync reads lists once per run rather than collecting a flow, and needs to see the
    // soft-deleted ones so it can tell Google about a deletion.

    /** The latest change to any list; re-emits on every write to the table. See `TaskDao`'s. */
    @Query("SELECT MAX(updatedAt) FROM lists")
    abstract fun observeLastChange(): Flow<Long?>

    /** Every live list, in the order [observeAll] gives, read once. */
    @Query("SELECT * FROM lists WHERE deletedAt IS NULL ORDER BY isInbox DESC, position, id")
    abstract suspend fun allLive(): List<ListEntity>

    /** Lists deleted here that Google still has, so the deletion can be pushed and then forgotten. */
    @Query("SELECT * FROM lists WHERE deletedAt IS NOT NULL AND googleListId IS NOT NULL")
    abstract suspend fun deletedWithGoogleId(): List<ListEntity>

    @Query("SELECT * FROM lists WHERE googleListId = :googleListId AND deletedAt IS NULL LIMIT 1")
    abstract suspend fun withGoogleListId(googleListId: String): ListEntity?

    /**
     * Whether any row claims this Google list, **soft-deleted ones included**.
     *
     * A list Olda has just deleted still carries its `googleListId` until the deletion has been
     * pushed. Without this, the same run would see that Google list as one it has never heard of
     * and create the list again, locally, under the name he had just deleted.
     */
    @Query("SELECT COUNT(*) > 0 FROM lists WHERE googleListId = :googleListId")
    abstract suspend fun anyClaims(googleListId: String): Boolean

    @Query("SELECT * FROM lists WHERE id = :id")
    abstract suspend fun getList(id: Long): ListEntity?

    /**
     * Records what this list and Google have agreed on. Leaves `updatedAt` alone: agreeing with
     * Google is not a change Olda made, and a row that looked edited would be pushed again.
     */
    @Query("UPDATE lists SET googleListId = :googleListId, syncShadow = :shadow WHERE id = :id")
    abstract suspend fun setSyncState(id: Long, googleListId: String?, shadow: String?)

    /** Every list forgets Google, for a sign-in to a different account. See `TaskDao`'s. */
    @Query("UPDATE lists SET googleListId = NULL, syncShadow = NULL")
    abstract suspend fun clearAllSyncState()

    /** A null [colorHex] takes the next preset, chosen by position; a non-null one is stored as given. */
    @Transaction
    open suspend fun create(name: String, colorHex: String?, groupId: Long?, now: Long): Long {
        val position = nextPosition()
        val colour = colorHex ?: ListPalette[position % ListPalette.size].light.toHex()
        return insert(ListEntity(name = name, colorHex = colour, groupId = groupId, position = position, updatedAt = now))
    }

    @Transaction
    open suspend fun deleteAndMoveTasksToInbox(id: Long, now: Long) {
        if (isInbox(id) != false) return
        moveTasks(id, inboxId())
        deleteHeadingsOf(id)
        markDeleted(id, now)
    }
}
