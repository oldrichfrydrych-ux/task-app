package cz.olda.tasks.platform

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.data.focus.QuietRestore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two interruption-filter numbers `QuietRestore` copies, against Android's real ones.
 *
 * `data/` may not import `android.*`, so the constants are written out there by hand - and nothing
 * checked them, even though `QuietRestore`'s own comment said something did. If they ever drift,
 * quiet mode decides "may I engage" and "what do I put back" against the wrong filter, silently,
 * on a feature whose whole job is not to eat a call he needed.
 *
 * Needs no Do Not Disturb access, which is why it is here and not in `QuietModeTest` - every test
 * there is skipped on his phone.
 */
@RunWith(AndroidJUnit4::class)
class QuietFiltersTest {

    @Test
    fun theCopiedFilterConstantsAreAndroidsOwn() {
        assertEquals(
            "QuietRestore.FILTER_ALL is no longer Android's INTERRUPTION_FILTER_ALL",
            NotificationManager.INTERRUPTION_FILTER_ALL,
            QuietRestore.FILTER_ALL,
        )
        assertEquals(
            "QuietRestore.FILTER_PRIORITY is no longer Android's INTERRUPTION_FILTER_PRIORITY",
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            QuietRestore.FILTER_PRIORITY,
        )
    }
}
