package cz.olda.tasks.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import cz.olda.tasks.R
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.CueDecision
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
 * Two pools, because one sound belongs to a different world than the others: the work sounds are
 * interface feedback and ride the system volume, while the reminder preview has to sound like the
 * notification it is about to become, so it rides the notification volume instead.
 */
class SoundPoolCues(context: Context, level: () -> SoundLevel) : SoundCue {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val workPool = pool(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
    private val notificationPool = pool(AudioAttributes.USAGE_NOTIFICATION)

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
    )

    private val loadedIds: MutableMap<Cue, List<Int>> = mutableMapOf()
    private var reminderId = 0

    @Volatile
    private var pending = 0

    private val decision = CueDecision(
        level = level,
        ringerNormal = { audioManager?.ringerMode == AudioManager.RINGER_MODE_NORMAL },
        loaded = { pending == 0 },
    )

    init {
        val counted = SoundPool.OnLoadCompleteListener { _, _, status ->
            if (status == 0) {
                pending--
            }
        }
        workPool.setOnLoadCompleteListener(counted)
        notificationPool.setOnLoadCompleteListener(counted)
        for ((cue, resources) in work) {
            pending += resources.size
            loadedIds[cue] = resources.map { workPool.load(context, it, 1) }
        }
        pending++
        reminderId = notificationPool.load(context, R.raw.snd_reminder, 1)
    }

    override fun play(cue: Cue) {
        val sounding = decision.decide(cue) ?: return
        if (cue == Cue.Reminder) {
            notificationPool.play(reminderId, 1f, 1f, 1, 0, 1f)
            return
        }
        val id = loadedIds[cue]?.getOrNull(sounding.step) ?: return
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
