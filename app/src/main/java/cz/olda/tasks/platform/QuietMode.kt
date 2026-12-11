package cz.olda.tasks.platform

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.focus.QuietRestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

/** What his own Do Not Disturb policy lets through while the filter is on priority-only. */
data class QuietAllowances(val alarms: Boolean, val starredCalls: Boolean, val repeatCallers: Boolean)

/**
 * The phone going quiet while he focuses: the do-not-disturb **filter**, and nothing else.
 *
 * **It never writes his policy.** Which people and which categories count as "priority" is his own
 * configuration, and this app only reads it ([allowedThrough]) so the screen can say truthfully
 * what still gets through. The only thing written to the system is the interruption filter.
 *
 * It works only while he has granted Do Not Disturb access ([granted]); without it every call here
 * is a quiet no-op, because the timer must work perfectly without the quiet.
 *
 * What to put back, and when, is `QuietRestore`'s rule; this class only reads and writes the
 * system and the stored previous filter. All changes take one lock, since the service and the
 * break's bell can both ask at once.
 */
class QuietMode(
    context: Context,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Whether he has given the app Do Not Disturb access, which only he can do, in system settings. */
    fun granted(): Boolean = manager.isNotificationPolicyAccessGranted

    /**
     * What his own policy lets through, read as it stands. A priority-only filter lets through the
     * categories the policy names, so this is what the screen's line is built from.
     */
    fun allowedThrough(): QuietAllowances {
        val policy = manager.notificationPolicy
        val categories = policy.priorityCategories
        return QuietAllowances(
            alarms = categories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0,
            // Whoever may call - anyone, contacts or starred - starred contacts are among them.
            starredCalls = categories and NotificationManager.Policy.PRIORITY_CATEGORY_CALLS != 0,
            repeatCallers = categories and NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS != 0,
        )
    }

    /**
     * Sets the filter to priority-only and remembers the one it replaced - but only when nothing was
     * filtered. If Do Not Disturb is already on (his, or already ours) it is left exactly as it is.
     */
    suspend fun engage() = lock.withLock {
        if (!granted()) return
        if (settings.getString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER) != null) return
        val current = manager.currentInterruptionFilter
        if (!QuietRestore.mayEngage(current)) return
        // Remembered first: a filter set and never recorded could not be put back.
        settings.setString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, current.toString())
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }

    /**
     * Puts the previous filter back if `QuietRestore` says it is time, and forgets it either way once
     * nothing is open - a filter he changed by hand since is his, not ours to undo.
     */
    suspend fun release(hasRunning: Boolean, hasOpenBreak: Boolean) = lock.withLock {
        if (hasRunning || hasOpenBreak) return
        val stored = settings.getString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER)?.toIntOrNull()
        if (stored != null && granted()) {
            val restore = QuietRestore.decide(stored, manager.currentInterruptionFilter, hasRunning, hasOpenBreak)
            if (restore != null) manager.setInterruptionFilter(restore)
        }
        // Cleared even when the permission has since been taken away, or the screen would say
        // "do not disturb" for ever.
        settings.setString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, null)
    }

    /** Makes the phone's state match the run: quiet while a session or a break is open, not after. */
    suspend fun follow(state: FocusState) {
        try {
            if (state.session != null) {
                engage()
            } else {
                release(hasRunning = false, hasOpenBreak = (state.breakEndsAt ?: 0L) > clock.millis())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            // The quiet is a bonus: a refusal (the access taken away mid-call) must never touch the timer.
        }
    }

    private companion object {
        val lock = Mutex()
    }
}

/** Opens Android's own screen where Do Not Disturb access is granted; the app cannot grant it itself. */
fun openQuietAccessSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
