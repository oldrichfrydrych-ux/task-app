package cz.olda.tasks.ui.settings

import android.app.PendingIntent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.sync.SyncReset
import cz.olda.tasks.platform.AuthResult
import cz.olda.tasks.platform.GoogleAuth
import cz.olda.tasks.ui.theme.PriorityColors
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
    private val onSyncNow: () -> Unit,
    private val onSyncStop: () -> Unit,
    private val notificationsEnabled: () -> Boolean,
) : ViewModel() {

    private val enabled = MutableStateFlow(notificationsEnabled())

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

    private val notifications = combine(
        settings.observeBoolean(SettingsRepository.NOTIFICATIONS_ASKED, default = false),
        enabled,
    ) { asked, isEnabled -> asked to isEnabled }

    val state: StateFlow<SettingsState> = combine(
        notifications,
        google,
        counts,
        lists.observeLists(),
        priorityColors,
    ) { (asked, isEnabled), (account, lastRun, error), taskCount, allLists, colours ->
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
            priorityColors = colours,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    /** Remembers the colour Olda picked for a priority; every task row follows at once. */
    fun setPriorityColour(priority: Int, hex: String) {
        viewModelScope.launch { settings.setPriorityColour(priority, hex) }
    }

    /** Remembers that the question has been put, whatever the answer was. */
    fun markAsked() {
        viewModelScope.launch { settings.setBoolean(SettingsRepository.NOTIFICATIONS_ASKED, true) }
        refresh()
    }

    fun refresh() {
        enabled.value = notificationsEnabled()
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
