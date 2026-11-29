package cz.olda.tasks.data

import cz.olda.tasks.data.dao.SettingDao
import cz.olda.tasks.data.entity.SettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The handful of choices the app remembers between runs.
 *
 * Kept in the database rather than in Android's own preferences: `data/` must stay free of
 * Android-only APIs for Phase 8, and a setting that arrives as a `Flow` drops straight into the flows the
 * screens already build, so flipping a switch re-queries the day with no extra plumbing.
 *
 * Values are stored as text. Anything that cannot be read as a boolean — a value a later phase
 * wrote in another shape, or a half-finished write — reads as the caller's default rather than
 * throwing on a screen that was only asking whether a switch is on.
 */
class SettingsRepository(private val settingDao: SettingDao) {

    fun observeBoolean(key: String, default: Boolean): Flow<Boolean> =
        settingDao.observe(key).map { it?.toBooleanStrictOrNull() ?: default }

    suspend fun setBoolean(key: String, value: Boolean) =
        settingDao.put(SettingEntity(key, value.toString()))

    /** The stored text, or [default] while the key has never been written. */
    fun observeString(key: String, default: String?): Flow<String?> =
        settingDao.observe(key).map { it ?: default }

    /** One read, without opening a flow: for the sync engine, which is not a screen. */
    suspend fun getString(key: String): String? = settingDao.get(key)

    /**
     * Writes [value], or **removes the setting** when it is null.
     *
     * Removing matters: Task 13's account reset drops every high-water mark rather than blanking
     * each one, and a mark that reads as absent is what makes the next sync a full read of that
     * list — which is exactly right after switching accounts.
     */
    suspend fun setString(key: String, value: String?) =
        if (value == null) settingDao.remove(key) else settingDao.put(SettingEntity(key, value))

    /** Drops every list's high-water mark, so the next run reads each list in full. */
    suspend fun removeSyncMarks() = settingDao.removeByPrefix(SYNC_MARK_PREFIX)

    /**
     * The colour of the priority bar for p1, p2 and p3, as `docs/design.md` says Olda can set them.
     *
     * A key that has never been written reads as the preset, so a fresh install looks like the
     * spec without anything having to seed it.
     */
    fun observePriorityColour(priority: Int, default: String): Flow<String> =
        settingDao.observe(priorityColourKey(priority)).map { it ?: default }

    suspend fun setPriorityColour(priority: Int, hex: String) =
        setString(priorityColourKey(priority), hex)

    companion object {
        /** Whether Today and Upcoming hide repeating tasks; one choice, shared by both screens. */
        const val HIDE_REPEATS = "hideRepeats"

        /**
         * Whether Today shows the grid rather than the list. Remembered across days and across
         * restarts, as the repeats choice is, so Today opens the way he left it. Default false:
         * the list is what the app has always opened as.
         */
        const val DAY_VIEW = "dayView"

        /**
         * Whether the app has already asked for permission to post notifications. Android stops
         * showing that dialog itself after two refusals, so "asked once" has to be our own memory.
         */
        const val NOTIFICATIONS_ASKED = "notificationsAsked"

        /**
         * The Google account sync is signed in to. Compared on every sign-in: a different address
         * means every stored Google id belongs to someone else's account, so the sync state is
         * reset before anything is pushed. One wrong tap in the account picker would otherwise put
         * Olda's 31 tasks in a stranger's account and then in his own as well.
         */
        const val SYNC_ACCOUNT = "sync.account"

        /** When the last sync run finished, as epoch millis. Settings shows it. */
        const val SYNC_LAST_RUN_AT = "sync.lastRunAt"

        /** What went wrong with the last run, or absent when it succeeded. Settings shows it. */
        const val SYNC_LAST_ERROR = "sync.lastError"

        /**
         * The id of Google's own default task list, which is **stable per account** and so is the
         * account fingerprint that works when Play services will not name the address.
         */
        const val SYNC_DEFAULT_LIST = "sync.defaultList"

        private const val SYNC_MARK_PREFIX = "sync.mark."

        /**
         * What the last restore did, written before the app restarts and read back after it.
         *
         * Without it a restore that refused the staged file is completely silent: Olda is told
         * "Restoring. The app will restart.", the app restarts, nothing has changed, and nothing
         * says why.
         */
        const val LAST_RESTORE = "backup.lastRestore"

        /** Where the colour for one priority lives. Mirrors `PriorityColors.keyFor`. */
        fun priorityColourKey(priority: Int) = "colour.priority.$priority"

        /**
         * The high-water mark for one Google task list: the latest `updated` this app has seen in
         * it. The next read asks for changes since then, less a minute of overlap. Per list,
         * because `tasks.list` is per list and Google has no sync token.
         */
        fun syncMarkKey(googleListId: String) = "$SYNC_MARK_PREFIX$googleListId"
    }
}
