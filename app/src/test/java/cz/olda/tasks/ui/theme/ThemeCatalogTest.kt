package cz.olda.tasks.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The five built-in themes, and the promise that none of them is unreadable.
 *
 * Every value in `ThemeCatalog` came from `docs/superpowers/specs/2026-11-30-theming-design.md`,
 * where it was checked with these same ratios before it was written down. This test is what stops
 * the sixth theme, or a tweak to one of the five, from quietly going under 4.5:1.
 */
class ThemeCatalogTest {

    private val halves: List<Pair<String, AppPalette>> = ThemeCatalog.builtIn.flatMap { (id, theme) ->
        listOf("${id.key} light" to theme.light, "${id.key} dark" to theme.dark)
    }

    @Test
    fun fiveThemesEachWithTwoHalves() {
        assertEquals(5, ThemeCatalog.builtIn.size)
        assertEquals(10, halves.size)
        assertNull(ThemeCatalog.builtIn[ThemeId.Custom])
    }

    @Test
    fun everyHalfKeepsBodyTextReadable() {
        halves.forEach { (name, p) ->
            assertTrue("$name ink on paper", contrastRatio(p.ink, p.paper) >= 4.5f)
            assertTrue("$name ink on card", contrastRatio(p.ink, p.card) >= 4.5f)
            assertTrue("$name quietInk on paper", contrastRatio(p.quietInk, p.paper) >= 4.5f)
            assertTrue("$name quietInk on card", contrastRatio(p.quietInk, p.card) >= 4.5f)
            assertTrue("$name nowLineText on paper", contrastRatio(p.nowLineText, p.paper) >= 4.5f)
            assertTrue("$name error on paper", contrastRatio(p.error, p.paper) >= 4.5f)
            assertTrue("$name error on card", contrastRatio(p.error, p.card) >= 4.5f)
            assertTrue("$name onBar on bar", contrastRatio(p.onBar, p.bar) >= 4.5f)
        }
    }

    /** The `+` glyph and the unselected tab icons are large, so 3:1 is their bar. */
    @Test
    fun everyHalfKeepsLargeGlyphsReadable() {
        halves.forEach { (name, p) ->
            assertTrue("$name onAccent on accent", contrastRatio(p.onAccent, p.accent) >= 3.0f)
            assertTrue("$name onBarUnselected on bar", contrastRatio(p.onBarUnselected, p.bar) >= 3.0f)
        }
    }

    @Test
    fun paperIsTheLookTheAppAlreadyHas() {
        val paper = ThemeCatalog.builtIn.getValue(ThemeId.Paper)
        assertEquals(Color(0xFFFAF7F3), paper.light.paper)
        assertEquals(Color(0xFF1F1B17), paper.light.ink)
        assertEquals(Color(0xFFE2502A), paper.light.accent)
        assertEquals(Color(0xFFFFFFFF), paper.light.onAccent)
        assertEquals(Color(0xFF1A1714), paper.dark.paper)
        assertEquals(Color(0xFF24201C), paper.dark.card)
    }

    @Test
    fun carbonIsDarkInBothHalves() {
        val carbon = ThemeCatalog.builtIn.getValue(ThemeId.Carbon)
        assertTrue(carbon.light.darkHalf)
        assertTrue(carbon.dark.darkHalf)
    }

    @Test
    fun theOtherFourAreLightInTheirLightHalf() {
        (ThemeCatalog.builtIn - ThemeId.Carbon).forEach { (id, theme) ->
            assertFalse(id.key, theme.light.darkHalf)
            assertTrue(id.key, theme.dark.darkHalf)
        }
    }

    @Test
    fun anUnknownKeyIsPaper() {
        assertEquals(ThemeId.Sepia, ThemeId.fromKey("sepia"))
        assertEquals(ThemeId.Paper, ThemeId.fromKey("burgundy"))
        assertEquals(ThemeId.Paper, ThemeId.fromKey(null))
    }
}
