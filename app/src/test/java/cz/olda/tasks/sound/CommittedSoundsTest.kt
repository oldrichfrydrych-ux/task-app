package cz.olda.tasks.sound

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one thing that can go wrong with sounds that are generated but committed: the numbers and
 * the files drifting apart.
 *
 * `ToneGeneratorTest` checks the shape of what `render` produces. What the app actually plays is
 * the committed bytes in `res/raw`, and nothing connected the two - so changing a frequency and
 * forgetting `gradlew.bat generateSounds` left every test green, shipped a release, and played the
 * old tone. This is the check that says "you have not run the generator".
 *
 * If it fails, the fix is one command: `gradlew.bat generateSounds`.
 */
class CommittedSoundsTest {

    @Test
    fun everySoundInResRawIsWhatTheGeneratorNowProduces() {
        val directory = resRaw()
        val stale = ToneGenerator.SOUNDS.keys.filter { name ->
            val file = File(directory, "snd_$name.wav")
            !file.isFile || !file.readBytes().contentEquals(
                ToneGenerator.wav(ToneGenerator.render(ToneGenerator.SOUNDS.getValue(name))),
            )
        }
        assertEquals(
            "these sounds no longer match the generator - run: gradlew.bat generateSounds",
            emptyList<String>(),
            stale,
        )
    }

    /** And nothing is left behind that the generator no longer knows about. */
    @Test
    fun resRawHoldsNoSoundTheGeneratorDoesNotMake() {
        val expected = ToneGenerator.SOUNDS.keys.map { "snd_$it.wav" }.toSet()
        val found = resRaw().listFiles { file -> file.name.startsWith("snd_") }
            .orEmpty()
            .map { it.name }
            .toSet()
        assertTrue("res/raw is empty, so the committed files are missing", found.isNotEmpty())
        assertEquals(expected, found)
    }
}
