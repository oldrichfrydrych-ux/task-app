package cz.olda.tasks.ui.settings

import android.app.PendingIntent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.sync.SyncReset
import cz.olda.tasks.platform.AuthResult
import cz.olda.tasks.platform.BackupOutcome
import cz.olda.tasks.platform.DatabaseBackup
import cz.olda.tasks.platform.GoogleAuth
import cz.olda.tasks.ui.components.SwipeAction
import cz.olda.tasks.ui.components.SwipeMapping
import cz.olda.tasks.ui.components.SwipeSide
import cz.olda.tasks.ui.components.swipeMappingFrom
import cz.olda.tasks.ui.components.withPick
import cz.olda.tasks.ui.sound.SoundLevel
import cz.olda.tasks.ui.theme.PriorityColors
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.ThemePalette
import cz.olda.tasks.ui.theme.ThemeRole
import cz.olda.tasks.ui.theme.customSeed
import cz.olda.tasks.ui.theme.storedThemeId
import cz.olda.tasks.ui.theme.themeFrom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * What Settings needs to know about reminders and about Google.
 *
 * [remindersBlocked] is deliberately false until the question has been asked: a fresh install must
 * not explain a refusal it has not asked about yet.
 *
 * [consented] exists because Play services does not always say which account it was — the accessor
 * is deprecated — so "signed in, account not named" is a state the screen has to be able to show.
 * [signedIn] is **derived** rather than stored: a state carrying an account but claiming not to be
 * signed in is not a state this app can be in, so it should not be one this type can express.
 */
data class SettingsState(
    val asked: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val consented: Boolean = false,
    val googleAccount: String? = null,
    val lastSyncedAt: Long? = null,
    val lastSyncError: String? = null,
    val taskCount: Int = 0,
    val listCount: Int = 0,
    val priorityColors: PriorityColors = PriorityColors.Default,
    /** What the last backup or restore said, or null before either has been tried. */
    val backupMessage: String? = null,
    /** Which of the six themes is on. */
    val themeId: ThemeId = ThemeId.Paper,
    /** The custom theme as it stands, for its own card and for the editor. */
    val customTheme: ThemePalette = ThemeCatalog.paper,
    /** Which sounds play. Absent from storage means the middle one; see SoundLevel. */
    val soundLevel: SoundLevel = SoundLevel.Important,
    /** Which action each side of a task row carries. */
    val swipeMapping: SwipeMapping = SwipeMapping.Default,
    /** The round, the breaks and the set, in minutes (and rounds). */
    val focusLengths: FocusLengths = FocusLengths(),
    /** Whether he has given the app Do Not Disturb access, which the quiet during focus needs. */
    val quietGranted: Boolean = false,
) {
    val remindersBlocked: Boolean get() = asked && !notificationsEnabled

    val signedIn: Boolean get() = consented || googleAccount != null
}

