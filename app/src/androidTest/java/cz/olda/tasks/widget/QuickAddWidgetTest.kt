package cz.olda.tasks.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.R
import cz.olda.tasks.ui.theme.ThemeCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a launcher actually receives.
 *
 * `RemoteViews.apply` inflates the very view tree the home screen will show, which makes it the
 * one honest seam for a widget: everything after it - the `PendingIntent`, the launcher's own
 * process - is out of reach of a test. So the drawing is a function returning `RemoteViews`, and
 * this inflates it and reads the result.
 */
@RunWith(AndroidJUnit4::class)
class QuickAddWidgetTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val light = widgetPaletteOf(ThemeCatalog.paper.light)

    /**
     * Inflation has to happen on the main thread: a `TextView`'s own machinery wants a Looper, and
     * a test method does not run on one.
     */
    private fun inflate(from: Context = context, palette: WidgetPalette = light): View {
        var inflated: View? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val views = quickAddWidgetViews(from, appWidgetId = 7, palette = palette)
            inflated = views.apply(from, FrameLayout(from))
        }
        return inflated!!
    }

    private fun View.laidOutAt(widthDp: Int, heightDp: Int): View {
        val density = resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        val h = (heightDp * density).toInt()
        measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
        layout(0, 0, w, h)
        return this
    }

    /**
     * That the system read `quick_add_widget_info.xml` at all.
     *
     * A widget whose meta-data fails to parse is still a declared receiver: nothing in the app
     * looks wrong, the APK installs, and the only symptom is that the launcher's picker never
     * offers it, or offers it at a size no home screen can fit. This asks the system what it would
     * hand the launcher, which is the only place that answer lives.
     */
    @Test
    fun theLauncherIsOfferedTheWidgetWithItsOwnSizeAndLayout() {
        val info = AppWidgetManager.getInstance(context)
            .getInstalledProvidersForPackage(context.packageName, null)
            .firstOrNull { it.provider.className == QuickAddWidgetProvider::class.java.name }

        assertNotNull("the picker must be offered the widget at all", info)
        assertEquals(R.layout.widget_quick_add, info!!.initialLayout)
        assertTrue("a width no launcher can fit is a widget nobody can place", info.minWidth > 0)
        assertTrue(info.minHeight > 0)
    }

    @Test
    fun thePillCarriesTheAppsOwnHint() {
        val hint = inflate().findViewById<TextView>(R.id.widget_quick_add_hint)

        assertEquals(context.getString(R.string.quick_add_hint), hint.text.toString())
    }

    @Test
    fun thePillAndThePlusBothOpenTheSheet() {
        val view = inflate()

        assertTrue(
            "the pill must be tappable - its words are the invitation",
            view.findViewById<View>(R.id.widget_quick_add_pill).hasOnClickListeners(),
        )
        assertTrue(
            "the + must be tappable too",
            view.findViewById<View>(R.id.widget_quick_add_plus).hasOnClickListeners(),
        )
    }

    /**
     * Review Focus 4: a 4x1 widget can be as little as 40 dp tall, and Olda can double every text
     * size on the phone. The words must stay on one line and inside the pill, not wrap into a box
     * that cannot hold two lines or run out past its edge.
     */
    @Test
    fun theWordsSurviveTheLargestFontScale() {
        val huge = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { fontScale = 2f },
        )

        val view = inflate(from = huge).laidOutAt(widthDp = 372, heightDp = 40)
        val hint = view.findViewById<TextView>(R.id.widget_quick_add_hint)

        assertEquals("the hint must not wrap", 1, hint.lineCount)
        val drawn = hint.layout.getLineRight(0) - hint.layout.getLineLeft(0)
        assertTrue(
            "the hint is drawn $drawn px wide inside ${hint.measuredWidth} px",
            drawn <= hint.measuredWidth,
        )
    }

    /**
     * The widget belongs to the chosen theme's half, not to Android's idea of light and dark. A
     * `ColorFilter` has no public getter for its colour, so the evidence is the pixel itself -
     * which is also what Olda sees.
     */
    @Test
    fun theWidgetDrawsTheDarkHalfWhenTheHalfIsDark() {
        val dark = widgetPaletteOf(ThemeCatalog.paper.dark)

        val view = inflate(palette = dark).laidOutAt(widthDp = 372, heightDp = 56)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))

        // Well inside the card and away from the pill, so neither a rounded corner nor the pill's
        // own colour is what gets sampled.
        assertEquals(dark.ground, bitmap.getPixel(view.width / 2, 4))
    }
}
