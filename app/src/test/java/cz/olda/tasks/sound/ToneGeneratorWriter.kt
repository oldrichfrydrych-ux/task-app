package cz.olda.tasks.sound

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The entry point of `gradlew.bat generateSounds`, and the only thing that task runs.
 *
 * It is shaped as a test because that is how Gradle will run a class on the JVM with the module's
 * classpath; `testDebugUnitTest` excludes it by name, so the suite never rewrites the committed
 * files. See `app/build.gradle.kts`.
 */
class ToneGeneratorWriter {

    @Test
    fun writeTheSoundsIntoResRaw() {
        val directory = resRaw()
        val written = ToneGenerator.writeAll(directory)
        assertEquals(14, written)
        println("Wrote $written sounds to $directory")
    }
}
