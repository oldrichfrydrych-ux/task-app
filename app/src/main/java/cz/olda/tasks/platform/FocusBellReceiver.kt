package cz.olda.tasks.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.focus.BellOutcome
import cz.olda.tasks.data.focus.bellOutcome
import cz.olda.tasks.ui.sound.SoundLevel
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the bell does: say so, book the backstop behind it, and **nothing else**.
 *
 * A round that reaches its planned length is not ended. The session keeps running into the
 * overrun, no row is closed and no break is started; only Olda's acknowledgement does that, from
 * the screen.
 *
 * What the bell is for is read from the state, not carried by the alarm - see [bellOutcome] - so
 * one alarm slot serves the round's bell and the **backstop** that follows it. A session that was
 * paused or closed since the booking rings nothing; the repository cancels the alarm in those
 * cases, so this is the second lock on the same door.
 *
 * The backstop is the one thing that ends a run Olda never comes back to, and this is where it is
 * armed and where it lands. [FocusRepository.endForgottenRun] then ends the run and leaves the row:
 * releasing the quiet is the receiver's `finally`, which calls `QuietMode.follow()` whatever
 * happened here.
 *
 * Split from the receiver so a test can drive it; see [ReminderDelivery].
 */
internal class FocusBell(
    private val repository: FocusRepository,
    private val clock: Clock,
    private val post: (Kind) -> Unit,
) {
    enum class Kind { ROUND, BREAK }

    suspend fun ring() {
        val state = repository.observeState().first()
        when (bellOutcome(state.session, state.breakEndsAt, clock.millis())) {
            BellOutcome.RoundEnded -> {
                post(Kind.ROUND)
                // The slot this alarm just emptied: from here the next one ends an abandoned run.
                repository.rebookBell()
            }
            BellOutcome.BreakEnded -> post(Kind.BREAK)
            // Nothing is said and nothing is closed: the run ends, the row waits for him.
            BellOutcome.RunAbandoned -> repository.endForgottenRun()
            BellOutcome.Nothing -> Unit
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
                val bell = FocusBell(container.focusRepository, container.clock) { kind ->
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
