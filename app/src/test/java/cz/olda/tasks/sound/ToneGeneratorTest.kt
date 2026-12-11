package cz.olda.tasks.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The generator writes files that ship in the app, so what is checked here is the shape of what
 * comes out: a header Android will accept, a tone that dies away rather than cutting off, the five
 * streak steps climbing, and a reminder loud enough to carry on a notification channel.
 */
class ToneGeneratorTest {

    @Test
    fun aMalletIsSixteenBitMonoAt44100WithARiffHeader() {
        val bytes = ToneGenerator.wav(ToneGenerator.render(sound("done_0")))
        assertEquals("RIFF", bytes.ascii(0, 4))
        assertEquals("WAVE", bytes.ascii(8, 4))
        assertEquals("fmt ", bytes.ascii(12, 4))
        assertEquals(1, bytes.le16(20))
        assertEquals(1, bytes.le16(22))
        assertEquals(44_100, bytes.le32(24))
        assertEquals(16, bytes.le16(34))
        assertEquals("data", bytes.ascii(36, 4))
        assertEquals(bytes.size - 44, bytes.le32(40))
    }

    @Test
    fun aMalletDecays_itsLastTenthIsQuieterThanItsFirstTenth() {
        val samples = ToneGenerator.render(sound("done_0"))
        val tenth = samples.size / 10
        val opening = samples.take(tenth).maxOf { kotlin.math.abs(it) }
        val closing = samples.takeLast(tenth).maxOf { kotlin.math.abs(it) }
        assertTrue("opening $opening should be louder than closing $closing", closing < opening)
    }

    @Test
    fun theFiveDoneStepsRiseInPitch_eachSecondNoteHigherThanTheLast() {
        // After 0.22 s the first mallet has ended, so what is left is the step's own note alone.
        val from = (0.22 * ToneGenerator.RATE).toInt()
        val crossings = (0..4).map { step -> zeroCrossings(ToneGenerator.render(sound("done_$step")), from) }
        for ((lower, higher) in crossings.zipWithNext()) {
            assertTrue("$crossings should climb", higher > lower)
        }
    }

    @Test
    fun theReminderIsLouderThanTheWorkSounds_itsPeakIsAboveSndDoneZerosPeak() {
        val reminder = ToneGenerator.render(sound("reminder")).maxOf { kotlin.math.abs(it) }
        val done = ToneGenerator.render(sound("done_0")).maxOf { kotlin.math.abs(it) }
        assertTrue("reminder $reminder should be louder than done $done", reminder > done)
    }

    @Test
    fun aPadSwellsOverItsAttack_quietAtFirstAndLoudestNearTheAttackTime() {
        val pad = ToneGenerator.Sound(1.0, listOf(ToneGenerator.Pad(0.0, 587.33, 0.9, 1.0, attack = 0.25)))
        val samples = ToneGenerator.render(pad)
        val peak = samples.maxOf { kotlin.math.abs(it) }
        val first10ms = samples.take(441).maxOf { kotlin.math.abs(it) }
        assertTrue("the first 10 ms ($first10ms) should be nearly silent against $peak", first10ms < peak * 0.2)
        // Compared by RMS, not by the highest sample: the two partials beat, so the loudest single
        // sample is not where the envelope peaks.
        val atAttack = rms(samples, 0.2, 0.3)
        assertTrue("swelling: 0-30 ms is ${rms(samples, 0.0, 0.03)} against $atAttack at the attack", rms(samples, 0.0, 0.03) < atAttack / 3)
        assertTrue("decaying: the attack's $atAttack against ${rms(samples, 0.8, 0.9)} at the end", rms(samples, 0.8, 0.9) < atAttack / 3)
        val last10ms = samples.takeLast(441).maxOf { kotlin.math.abs(it) }
        assertTrue("and it dies away afterwards", last10ms < peak * 0.01)
    }

