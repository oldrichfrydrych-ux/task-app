package cz.olda.tasks.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cz.olda.tasks.data.entity.SettingEntity
import kotlinx.coroutines.flow.Flow

/**
 * The settings table's two queries and its one write.
 *
 * An `abstract class` and not an `interface`, exactly like [TaskDao]: the JVM tests in
 * `app/src/test/` subclass a DAO to serve queries without a database (`FakeTaskDao`), and an
 * interface leaves nothing to subclass once Room's generated implementation is out of reach.
 *
 * `key` is quoted because it reads as a keyword in some SQL dialects; Room quotes it the same way
 * in the table it generates.
 */
@Dao
abstract class SettingDao {
    /** Emits the stored text, or null while the key has never been written. */
    @Query("SELECT value FROM settings WHERE `key` = :key")
    abstract fun observe(key: String): Flow<String?>

    @Query("SELECT value FROM settings WHERE `key` = :key")
    abstract suspend fun get(key: String): String?

    /** Writing a key that already exists replaces it: a setting has one value, not a history. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(setting: SettingEntity)

    /**
     * Deletes the key, so the next read gets its caller's default rather than a blank value.
     *
     * Phase 4's account reset drops every high-water mark this way: an absent mark means "read the
     * whole list next time", which is what a fresh account needs, while a mark holding an empty
     * string would be a value the engine then had to interpret.
     */
    @Query("DELETE FROM settings WHERE `key` = :key")
    abstract suspend fun remove(key: String)

    /**
     * Removes every key starting with [prefix]. One caller: dropping every list's high-water mark
     * when Olda signs in to a different Google account, where the marks belong to the old one.
     */
    @Query("DELETE FROM settings WHERE `key` LIKE :prefix || '%'")
    abstract suspend fun removeByPrefix(prefix: String)

    /**
     * Every key starting with [prefix], in one read.
     *
     * The theme is sixteen keys, and the app reads them before it draws its first frame: sixteen
     * round trips would be sixteen chances to be slow at exactly the wrong moment.
     */
    @Query("SELECT * FROM settings WHERE `key` LIKE :prefix || '%'")
    abstract fun observeByPrefix(prefix: String): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings WHERE `key` LIKE :prefix || '%'")
    abstract suspend fun getByPrefix(prefix: String): List<SettingEntity>
}
