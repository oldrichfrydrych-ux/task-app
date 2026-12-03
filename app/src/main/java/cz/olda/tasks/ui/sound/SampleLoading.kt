package cz.olda.tasks.ui.sound

import java.util.concurrent.ConcurrentHashMap

/**
 * Which of the player's samples have come back from the decoder, and which of them are any good.
 *
 * It exists because of one failure the first version had: the "still loading" count came down only
 * on a *successful* load, so a single sample failing to decode left the count above zero for the
 * life of the process and silenced every sound in the app - with nothing anywhere to say why. A
 * failure is an answer too. It costs its own sound and no other.
 *
 * Thread-safe on purpose rather than by luck. `SoundPool`'s load callback arrives on whichever
 * Looper built the pool while [playable] is asked from the thread that ticked a task, and those
 * are not guaranteed to be the same one for ever.
 */
class SampleLoading {

    /** Sample id to whether it loaded; absent means still in flight. */
    private val answers = ConcurrentHashMap<Int, Boolean>()
    private val expected = ConcurrentHashMap.newKeySet<Int>()

    /** Says which samples have been asked for. Called once per cue, as the player loads them. */
    fun expect(sampleIds: Collection<Int>) {
        expected += sampleIds
    }

    /**
     * One sample's answer. An id that was never expected is ignored rather than counted, because
     * `SoundPool`'s listener is one callback for a whole pool and says nothing about who asked.
     */
    fun finished(sampleId: Int, ok: Boolean) {
        if (sampleId in expected) answers[sampleId] = ok
    }

    /** Whether every expected sample has answered, however it answered. */
    fun loaded(): Boolean = answers.keys.containsAll(expected)

    /** Whether this one is there to play: answered, and answered well. */
    fun playable(sampleId: Int): Boolean = answers[sampleId] == true
}
