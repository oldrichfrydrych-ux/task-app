package cz.olda.tasks.sound

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Writes the app's sounds as WAV files from the numbers in the Zvukový profil design.
 *
 * It lives in the test source set because that is the only place this project can run Kotlin on the
 * PC: there is no ffmpeg, no oggenc and no Python here, which is also why these are WAV rather than
 * the design's .ogg. Nothing in the app depends on this file; it depends on nothing of the app's.
 *
 * Run it with `gradlew.bat generateSounds`, not as part of the test suite - [ToneGeneratorWriter]
 * is the entry point and the suite excludes it, so a normal build never rewrites files that are
 * committed. What the output has to look like is pinned by `ToneGeneratorTest`.
 *
 * To retune a sound, change its numbers in [SOUNDS] and run the task again.
 */
object ToneGenerator {

    const val RATE = 44_100

    /** D major pentatonic, the one key every sound is drawn from. */
    private const val D5 = 587.33
    private const val FS5 = 739.99
    private const val A5 = 880.0
    private const val D6 = 1174.66
    private const val E6 = 1318.51
    private const val A6 = 1760.0

    /**
     * What the streak climbs. Each further completion within four seconds plays the next of these
     * as its second note; `snd_done_0` to `snd_done_4` are the five files that holds.
     */
    private val STEP = listOf(D6, E6, 1479.98, A6, 1975.53)

    /**
     * [master] is per sound and not one constant, because the reminder has to carry across a room
     * on a notification channel while the work sounds must sit well under the phone's own
     * notifications. 0.5 is the browser board's master; the reminder keeps nearly all of its level.
     */
    data class Sound(val master: Double, val events: List<Event>)

    sealed interface Event {
        val at: Double
        val length: Double
    }

    /** A soft struck tone: the fundamental plus three quiet partials, each decaying faster. */
    data class Mallet(
        override val at: Double,
        val freq: Double,
        override val length: Double,
        val level: Double,
    ) : Event

    /** Longer and more metallic, for the tail of a finished day or a reminder. */
    data class Bell(
        override val at: Double,
        val freq: Double,
        override val length: Double,
        val level: Double,
    ) : Event

    /** One tone sliding from [freq] to [to] over [slide], then holding. Up is forward, down is back. */
    data class Glide(
        override val at: Double,
        val freq: Double,
        val to: Double,
        val slide: Double,
        override val length: Double,
        val level: Double,
    ) : Event

    /**
     * A soft held tone that swells in: a sine plus a triangle [PAD_DETUNE] sharper, so the two beat
     * slowly. The design's "pad", the one kind with an attack of its own - [attack] seconds to the
     * peak, then the usual decay over the rest of [length].
     */
    data class Pad(
        override val at: Double,
        val freq: Double,
        override val length: Double,
        val level: Double,
        val attack: Double,
    ) : Event

    /** A filtered click, under a tone rather than on its own. */
    data class Noise(
        override val at: Double,
        override val length: Double,
        val level: Double,
        val cutoff: Double,
    ) : Event

    private val MALLET_PARTIALS = listOf(
        Triple(1.0, 1.0, 1.0),
        Triple(2.0, 0.2, 0.5),
        Triple(3.0, 0.07, 0.33),
        Triple(4.0, 0.03, 0.25),
    )

    private val BELL_PARTIALS = listOf(
        Triple(1.0, 1.0, 1.0),
        Triple(2.76, 0.22, 0.45),
        Triple(5.4, 0.07, 0.25),
        Triple(0.5, 0.12, 0.8),
    )

    /** The pad's second partial, as a multiple of the first: sound-profile.html line 178. */
    private const val PAD_DETUNE = 1.003

    /** Each of the pad's two partials peaks at this fraction of the event's level (same line). */
    private const val PAD_PARTIAL = 0.22

    private const val WORK = 0.5
    private const val REMINDER = 0.9

