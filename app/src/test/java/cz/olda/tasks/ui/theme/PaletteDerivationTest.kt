package cz.olda.tasks.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `Theme.kt` used to name fourteen of Material's roles and let the library fill the other
 * thirty-five from its own baseline. That is invisible with one warm palette and fatal with five:
 * under Carbon the quick-add sheet would open near-white, with near-white text on it.
 *
 * These tests are the promise that a palette fills the whole scheme, and that every surface it
 * derives is one the app's own text can be read on.
 */
class PaletteDerivationTest {

    private val halves: List<Pair<String, AppPalette>> = ThemeCatalog.builtIn.flatMap { (id, theme) ->
        listOf("${id.key} light" to theme.light, "${id.key} dark" to theme.dark)
    }

    @Test
    fun theCoralButtonKeepsItsWhiteGlyph() {
        // White on the shipped coral is 3.88:1 — under 4.5, over 3.0, and the look Olda has.
        assertEquals(Color.White, onColorFor(Color(0xFFE2502A)))
    }

    @Test
    fun aLimeButtonGetsADarkGlyph() {
        assertEquals(NearBlack, onColorFor(Color(0xFFC9F24A)))
    }

    @Test
    fun sheetsAndDialogsKeepTheirTextReadable() {
        halves.forEach { (name, p) ->
            val scheme = materialSchemeFrom(p)
            listOf(
                "containerLowest" to scheme.surfaceContainerLowest,
                "containerLow" to scheme.surfaceContainerLow,
                "container" to scheme.surfaceContainer,
                "containerHigh" to scheme.surfaceContainerHigh,
                "containerHighest" to scheme.surfaceContainerHighest,
            ).forEach { (role, container) ->
                assertTrue("$name ink on $role", contrastRatio(scheme.onSurface, container) >= 4.5f)
            }
            assertTrue("$name onError", contrastRatio(scheme.onError, scheme.error) >= 4.5f)
            assertTrue("$name inverse", contrastRatio(scheme.inverseOnSurface, scheme.inverseSurface) >= 4.5f)
            assertTrue("$name onErrorContainer", contrastRatio(scheme.onErrorContainer, scheme.errorContainer) >= 4.5f)
        }
    }

    @Test
    fun theNamedRolesComeStraightFromThePalette() {
        val carbon = ThemeCatalog.builtIn.getValue(ThemeId.Carbon).light
        val scheme = materialSchemeFrom(carbon)
        assertEquals(carbon.paper, scheme.background)
        assertEquals(carbon.card, scheme.surface)
        assertEquals(carbon.ink, scheme.onBackground)
        assertEquals(carbon.ink, scheme.onSurface)
        assertEquals(carbon.quietInk, scheme.onSurfaceVariant)
        assertEquals(carbon.lines, scheme.outlineVariant)
        assertEquals(carbon.accent, scheme.primary)
        assertEquals(carbon.onAccent, scheme.onPrimary)
        assertEquals(carbon.error, scheme.error)
        assertEquals(carbon.nowLine, scheme.secondary)
        assertEquals(carbon.nowLineText, scheme.tertiary)
    }

    @Test
    fun paperStillProducesTheSchemeTheAppShipsWith() {
        val scheme = materialSchemeFrom(ThemeCatalog.paper.light)
        assertEquals(LightColorScheme.background, scheme.background)
        assertEquals(LightColorScheme.surface, scheme.surface)
        assertEquals(LightColorScheme.onBackground, scheme.onBackground)
        assertEquals(LightColorScheme.onSurfaceVariant, scheme.onSurfaceVariant)
        assertEquals(LightColorScheme.outlineVariant, scheme.outlineVariant)
        assertEquals(LightColorScheme.primary, scheme.primary)
        assertEquals(LightColorScheme.secondary, scheme.secondary)
        assertEquals(LightColorScheme.tertiary, scheme.tertiary)
    }

    @Test
    fun theBarKeepsItsPaperColours() {
        val bar = bottomBarColorsFrom(ThemeCatalog.paper.light)
        assertEquals(Color(0xFF1F1B17), bar.container)
        assertEquals(Color(0xFF3A332C), bar.selectedPill)
        assertEquals(Color(0xFFE2502A), bar.addButton)
        assertEquals(Color(0xFFF4EFE9), bar.onSelected)
        assertEquals(Color(0xFFBDB3A8), bar.onUnselected)
    }

    @Test
    fun theRampClimbsFromThePaperThroughTheCard() {
        halves.forEach { (name, p) ->
            val scheme = materialSchemeFrom(p)
            assertEquals("$name lowest", p.paper, scheme.surfaceContainerLowest)
            assertEquals("$name container", p.card, scheme.surfaceContainer)
            val low = scheme.surfaceContainerLow.luminance()
            val lo = minOf(p.paper.luminance(), p.card.luminance())
            val hi = maxOf(p.paper.luminance(), p.card.luminance())
            assertTrue("$name low sits between paper and card", low in lo..hi)
        }
    }

    /** Nothing may be left on Material's lavender baseline, which is what Carbon would expose. */
    @Test
    fun noRoleIsLeftOnMaterialsOwnBaseline() {
        val baselineSheet = Color(0xFFF7F2FA)
        val baselinePurple = Color(0xFF6750A4)
        halves.forEach { (name, p) ->
            val scheme = materialSchemeFrom(p)
            listOf(
                scheme.surfaceContainerLow, scheme.surfaceContainerHigh, scheme.surfaceContainerHighest,
                scheme.surfaceBright, scheme.surfaceDim, scheme.inverseSurface, scheme.primaryContainer,
                scheme.secondaryContainer, scheme.tertiaryContainer, scheme.errorContainer,
            ).forEach { colour ->
                assertTrue("$name still carries a baseline colour", colour != baselineSheet && colour != baselinePurple)
            }
        }
    }
}
