package cz.olda.tasks.ui.sound

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What the screens talk to when something has happened worth hearing. One function, so wiring a
 * sound at a call site is one line.
 *
 * The implementation with `SoundPool` in it lives in `platform/`, which is the half of the app
 * Phase 8 replaces; nothing above this interface names `android.media`, and `data/` never sees it
 * at all.
 */
interface SoundCue {
    fun play(cue: Cue)
}

/**
 * The quiet one, and the default of [LocalSoundCue].
 *
 * The default discards rather than being a real player: a screen composed without a shell - which
 * is every screen test - would otherwise reach for `SoundPool` and a phone's speaker. The same
 * reasoning as `LocalCompletionTracker`'s `NoCompletions`.
 */
object NoSounds : SoundCue {
    override fun play(cue: Cue) = Unit
}

/** Provided by the shell, beside `LocalCompletionTracker`, for the same reason. */
val LocalSoundCue: ProvidableCompositionLocal<SoundCue> = staticCompositionLocalOf { NoSounds }

/**
 * Whether a cue is heard at all: the setting allows it, the phone is not silenced, and the samples
 * have finished loading.
 *
 * All three are read at the moment of playing and never captured, so changing the Zvuky setting or
 * flicking the ringer switch takes effect on the next tick rather than on the next restart.
 */
fun shouldPlay(cue: Cue, level: SoundLevel, ringerNormal: Boolean, loaded: Boolean): Boolean =
    loaded && ringerNormal && level.allows(cue)

/** A cue that is going to be heard: which sound, and for Hotovo which step of the streak. */
data class Sounding(val cue: Cue, val step: Int)

/**
 * The whole decision, in pure Kotlin: a cue in, a [Sounding] or nothing out.
 *
 * This is the seam that keeps the Android player thin enough not to need a test of its own - it
 * reads the three facts from the phone, asks here, and plays what it is handed.
 */
class CueDecision(
    private val level: () -> SoundLevel,
    private val ringerNormal: () -> Boolean,
    private val loaded: () -> Boolean,
    private val streak: DoneStreak = DoneStreak(),
) {

    fun decide(cue: Cue): Sounding? {
        // Both end a run of completions, whether or not this one is heard: Zpět undoes the
        // completion the run was part of, and Den splněn means the day is over.
        if (cue == Cue.Undo || cue == Cue.DayDone) streak.reset()
        if (!shouldPlay(cue, level(), ringerNormal(), loaded())) return null
        // Asked only here, past every gate, so a tick nobody heard cannot climb a step.
        val step = if (cue == Cue.Done) streak.next() else 0
        return Sounding(cue, step)
    }
}