    val SOUNDS: Map<String, Sound> = buildMap {
        // Up is forward: the ring fills and two notes rise. The second note is the streak's step.
        STEP.forEachIndexed { step, second ->
            put(
                "done_$step",
                Sound(
                    WORK,
                    listOf(
                        Mallet(at = 0.0, freq = A5, length = 0.22, level = 0.9),
                        Mallet(at = 0.07, freq = second, length = 0.3, level = 0.8),
                    ),
                ),
            )
        }
        // The whole day, so it may take its time: three steps and a bell.
        put(
            "day_done",
            Sound(
                WORK,
                listOf(
                    Mallet(at = 0.0, freq = D5, length = 0.25, level = 0.7),
                    Mallet(at = 0.07, freq = FS5, length = 0.25, level = 0.7),
                    Mallet(at = 0.14, freq = A5, length = 0.28, level = 0.7),
                    Bell(at = 0.21, freq = D6, length = 0.9, level = 0.6),
                ),
            ),
        )
        // A task landing in the list: one short rise, nothing to wait for.
        put(
            "add",
            Sound(WORK, listOf(Glide(at = 0.0, freq = D5, to = A5, slide = 0.07, length = 0.15, level = 0.6))),
        )
        // Down is back, the same two notes as done the other way round.
        put(
            "undo",
            Sound(
                WORK,
                listOf(
                    Mallet(at = 0.0, freq = D6, length = 0.16, level = 0.5),
                    Mallet(at = 0.06, freq = A5, length = 0.2, level = 0.45),
                ),
            ),
        )
        // Lower than anything else here, and the only sound that falls that far.
        put(
            "delete",
            Sound(
                WORK,
                listOf(
                    Glide(at = 0.0, freq = 220.0, to = 110.0, slide = 0.1, length = 0.17, level = 0.8),
                    Noise(at = 0.0, length = 0.05, level = 0.22, cutoff = 900.0),
                ),
            ),
        )
        // A block settling into a free slot: as short as the movement itself.
        put(
            "drop",
            Sound(
                WORK,
                listOf(
                    Mallet(at = 0.0, freq = A6, length = 0.045, level = 0.45),
                    Noise(at = 0.0, length = 0.02, level = 0.12, cutoff = 3000.0),
                ),
            ),
        )
        // The one sound that arrives on its own, and the only one that has to be heard from
        // another room. Hence [REMINDER] rather than [WORK].
        put(
            "reminder",
            Sound(
                REMINDER,
                listOf(
                    Mallet(at = 0.0, freq = A5, length = 0.35, level = 0.8),
                    Mallet(at = 0.13, freq = D6, length = 0.35, level = 0.8),
                    Mallet(at = 0.26, freq = A5, length = 0.3, level = 0.7),
                    Bell(at = 0.4, freq = E6, length = 0.85, level = 0.65),
                ),
            ),
        )
        // The three focus sounds, from sound-profile.html lines 134-136, numbers untouched. The start is
        // [WORK] because the app plays it itself; the other two ride notification channels, with the
        // screen off, so they carry like the reminder does.
        put(
            "focus_start",
            Sound(
                WORK,
                listOf(
                    Pad(at = 0.0, freq = D5, length = 0.9, level = 0.45, attack = 0.25),
                    Pad(at = 0.08, freq = A5, length = 0.9, level = 0.32, attack = 0.25),
                ),
            ),
        )
        put(
            "focus_end",
            Sound(
                REMINDER,
                listOf(
                    Bell(at = 0.0, freq = A5, length = 2.0, level = 0.55),
                    Bell(at = 0.03, freq = D6, length = 2.2, level = 0.4),
                ),
            ),
        )
        put(
            "break_end",
            Sound(
                REMINDER,
                listOf(
                    Mallet(at = 0.0, freq = A5, length = 0.2, level = 0.6),
                    Mallet(at = 0.16, freq = A5, length = 0.2, level = 0.6),
                    Bell(at = 0.32, freq = E6, length = 0.7, level = 0.55),
                ),
            ),
        )
    }

    fun render(sound: Sound): DoubleArray {
        val length = sound.events.maxOf { it.at + it.length }
        val buffer = DoubleArray((length * RATE).toInt() + 1)
        // Fixed seed, so the same numbers always give the same file.
        val random = Random(7)
        for (event in sound.events) {
            when (event) {
                is Mallet -> partials(buffer, event.at, event.freq, event.length, event.level, MALLET_PARTIALS)
                is Bell -> partials(buffer, event.at, event.freq, event.length, event.level, BELL_PARTIALS)
                is Glide -> glide(buffer, event)
                is Noise -> noise(buffer, event, random)
                is Pad -> pad(buffer, event)
            }
        }
        for (i in buffer.indices) buffer[i] *= sound.master
        return buffer
    }

