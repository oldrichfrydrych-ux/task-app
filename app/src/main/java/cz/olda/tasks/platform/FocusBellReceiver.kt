package cz.olda.tasks.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.ui.sound.SoundLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the bell does: say so, and **nothing else**.
 *
 * A round that reaches its planned length is not ended. The session keeps running into the
 * overrun, no row is closed and no break is started; only Olda's acknowledgement does that, from
 * the screen. So there is nothing here to write to the database, and nothing to start from the
 * background either - the service is already running for a session that is.
 *
 * What the bell is for is read from the state, not carried by the alarm: an open session means a
 * round ended, a break and no session means the break did. A session that was paused or closed
 * since the booking rings nothing; the repository cancels the alarm in those cases, so this is the
 * second lock on the same door.
 *
 * Split from the receiver so a test can drive it; see [ReminderDelivery].
 */
internal class FocusBell(
    private val repository: FocusRepository,
    private val post: (Kind) -> Unit,
) {
    enum class Kind { ROUND, BREAK }

    suspend fun ring() {
        val state = repository.observeState().first()
        val session = state.session
        when {
            session != null && session.pausedAt == null -> post(Kind.ROUND)
            session == null && state.breakEndsAt != null -> post(Kind.BREAK)
        }
    }
}

/** The alarm's landing point. It can run with no app process alive. */
class FocusBellReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val container = (app as TasksApplication).container
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // Read from storage, not from the app's flow: this can be a fresh process, where the flow
                // holds its default until its first read, and the bell must follow the real setting.
                // A failed read rings as if Sounds were on: a bell that says nothing is the worse error.
                val level = runCatching {
                    SoundLevel.fromStored(container.settingsRepository.getString(SettingsRepository.SOUNDS))
                }.getOrDefault(SoundLevel.Important)
                val bell = FocusBell(container.focusRepository) { kind ->
                    FocusNotifications.ensureChannels(app)
                    FocusNotifications.post(app, FocusNotifications.BELL_ID, FocusNotifications.buildBell(app, kind, level))
                    // The ongoing notification counts down; past the bell it has to count up instead.
                    if (kind == FocusBell.Kind.ROUND) FocusService.start(app)
                }
                bell.ring()
            } finally {
                // A break that has run out is the one moment nothing else is watching: the service left
                // when the round closed. This is what puts the sound back after a break - and it runs
                // even if ringing failed, or the phone would stay silent with nothing running.
                try {
                    container.quietMode.follow()
                } finally {
                    pending?.finish()
                }
            }
        }
    }
}