/**
 * Owns the one-off notification question, the row that explains a refusal, and the Google section.
 *
 * [notificationsEnabled] is a function rather than a value because Olda can change Android's own
 * switch while the app is in the background; [refresh] re-reads it, and the screen asks for that
 * each time it appears.
 */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val googleAuth: GoogleAuth,
    private val syncReset: SyncReset,
    private val tasks: TaskRepository,
    private val lists: ListRepository,
    private val databaseBackup: DatabaseBackup,
    private val database: AppDatabase,
    restoreOnStart: String? = null,
    private val onSyncNow: () -> Unit,
    private val onSyncStop: () -> Unit,
    private val notificationsEnabled: () -> Boolean,
    private val quietGranted: () -> Boolean = { false },
) : ViewModel() {

    private val enabled = MutableStateFlow(notificationsEnabled())

    /** Android's own grant, so like [enabled] it is re-read when the screen comes back. */
    private val quietAccess = MutableStateFlow(quietGranted())

    private val focus = combine(
        settings.observeString(SettingsRepository.FOCUS_POMODORO_MILLIS, default = null),
        settings.observeString(SettingsRepository.FOCUS_SHORT_BREAK_MILLIS, default = null),
        settings.observeString(SettingsRepository.FOCUS_LONG_BREAK_MILLIS, default = null),
        settings.observeString(SettingsRepository.FOCUS_ROUNDS_PER_SET, default = null),
        quietAccess,
    ) { pomodoro, shortBreak, longBreak, rounds, granted ->
        FocusLengths(
            pomodoro = FocusLength.Pomodoro.fromStored(pomodoro),
            shortBreak = FocusLength.ShortBreak.fromStored(shortBreak),
            longBreak = FocusLength.LongBreak.fromStored(longBreak),
            roundsPerSet = FocusLength.RoundsPerSet.fromStored(rounds),
        ) to granted
    }

    /**
     * Seeded with what a restore did while the app was starting, so one that refused the staged
     * file says so rather than leaving Olda to wonder why nothing changed.
     */
    private val _backupMessage = MutableStateFlow(restoreOnStart)

    private val google = combine(
        settings.observeString(SettingsRepository.SYNC_ACCOUNT, default = null),
        settings.observeString(SettingsRepository.SYNC_LAST_RUN_AT, default = null),
        settings.observeString(SettingsRepository.SYNC_LAST_ERROR, default = null),
    ) { account, lastRun, error -> Triple(account, lastRun?.toLongOrNull(), error) }

    /** How much there is to sync, which is the cheapest reassurance that it is working. */
    private val counts = tasks.observeOpenCounts().map { perList -> perList.values.sum() }

    /** The three priority colours, each falling back to its preset until he changes it. */
    private val priorityColors = combine(
        settings.observePriorityColour(1, PriorityColors.Default.p1),
        settings.observePriorityColour(2, PriorityColors.Default.p2),
        settings.observePriorityColour(3, PriorityColors.Default.p3),
    ) { p1, p2, p3 -> PriorityColors(p1, p2, p3) }

    /**
     * The colours, the last backup message, the theme and the sound level together, so the state
     * combine stays within five. The theme arrives as its raw rows; what they mean is
     * `StoredTheme.kt`'s job, the same way `SoundLevel` reads its own stored word.
     */
    private val look = combine(
        priorityColors,
        _backupMessage,
        settings.observeTheme(),
        settings.observeString(SettingsRepository.SOUNDS, default = null),
        settings.observeSwipeActions(),
    ) { colours, message, theme, sounds, swipes ->
        Look(colours, message, theme, SoundLevel.fromStored(sounds), swipeMappingFrom(swipes.first, swipes.second))
    }

    /** The two halves of the screen that are not about Google, as one value, to stay within five. */
    private val lookAndFocus = combine(look, focus) { look, focus -> look to focus }

    private data class Look(
        val colours: PriorityColors,
        val backupMessage: String?,
        val theme: Map<String, String>,
        val sounds: SoundLevel,
        val swipes: SwipeMapping,
    )

    private val notifications = combine(
        settings.observeBoolean(SettingsRepository.NOTIFICATIONS_ASKED, default = false),
        enabled,
    ) { asked, isEnabled -> asked to isEnabled }

    val state: StateFlow<SettingsState> = combine(
        notifications,
        google,
        counts,
        lists.observeLists(),
        lookAndFocus,
    ) { (asked, isEnabled), (account, lastRun, error), taskCount, allLists, (look, focus) ->
        SettingsState(
            asked = asked,
            notificationsEnabled = isEnabled,
            // The stored account is what makes "signed in" survive a restart: the token does not,
            // but the fact that he once consented does, and the next sync gets a fresh one.
            consented = account != null,
            googleAccount = account?.takeIf { it != SIGNED_IN_UNNAMED },
            lastSyncedAt = lastRun,
            lastSyncError = error,
            taskCount = taskCount,
            listCount = allLists.size,
            priorityColors = look.colours,
            backupMessage = look.backupMessage,
            themeId = storedThemeId(look.theme),
            // Custom's own rows while they exist, Paper's values for any that do not, so the
            // Custom card has something to draw before he has ever opened the editor.
            customTheme = themeFrom(
                look.theme + mapOf(SettingsRepository.THEME_ID to ThemeId.Custom.key),
            ),
            soundLevel = look.sounds,
            swipeMapping = look.swipes,
            focusLengths = focus.first,
            quietGranted = focus.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    /** True once a restore is staged, so the screen can restart the app and let the swap run. */
    private val _restartForRestore = MutableStateFlow(false)
    val restartForRestore: StateFlow<Boolean> = _restartForRestore

    /**
     * Writes the whole database to [target].
     *
     * A null target is Olda cancelling the file picker, which is not a file and must change
     * nothing — not even the message.
     */
    fun backUp(target: Uri?, describe: (BackupOutcome) -> String) {
        if (target == null) return
        viewModelScope.launch { _backupMessage.value = describe(databaseBackup.writeTo(target, database)) }
    }

    /** Judges [source] and stages it. Nothing of his is touched until the next start. */
    fun stageRestore(source: Uri?, describe: (BackupOutcome) -> String) {
        if (source == null) return
        viewModelScope.launch {
            val outcome = databaseBackup.stageRestore(source)
            _backupMessage.value = describe(outcome)
            if (outcome is BackupOutcome.Staged) _restartForRestore.value = true
        }
    }

    /**
     * Sets which sounds play. The player reads the same row through `AppContainer`, so this takes
     * effect on the next tick rather than on the next start.
     */
    fun pickSoundLevel(level: SoundLevel) {
        viewModelScope.launch { settings.setString(SettingsRepository.SOUNDS, level.stored) }
    }

    /**
     * Puts [action] on [side] of every task row.
     *
     * Both keys are written, not only the one that changed: picking the action the other side
     * already holds swaps them, and a swap that wrote one row would leave the same action on both
     * sides until the next pick. What the mapping becomes is [withPick]'s rule.
     */
    fun pickSwipeAction(side: SwipeSide, action: SwipeAction) {
        viewModelScope.launch {
            val next = state.value.swipeMapping.withPick(side, action)
            settings.setString(SettingsRepository.GESTURE_SWIPE_RIGHT, next.right.stored)
            settings.setString(SettingsRepository.GESTURE_SWIPE_LEFT, next.left.stored)
        }
    }

    /**
     * Remembers a focus length, in minutes (or rounds). **A value outside the length's range is
     * refused and nothing is written** - so a round of zero minutes, which would end the instant it
     * began, cannot be stored whatever calls this.
     */
    fun pickFocusLength(length: FocusLength, value: Int) {
        if (!length.accepts(value)) return
        viewModelScope.launch { settings.setString(length.key, length.stored(value)) }
    }

    /** Remembers the colour Olda picked for a priority; every task row follows at once. */
    fun setPriorityColour(priority: Int, hex: String) {
        viewModelScope.launch { settings.setPriorityColour(priority, hex) }
    }

    /**
     * Switches to [id].
     *
     * Switching to Custom for the first time seeds it from the theme that was in force **before**
     * this tap, read before the id is written: afterwards the theme in force is Custom, whose
     * rows do not exist yet, and it would seed itself from Paper instead of from what he was
     * looking at.
     */
    fun pickTheme(id: ThemeId) {
        viewModelScope.launch {
            val stored = settings.readTheme()
            val hasCustom = stored.keys.any { it.startsWith("${SettingsRepository.THEME_PREFIX}custom.") }
            if (id == ThemeId.Custom && !hasCustom) writeSeed(themeFrom(stored))
            settings.setString(SettingsRepository.THEME_ID, id.key)
        }
    }

    /** Replaces both halves of the custom theme with [id]'s, leaving it on Custom. */
    fun seedCustomFrom(id: ThemeId) {
        viewModelScope.launch {
            writeSeed(ThemeCatalog.builtIn[id] ?: return@launch)
            settings.setString(SettingsRepository.THEME_ID, ThemeId.Custom.key)
        }
    }

    /** One colour of one half of the custom theme. Writes straight through; there is no Save. */
    fun setCustomColour(dark: Boolean, role: ThemeRole, hex: String) {
        viewModelScope.launch {
            settings.setString(SettingsRepository.customThemeKey(dark, role.key), hex)
        }
    }

    private suspend fun writeSeed(from: ThemePalette) {
        customSeed(from).forEach { (key, value) -> settings.setString(key, value) }
    }

    /** Remembers that the question has been put, whatever the answer was. */
    fun markAsked() {
        viewModelScope.launch { settings.setBoolean(SettingsRepository.NOTIFICATIONS_ASKED, true) }
        refresh()
    }

    fun refresh() {
        enabled.value = notificationsEnabled()
        quietAccess.value = quietGranted()
    }

    /**
     * Signs in, and **resets the sync state first if this is a different account than last time** —
     * before a single task is pushed, which is the whole point of the guard.
     */
    fun signIn(launchConsent: (PendingIntent) -> Unit) {
        viewModelScope.launch {
            when (val result = googleAuth.authorize()) {
                is AuthResult.Token -> {
                    syncReset.forAccount(result.address)
                    // Something has to be stored even when Play services declines to name the
                    // account, or the screen would keep offering to sign in after he just has.
                    if (result.address == null) {
                        settings.setString(SettingsRepository.SYNC_ACCOUNT, SIGNED_IN_UNNAMED)
                    }
                    onSyncNow()
                }
                is AuthResult.NeedsConsent -> launchConsent(result.intent)
                is AuthResult.Failed -> settings.setString(SettingsRepository.SYNC_LAST_ERROR, result.message)
            }
            refresh()
        }
    }

    /**
     * Signs out and stops syncing, but **keeps every Google id and shadow**: signing back into the
     * same account then resumes instead of re-uploading all 31 tasks because of a stray tap.
     */
    fun signOut() {
        googleAuth.signOut()
        onSyncStop()
        viewModelScope.launch {
            settings.setString(SettingsRepository.SYNC_ACCOUNT, null)
            settings.setString(SettingsRepository.SYNC_LAST_ERROR, null)
            refresh()
        }
    }

    private companion object {
        /** Stored when consent was given but the address was not available. */
        const val SIGNED_IN_UNNAMED = "signed in"
    }
}
