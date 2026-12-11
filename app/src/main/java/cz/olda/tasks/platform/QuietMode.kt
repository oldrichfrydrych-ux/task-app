package cz.olda.tasks.platform

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.focus.QuietRestore
import cz.olda.tasks.data.focus.runHoldsTheQuiet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

/** Who his policy lets through for one kind of contact. */
enum class QuietSenders { None, Starred, Contacts, Anyone }

/**
 * What his own Do Not Disturb policy lets through while the filter is on priority-only: alarms,
 * calls and messages (and from whom), and repeat callers.
 */
data class QuietAllowances(
    val alarms: Boolean,
    val calls: QuietSenders,
    val messages: QuietSenders,
    val repeatCallers: Boolean,
)

/**
 * His policy's priority categories and senders as [QuietAllowances]. Plain ints in, so a JVM test
 * can drive it: [categories] is `Policy.priorityCategories`, the others `priorityCallSenders` and
 * `priorityMessageSenders`.
 */
internal fun quietAllowancesFrom(categories: Int, callSenders: Int, messageSenders: Int): QuietAllowances {
    fun has(bit: Int) = categories and bit != 0
    fun sendersOf(bit: Int, setting: Int) = when {
        !has(bit) -> QuietSenders.None
        setting == NotificationManager.Policy.PRIORITY_SENDERS_STARRED -> QuietSenders.Starred
        setting == NotificationManager.Policy.PRIORITY_SENDERS_CONTACTS -> QuietSenders.Contacts
        else -> QuietSenders.Anyone
    }
    return QuietAllowances(
        alarms = has(NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS),
        calls = sendersOf(NotificationManager.Policy.PRIORITY_CATEGORY_CALLS, callSenders),
        messages = sendersOf(NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES, messageSenders),
        repeatCallers = has(NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS),
    )
}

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
 * What to put back, and when, is `QuietRestore`'s rule; this class reads and writes the system and
 * the stored previous filter. [follow] is the one entry point: it reads the run's state **inside**
 * the lock through [readState], so a caller holding an older snapshot cannot undo a newer quiet.
 */
class QuietMode(
    context: Context,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val readState: suspend () -> FocusState,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Whether he has given the app Do Not Disturb access, which only he can do, in system settings. */
    fun granted(): Boolean = manager.isNotificationPolicyAccessGranted

    /** Whether the filter is on priority-only right now: the app's own, or his. */
    fun filterIsPriority(): Boolean =
        manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY

    /**
     * What his own policy lets through, read as it stands, or null when that cannot be known:
     * reading the policy needs the access, and he can take it away at any time.
     */
    fun allowedThrough(): QuietAllowances? {
        if (!granted()) return null
        return runCatching {
            val policy = manager.notificationPolicy
            quietAllowancesFrom(policy.priorityCategories, policy.priorityCallSenders, policy.priorityMessageSenders)
        }.getOrNull()
    }

    /**
     * Makes the phone match the run: quiet while a session is actually running or a break is open,
     * and put back the moment it is not - when he pauses, when it ends, and without him at all once
     * the run counts as abandoned, which is the backstop's whole point.
     * Never throws: the quiet is a bonus and must not touch the timer.
     */
    suspend fun follow() {
        try {
            lock.withLock {
                val state = readState()
                val now = clock.millis()
                // Not every open row owes the phone its silence. A **paused** session owes nothing -
                // he has stepped out - and neither does a run nobody came back to, whose row stays
                // open for him to resolve while the backstop ends the run. Both readings live in
                // `runHoldsTheQuiet`, in `data/`, where they can be tested without this phone's Do
                // Not Disturb access; this line is the whole of the platform half.
                val running = runHoldsTheQuiet(state.session, now)
                val openBreak = (state.breakEndsAt ?: 0L) > now
                if (running) engageLocked() else releaseLocked(running, openBreak)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            // See above.
        }
    }

    /**
     * Sets the filter to priority-only and remembers the one it replaced - but only when nothing was
     * filtered. If Do Not Disturb is already on (his, or already ours) it is left exactly as it is.
     */
    private suspend fun engageLocked() {
        if (!granted()) return
        if (settings.getString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER) != null) return
        val current = manager.currentInterruptionFilter
        if (!QuietRestore.mayEngage(current)) return
        // Remembered first: a filter set and never recorded could not be put back.
        settings.setString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, current.toString())
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }

    /**
     * Whether to put the filter back is `QuietRestore.decide`'s call alone. What is stored is
     * forgotten once nothing is open, whatever it decided: a filter he changed by hand since is
     * his, and a stale record would leave the screen saying "do not disturb" for ever.
     */
    private suspend fun releaseLocked(hasRunning: Boolean, hasOpenBreak: Boolean) {
        val record = settings.getString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER)
        val stored = record?.toIntOrNull()
        val restore = QuietRestore.decide(stored, manager.currentInterruptionFilter, hasRunning, hasOpenBreak)
        if (restore != null && granted()) manager.setInterruptionFilter(restore)
        // Only when there is something to forget: a write wakes every observer of the settings table.
        if (record != null && !hasRunning && !hasOpenBreak) settings.setString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, null)
    }

    private companion object {
        val lock = Mutex()
    }
}

/** Opens Android's own screen where Do Not Disturb access is granted; the app cannot grant it itself. */
fun openQuietAccessSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
