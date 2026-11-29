package cz.olda.tasks.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "lists",
    indices = [Index("groupId"), Index(value = ["googleListId"], unique = true)],
)
data class ListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** `#RRGGBB`. */
    val colorHex: String,
    val icon: String? = null,
    val groupId: Long? = null,
    val position: Int = 0,
    val isInbox: Boolean = false,
    /** Which Google task list this list is, once it has been to Google. Phase 4 writes it. */
    val googleListId: String? = null,
    /**
     * The last title the phone and Google agreed on for this list, or null when they never have.
     * It is how a rename on either side is told apart from a list this app has not seen before.
     */
    val syncShadow: String? = null,
    /** Soft delete, so the sync phase can tell a deleted list from one it has not seen. */
    val deletedAt: Long? = null,
    val updatedAt: Long = 0,
)