    @Test
    fun aPadIsASineWithATriangleDetunedByThreeThousandths() {
        // 1000 Hz so the two partials sit 3 Hz apart, which a one-second window can tell from 10 Hz.
        val pad = ToneGenerator.Sound(1.0, listOf(ToneGenerator.Pad(0.0, 1000.0, 1.0, 1.0, attack = 0.01)))
        val samples = ToneGenerator.render(pad)
        val sine = power(samples, 1000.0)
        val triangle = power(samples, 1003.0)
        val wrongTriangle = power(samples, 1010.0)
        assertTrue("sine at f: $sine vs a wrong detune $wrongTriangle", sine > wrongTriangle * 5)
        assertTrue("triangle at f x 1.003: $triangle vs a wrong detune $wrongTriangle", triangle > wrongTriangle * 5)
        // A triangle has odd harmonics (a sine has none): the third is the tell, 1/9 of the amplitude.
        assertTrue("no triangle third harmonic", power(samples, 3009.0) > power(samples, 3500.0) * 20)
        // And the third harmonic of a triangle detuned by 1.003 sits at 3009 Hz, not at 3000: only a real
        // detune puts the energy there. This is the line that fails if the detune is 1.0.
        assertTrue(
            "third harmonic at 3009 (${power(samples, 3009.0)}) should beat 3000 (${power(samples, 3000.0)})",
            power(samples, 3009.0) > power(samples, 3000.0),
        )
    }

    @Test
    fun aPadsTwoPartialsEachPeakAtPointTwoTwoOfItsLevel() {
        // Just after the 10 ms attack the sine and the triangle are still nearly in phase, so the sum
        // reaches almost twice one partial: 2 x 0.22 = 0.44, less a little decay. 0.3 would read 0.6.
        val pad = ToneGenerator.Sound(1.0, listOf(ToneGenerator.Pad(0.0, 1000.0, 1.0, 1.0, attack = 0.01)))
        val samples = ToneGenerator.render(pad)
        val peak = (441 * 8 / 10 until 441 * 2).maxOf { kotlin.math.abs(samples[it]) }
        assertTrue("peak $peak should be near 0.44 (two partials at 0.22)", peak in 0.37..0.44)
    }

    @Test
    fun theThreeFocusSoundsAreTheOnesTheOwnerApproved() {
        val start = sound("focus_start").events
        assertEquals(
            listOf(
                ToneGenerator.Pad(0.0, 587.33, 0.9, 0.45, attack = 0.25),
                ToneGenerator.Pad(0.08, 880.0, 0.9, 0.32, attack = 0.25),
            ),
            start,
        )
        assertEquals(
            listOf(
                ToneGenerator.Bell(0.0, 880.0, 2.0, 0.55),
                ToneGenerator.Bell(0.03, 1174.66, 2.2, 0.4),
            ),
            sound("focus_end").events,
        )
        assertEquals(
            listOf(
                ToneGenerator.Mallet(0.0, 880.0, 0.2, 0.6),
                ToneGenerator.Mallet(0.16, 880.0, 0.2, 0.6),
                ToneGenerator.Bell(0.32, 1318.51, 0.7, 0.55),
            ),
            sound("break_end").events,
        )
    }

    @Test
    fun noFocusSoundClips() {
        for (name in listOf("focus_start", "focus_end", "break_end")) {
            val peak = ToneGenerator.render(sound(name)).maxOf { kotlin.math.abs(it) }
            assertTrue("$name peaks at $peak", peak in 0.02..0.99)
        }
    }

    private fun rms(samples: DoubleArray, from: Double, to: Double): Double {
        val range = (from * ToneGenerator.RATE).toInt() until (to * ToneGenerator.RATE).toInt()
        return kotlin.math.sqrt(range.sumOf { samples[it] * samples[it] } / range.count())
    }

    /** Energy at one frequency, by direct correlation. */
    private fun power(samples: DoubleArray, hz: Double): Double {
        var re = 0.0
        var im = 0.0
        for (i in samples.indices) {
            val phase = 2 * Math.PI * hz * i / ToneGenerator.RATE
            re += samples[i] * kotlin.math.cos(phase)
            im += samples[i] * kotlin.math.sin(phase)
        }
        return re * re + im * im
    }

    private fun sound(name: String) = ToneGenerator.SOUNDS.getValue(name)

    private fun zeroCrossings(samples: DoubleArray, from: Int): Int =
        (from + 1 until samples.size).count { i ->
            (samples[i - 1] < 0 && samples[i] >= 0) || (samples[i - 1] >= 0 && samples[i] < 0)
        }

    private fun ByteArray.ascii(at: Int, length: Int) =
        String(this, at, length, Charsets.US_ASCII)

    private fun ByteArray.le16(at: Int) =
        (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

    private fun ByteArray.le32(at: Int) =
        (this[at].toInt() and 0xFF) or
            ((this[at + 1].toInt() and 0xFF) shl 8) or
            ((this[at + 2].toInt() and 0xFF) shl 16) or
            ((this[at + 3].toInt() and 0xFF) shl 24)
}
