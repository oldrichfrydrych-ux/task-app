package cz.olda.tasks

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a process start costs when nobody is looking at a screen.
 *
 * `TasksApplication.onCreate` runs on **every** process start - a widget broadcast included - and
 * building the player there means a `SoundPool` and twelve `load` calls before the widget's
 * `onUpdate` is ever reached. The deadline `goAsync()` was meant to protect is spent before the
 * work begins. So the pre-warm belongs to the app being opened, not to the process existing.
 *
 * The container here is built against a database name of its own, never `tasks.db`.
 */
@RunWith(AndroidJUnit4::class)
class SoundPrewarmTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun aFreshContainerHasNotBuiltThePlayer() {
        val container = AppContainer(context, dbName = "prewarm-test.db")

        assertFalse(container.soundsPrewarmed)
    }

    @Test
    fun prewarmingBuildsIt() {
        val container = AppContainer(context, dbName = "prewarm-test.db")

        container.prewarmSounds()

        assertTrue(container.soundsPrewarmed)
    }

    /** The app being opened is what pays for it, because that is who is about to tick something. */
    @Test
    fun openingTheAppPrewarmsTheSounds() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val app = context as TasksApplication
            assertTrue(app.container.soundsPrewarmed)
        }
    }
}
