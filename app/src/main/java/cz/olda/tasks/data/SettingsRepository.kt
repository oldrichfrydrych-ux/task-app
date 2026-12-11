package cz.olda.tasks.data

import cz.olda.tasks.data.dao.SettingDao
import cz.olda.tasks.data.entity.SettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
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

    /**
     * The two sides of a task row's swipe, right first, as the raw stored names.
     *
     * One flow rather than two, because the rows on screen read both together and a mapping that
     * arrived in two pieces would briefly show an action on both sides after a swap. What the
     * names mean is `ui/components/SwipeAction.kt`'s business; `data/` only moves the strings.
     */
    fun observeSwipeActions(): Flow<Pair<String?, String?>> = combine(
        settingDao.observe(GESTURE_SWIPE_RIGHT),
        settingDao.observe(GESTURE_SWIPE_LEFT),
    ) { right, left -> right to left }

    /** Drops every list's high-water mark, so the next run reads each list in full. */
    suspend fun removeSyncMarks() = settingDao.removeByPrefix(SYNC_MARK_PREFIX)

    /**
     * Every row the theme owns — which theme is on, and the custom one's colours — as one map.
     *
     * One read rather than sixteen, because `MainActivity` reads it before the first frame: the
     * app must never open in Paper and flip to Carbon a moment later. What the keys mean is
     * `ui/theme/StoredTheme.kt`'s business; `data/` only moves the strings.
     */
    fun observeTheme(): Flow<Map<String, String>> =
        settingDao.observeByPrefix(THEME_PREFIX).map { rows -> rows.associate { it.key to it.value } }

    suspend fun readTheme(): Map<String, String> =
        settingDao.getByPrefix(THEME_PREFIX).associate { it.key to it.value }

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
        /**
         * The focus run's memory, all as text. When the current break ends, as epoch millis; absent
         * outside a break.
         */
        const val FOCUS_BREAK_ENDS_AT = "focusBreakEndsAt"

        /** Pomodoro rounds finished in the current set; absent means none. Cleared by Stop. */
        const val FOCUS_ROUNDS_DONE = "focusRoundsDone"

        /** The task the next round continues, written with the break so a process death keeps it. */
        const val FOCUS_BREAK_TASK_ID = "focusBreakTaskId"

        /**
         * The do-not-disturb filter that was on before quiet mode changed it, so it can be put back.
         * Written and cleared by the quiet mode, not by the run; Stop leaves it alone.
         */
        const val FOCUS_PREVIOUS_DND_FILTER = "focusPreviousDndFilter"

        /** Olda's lengths for the Pomodoro round, the two breaks and the set, as text. Absent means the defaults in `FocusRun`. */
        const val FOCUS_POMODORO_MILLIS = "focusPomodoroMillis"
        const val FOCUS_SHORT_BREAK_MILLIS = "focusShortBreakMillis"
        const val FOCUS_LONG_BREAK_MILLIS = "focusLongBreakMillis"
        const val FOCUS_ROUNDS_PER_SET = "focusRoundsPerSet"

        /** Whether Today and Upcoming hide repeating tasks; one choice, shared by both screens. */
        const val HIDE_REPEATS = "hideRepeats"

        /**
         * Whether Today shows the grid rather than the list. Remembered across days and across
         * restarts, as the repeats choice is, so Today opens the way he left it. Default false:
         * the list is what the app has always opened as.
         */
        const val DAY_VIEW = "dayView"

        /**
         * How much the app says out loud: one of `SoundLevel`'s three stored values. Absent means
         * "jen důležité", which is what a fresh install gets. `data/` only moves the string; what
         * it means is `ui/sound/SoundLevel.kt`'s business.
         */
        const val SOUNDS = "sounds"

        /**
         * Which action sits on which side of a task row, as `SwipeAction`'s stored names. Absent
         * means the defaults — Done on the right, Reschedule on the left — so a fresh install
         * swipes sensibly without anything having to seed it.
         */
        const val GESTURE_SWIPE_RIGHT = "gesture.swipeRight"
        const val GESTURE_SWIPE_LEFT = "gesture.swipeLeft"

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

        /** Everything theming stores lives under this one prefix, so it reads in a single query. */
        const val THEME_PREFIX = "theme."

        /** Which of the six themes is on, by its key. Absent means Paper. */
        const val THEME_ID = "theme.id"

        /**
         * One colour of the custom theme. Eight roles per half, sixteen keys in all; seven of the
         * eight are ones Olda sets, and `error` is seeded with the rest but never offered to him,
         * because a red he cannot read is worse than a red he did not choose.
         */
        fun customThemeKey(dark: Boolean, role: String) =
            "${THEME_PREFIX}custom.${if (dark) "dark" else "light"}.$role"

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
