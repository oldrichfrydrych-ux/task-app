package cz.olda.tasks.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import cz.olda.tasks.R
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.CueDecision
import cz.olda.tasks.ui.sound.SampleLoading
import cz.olda.tasks.ui.sound.SoundCue
import cz.olda.tasks.ui.sound.SoundLevel

/**
 * The real player: `SoundPool` with the app's own WAVs, and the two gates that depend on the phone
 * rather than on the app - the ringer switch and whether the samples have finished loading.
 *
 * Deliberately thin. Every decision is [CueDecision]'s, which is pure and tested; this class reads
 * three facts off the phone and plays what it is handed. Being here in `platform/` is what keeps
 * `android.media` out of the screens, which is what Phase 8 needs.
 *
 * One pool, with sonification attributes, because everything it plays is interface feedback. The
 * reminder is not here: its sound belongs to the `reminders_v2` notification channel, and Android
 * plays that one.
 */
class SoundPoolCues(context: Context, level: () -> SoundLevel) : SoundCue {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val workPool = pool(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)

    /** Hotovo has five files, one per step of the streak; everything else has one. */
    private val work: Map<Cue, List<Int>> = mapOf(
        Cue.Done to listOf(
            R.raw.snd_done_0,
            R.raw.snd_done_1,
            R.raw.snd_done_2,
            R.raw.snd_done_3,
            R.raw.snd_done_4,
        ),
        Cue.DayDone to listOf(R.raw.snd_day_done),
        Cue.Add to listOf(R.raw.snd_add),
        Cue.Undo to listOf(R.raw.snd_undo),
        Cue.Delete to listOf(R.raw.snd_delete),
        Cue.Drop to listOf(R.raw.snd_drop),
        Cue.FocusStart to listOf(R.raw.snd_focus_start),
    )

    private val loadedIds: MutableMap<Cue, List<Int>> = mutableMapOf()

    private val loading = SampleLoading()

    private val decision = CueDecision(
        level = level,
        ringerNormal = { audioManager?.ringerMode == AudioManager.RINGER_MODE_NORMAL },
        loaded = { loading.loaded() },
    )

    init {
        workPool.setOnLoadCompleteListener { _, sampleId, status ->
            // Every answer counts, failures included. [SampleLoading] says why.
            loading.finished(sampleId, ok = status == 0)
        }
        for ((cue, resources) in work) {
            // `load` returning 0 means it would not even start, so there is no callback coming
            // for it; it is expected and answered in the same breath so nothing waits on it.
            val ids = resources.map { workPool.load(context, it, 1) }
            loading.expect(ids)
            ids.filter { it == 0 }.forEach { loading.finished(it, ok = false) }
            loadedIds[cue] = ids
        }
    }

    override fun play(cue: Cue) {
        val sounding = decision.decide(cue) ?: return
        val id = loadedIds[cue]?.getOrNull(sounding.step) ?: return
        // A sample that failed to decode costs its own sound, not the app's voice.
        if (!loading.playable(id)) return
        workPool.play(id, 1f, 1f, 1, 0, 1f)
    }

    private fun pool(usage: Int): SoundPool {
        val attributes = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        // Four at once is more than the design ever overlaps, and a tick must never wait for one.
        return SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build()
    }
}
