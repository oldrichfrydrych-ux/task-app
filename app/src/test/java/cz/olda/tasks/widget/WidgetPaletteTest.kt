package cz.olda.tasks.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import cz.olda.tasks.ui.theme.AppPalette
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.contrastRatio
import cz.olda.tasks.ui.theme.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the widgets' parts are made of, and that the words on them can be read.
 *
 * `RemoteViews` wants `Int` colours, so the widget cannot hold an [AppPalette] - but it must not
 * hold hex values of its own either, or a theme change would leave the home screen behind. This
 * is the one mapping between the two, and it runs without a phone: Compose's `Color` is a value
 * class and `contrastRatio` is arithmetic.
 *
 * `ThemeCatalogTest` already proves ink-on-paper for all ten halves. This proves the *widget's*
 * pairs, which is a different promise: a later hand mapping the pill's words to `quietInk` would
 * pass that test and fail this one.
 */
class WidgetPaletteTest {

    private val halves: List<Pair<String, AppPalette>> = ThemeCatalog.builtIn.flatMap { (id, theme) ->
        listOf("${id.key} light" to theme.light, "${id.key} dark" to theme.dark)
    }

    @Test
    fun thePartsMapToTheRolesTheSpecNames() {
        val paper = ThemeCatalog.builtIn.getValue(ThemeId.Paper).light
        val widget = widgetPaletteOf(paper)

        assertEquals("ground is the paper", paper.paper.toArgb(), widget.ground)
        assertEquals("the ink is the ink", paper.ink.toArgb(), widget.ink)
        assertEquals("the pill is the ink", paper.ink.toArgb(), widget.pill)
        assertEquals("the words in the pill are the paper", paper.paper.toArgb(), widget.onPill)
        assertEquals("the circle is the accent", paper.accent.toArgb(), widget.accent)
        assertEquals("the + on the circle is onAccent", paper.onAccent.toArgb(), widget.onAccent)
        assertEquals("the quiet words are quietInk", paper.quietInk.toArgb(), widget.quietInk)
        assertEquals("the hairlines are lines", paper.lines.toArgb(), widget.lines)
        // The drawing Olda approved on 3 December has a #1F1B17 pill. That is this half's ink, so
        // the widget reproduces the design rather than repeating its hex somewhere new.
        assertEquals("the approved pill colour", Color(0xFF1F1B17).toArgb(), widget.pill)
    }

    @Test
    fun theWordsInThePillAreReadableInEveryBuiltInThemeAndBothHalves() {
        halves.forEach { (name, palette) ->
            val widget = widgetPaletteOf(palette)
            assertTrue(
                "$name onPill on pill",
                contrastRatio(Color(widget.onPill), Color(widget.pill)) >= 4.5f,
            )
        }
    }

    @Test
    fun theQuietInkIsReadableOnTheGround() {
        halves.forEach { (name, palette) ->
            val widget = widgetPaletteOf(palette)
            assertTrue(
                "$name quietInk on ground",
                contrastRatio(Color(widget.quietInk), Color(widget.ground)) >= 4.5f,
            )
            // The Inbox widget's titles sit straight on the ground, which is a different pair
            // from the pill's words above.
            assertTrue(
                "$name ink on ground",
                contrastRatio(Color(widget.ink), Color(widget.ground)) >= 4.5f,
            )
            // A large glyph, so 3:1 is its bar - the same rule the bottom bar's + goes by.
            assertTrue(
                "$name + on its circle",
                contrastRatio(Color(widget.onAccent), Color(widget.accent)) >= 3.0f,
            )
        }
    }

    @Test
    fun aHalfWhoseOwnPaperIsDarkReportsDarkHalfWhateverTheSystemSays() {
        val carbon = ThemeCatalog.builtIn.getValue(ThemeId.Carbon)
        val paper = ThemeCatalog.builtIn.getValue(ThemeId.Paper)

        assertTrue(
            "Carbon's light half is dark on purpose, and the widget must know it",
            widgetPaletteOf(carbon.light).darkHalf,
        )
        assertFalse("Paper's light half is not", widgetPaletteOf(paper.light).darkHalf)
    }

    /**
     * The Inbox widget's dot. The list's own colour when there is one, and the accent when there
     * is not - a dot drawn in nothing at all would be a hole in the widget.
     */
    @Test
    fun theInboxDotIsTheListsColourAndFallsBackToTheAccent() {
        val widget = widgetPaletteOf(ThemeCatalog.paper.light)
        val blue = ListPalette[0].light

        assertEquals(blue.toArgb(), inboxDotColor(blue.toHex(), widget))
        assertEquals("no row to read", widget.accent, inboxDotColor(null, widget))
        assertEquals("a hex the app cannot read", widget.accent, inboxDotColor("rose", widget))
    }
}
