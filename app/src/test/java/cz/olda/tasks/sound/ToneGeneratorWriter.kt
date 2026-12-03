package cz.olda.tasks.sound

import java.io.File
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
        assertEquals(11, written)
        println("Wrote $written sounds to $directory")
    }

    /** Gradle runs unit tests from the module directory, but do not count on it. */
    private fun resRaw(): File {
        val candidates = listOf("src/main/res/raw", "app/src/main/res/raw", "../app/src/main/res/raw")
        return candidates.map { File(it).absoluteFile }.firstOrNull { it.parentFile?.isDirectory == true }
            ?: error("Cannot find src/main/res from ${File(".").absolutePath}")
    }
}