    /** 16-bit mono PCM, the plainest thing `SoundPool` will take. */
    fun wav(samples: DoubleArray): ByteArray {
        val data = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val value = (samples[i].coerceIn(-1.0, 1.0) * 32_767).toInt()
            data[i * 2] = (value and 0xFF).toByte()
            data[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        val out = ByteArrayOutputStream()
        fun ascii(text: String) = out.write(text.toByteArray(Charsets.US_ASCII))
        fun int32(value: Int) = out.write(
            byteArrayOf(
                (value and 0xFF).toByte(),
                ((value shr 8) and 0xFF).toByte(),
                ((value shr 16) and 0xFF).toByte(),
                ((value shr 24) and 0xFF).toByte(),
            )
        )
        fun int16(value: Int) = out.write(byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte()))
        ascii("RIFF"); int32(36 + data.size); ascii("WAVE")
        ascii("fmt "); int32(16); int16(1); int16(1)
        int32(RATE); int32(RATE * 2); int16(2); int16(16)
        ascii("data"); int32(data.size)
        out.write(data)
        return out.toByteArray()
    }

    /** Writes every sound as `snd_<name>.wav` and reports each one's peak, so clipping is visible. */
    fun writeAll(directory: File): Int {
        directory.mkdirs()
        for ((name, sound) in SOUNDS) {
            val samples = render(sound)
            File(directory, "snd_$name.wav").writeBytes(wav(samples))
            val peak = samples.maxOf { abs(it) }
            println("snd_$name.wav  ${samples.size * 2 / 1024} kB  peak ${"%.3f".format(peak)}")
        }
        return SOUNDS.size
    }

    private fun partials(
        buffer: DoubleArray,
        at: Double,
        freq: Double,
        length: Double,
        level: Double,
        partials: List<Triple<Double, Double, Double>>,
    ) {
        for ((multiple, amount, decay) in partials) {
            tone(buffer, at, length * decay, level * amount * 0.3, attack = 0.004) { freq * multiple }
        }
    }

    /**
     * Sine plus triangle. The triangle is the closed form, 2/pi * asin(sin x), not a sum of odd
     * harmonics: it is exact, and the band-limiting an additive one buys matters only for notes
     * whose harmonics would pass 22 kHz, which D5 and A5 never do.
     */
    private fun pad(buffer: DoubleArray, event: Pad) {
        val peak = event.level * PAD_PARTIAL
        tone(buffer, event.at, event.length, peak, attack = event.attack) { event.freq }
        tone(buffer, event.at, event.length, peak, attack = event.attack, shape = ::triangle) {
            event.freq * PAD_DETUNE
        }
    }

    private fun triangle(phase: Double): Double = 2 / PI * asin(sin(phase))

    private fun glide(buffer: DoubleArray, event: Glide) {
        tone(buffer, event.at, event.length, event.level * 0.3, attack = 0.003) { x ->
            if (x >= event.slide) event.to else event.freq * (event.to / event.freq).pow(x / event.slide)
        }
    }

    /**
     * One sine, its frequency read per sample from [freqAt] so a glide can bend, under a
     * 0.0001-floored exponential decay - the envelope shape the design's browser board uses.
     */
    private inline fun tone(
        buffer: DoubleArray,
        at: Double,
        length: Double,
        peak: Double,
        attack: Double,
        shape: (Double) -> Double = { sin(it) },
        freqAt: (Double) -> Double,
    ) {
        val start = (at * RATE).toInt()
        val samples = (length * RATE).toInt()
        if (samples <= 0) return
        val floor = 0.0001
        var phase = 0.0
        for (i in 0 until samples) {
            val index = start + i
            if (index >= buffer.size) break
            val x = i.toDouble() / RATE
            val gain = if (x < attack) {
                floor + (peak - floor) * (x / attack)
            } else {
                peak * (floor / peak).pow((x - attack) / (length - attack))
            }
            buffer[index] += shape(phase) * gain
            phase += 2 * PI * freqAt(x) / RATE
        }
    }

    /** White noise through a one-pole lowpass: enough for a click of twenty to fifty milliseconds. */
    private fun noise(buffer: DoubleArray, event: Noise, random: Random) {
        val start = (event.at * RATE).toInt()
        val samples = (event.length * RATE).toInt()
        val alpha = 1.0 - exp(-2.0 * PI * event.cutoff / RATE)
        val floor = 0.0001
        val attack = 0.002
        var last = 0.0
        for (i in 0 until samples) {
            val index = start + i
            if (index >= buffer.size) break
            val x = i.toDouble() / RATE
            last += alpha * ((random.nextDouble() * 2 - 1) - last)
            val gain = if (x < attack) {
                floor + (event.level - floor) * (x / attack)
            } else {
                event.level * (floor / event.level).pow((x - attack) / (event.length - attack))
            }
            buffer[index] += last * gain
        }
    }
}
