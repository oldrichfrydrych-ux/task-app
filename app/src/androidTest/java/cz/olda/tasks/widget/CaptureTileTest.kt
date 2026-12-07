package cz.olda.tasks.widget

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The quick-settings tile.
 *
 * A `TileService` cannot be driven from a test - only the system's quick settings panel can click
 * it - so this asserts the two things that can actually be wrong: whether Android will ever offer
 * the tile at all, and what the tap does when it comes.
 */
@RunWith(AndroidJUnit4::class)
class CaptureTileTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /**
     * Declared, exported, and guarded by the system-only permission. Without the permission any
     * app could bind the service; without the filter the tile never appears in the panel for Olda
     * to drag out, and nothing in the app would look broken.
     */
    @Test
    fun theTileIsDeclaredWithTheSystemOnlyPermission() {
        val declared = context.packageManager.queryIntentServices(
            Intent("android.service.quicksettings.action.QS_TILE").setPackage(context.packageName),
            0,
        )

        val tile = declared.firstOrNull { it.serviceInfo.name == CaptureTile::class.java.name }
        assertNotNull("the tile must be declared, or the panel will never offer it", tile)
        assertEquals(
            "android.permission.BIND_QUICK_SETTINGS_TILE",
            tile!!.serviceInfo.permission,
        )
        assertTrue("only the system binds it, so it has to be exported", tile.serviceInfo.exported)
    }

    /** The same door the widget uses: an empty sheet, nothing seeded, no list pinned. */
    @Test
    fun theTileOpensTheSameDoorAsTheWidget() {
        val intent = captureIntent(context)

        assertTrue(intent.opensQuickAdd())
        assertNull(intent.captureTitle())
        assertNull(intent.captureNote())
        assertNull(intent.pinnedList())
    }
}
