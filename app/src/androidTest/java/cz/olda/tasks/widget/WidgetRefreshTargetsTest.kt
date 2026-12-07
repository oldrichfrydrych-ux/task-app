package cz.olda.tasks.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * That nothing is left off the list the app pokes.
 *
 * A widget missing from [WIDGET_PROVIDERS] has no symptom at all until Olda looks at his home
 * screen days later and the count is yesterday's: it draws correctly when placed, and then simply
 * never hears that anything changed. So the manifest is the authority and this compares the list
 * against it, which also means a widget added in some later phase fails here on the day it is
 * written rather than quietly going stale.
 */
@RunWith(AndroidJUnit4::class)
class WidgetRefreshTargetsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun everyWidgetDeclaredInTheManifestIsInTheProviderList() {
        val declared = context.packageManager
            .queryBroadcastReceivers(
                Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName),
                0,
            )
            .map { it.activityInfo.name }
            .toSortedSet()

        assertEquals(declared, WIDGET_PROVIDERS.map { it.name }.toSortedSet())
    }
}
