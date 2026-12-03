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
