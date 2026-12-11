package cz.olda.tasks.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.remainingMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * Puts the bell back after a restart or a reinstall, which take the service **and** the alarm with it.
 *
 * The session is a row, so it is still there afterwards - and without this the bell would never
 * ring for it again. Split from the receiver so a test can drive it; see [ReminderDelivery].
 *
 * - An open session books the bell for what is left of its round, which is `startedAt` plus the
 *   planned length for one that was never paused, and starts the service to show it again. A
 *   paused one has no bell, and a round already past its length has none to ring, exactly as
 *   `FocusRepository.resume` treats them.
 * - A break that has not ended books its end. A break has no session, so no service.
 * - Otherwise nothing at all.
 */
internal class FocusRearm(
    private val repository: FocusRepository,
    private val bells: BellBooking,
    private val clock: Clock,
    private val showSession: () -> Unit,
) {
    suspend fun rearm() {
        val state = repository.observeState().first()
        val now = clock.millis()
        val session = state.session
        if (session != null) {
            if (session.pausedAt == null) {
                val left = remainingMillis(session, now)
                if (left != null && left > 0) bells.book(now + left)
            }
            showSession()
            return
        }
        val breakEndsAt = state.breakEndsAt
        if (breakEndsAt != null && breakEndsAt > now) bells.book(breakEndsAt)
    }
}

/**
 * `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`, on the permission the app already holds for its reminders. Not exported to
 * anything but the system; see the manifest.
 */
class FocusBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in REARMS_ON) return
        val app = context.applicationContext
        val container = (app as TasksApplication).container
        val rearm = FocusRearm(container.focusRepository, container.focusBell, container.clock) {
            FocusService.start(app)
        }
        // Null when called outside a real broadcast, as a test does.
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                rearm.rearm()
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object {
        /**
         * A restart takes the alarm, and so does a reinstall: every `installDebug` replaces the
         * package and cancels its alarms, which for Olda - who installs builds constantly - is the
         * common case, not the exotic one.
         */
        val REARMS_ON = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}
