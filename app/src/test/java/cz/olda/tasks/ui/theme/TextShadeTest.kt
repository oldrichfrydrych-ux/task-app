package cz.olda.tasks.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A list's colour is Olda's and no theme touches it, so the app shades it until it can be read
 * on whatever paper the theme in force provides.
 *
 * Carbon is why neither half of that judgement may come from Android: its *light* half is dark,
 * so `isSystemInDarkTheme()` would have the app mixing a blue towards black on graphite.
 */
class TextShadeTest {

    private val paper = ThemeCatalog.paper
    private val carbon = ThemeCatalog.builtIn.getValue(ThemeId.Carbon)
    private val blue = ListPalette.first { it.name == "Blue" }

    @Test
    fun paperJudgesAgainstTheSamePairItAlwaysDid() {
        // Light: the darker of paper and card is the paper. Dark: the lighter is the card.
        assertEquals(paper.light.paper, shadingFor(paper.light).background)
        assertEquals(paper.dark.card, shadingFor(paper.dark).background)
        assertFalse(shadingFor(paper.light).lighten)
        assertTrue(shadingFor(paper.dark).lighten)
    }

    @Test
    fun aPresetKeepsItsOwnDarkShade() {
        assertEquals(blue.dark, textShade(blue.light, shadingFor(paper.dark)))
    }

    @Test
    fun carbonsLightHalfLightensRatherThanDarkens() {
        val shaded = textShade(blue.light, shadingFor(carbon.light))
        assertTrue(shaded.luminance() > blue.light.luminance())
        assertTrue(contrastRatio(shaded, shadingFor(carbon.light).background) >= MinTextContrast)
    }

    @Test
    fun everyPresetIsReadableInEveryBuiltInTheme() {
        ThemeCatalog.builtIn.forEach { (id, theme) ->
            listOf("light" to theme.light, "dark" to theme.dark).forEach { (half, palette) ->
                ListPalette.forEach { preset ->
                    assertTrue(
                        "${preset.name} in ${id.key} $half",
                        isReadableAsText(preset.light, shadingFor(palette)),
                    )
                }
            }
        }
    }

    @Test
    fun thePresetShortcutFallsThroughOnAPaleCard() {
        // A custom dark half with a pale card: Blue's own dark shade is too light to use there.
        val pale = carbon.dark.copy(paper = Color(0xFF2A2A2A), card = Color(0xFFBFBFBF))
        assertNotEquals(blue.dark, textShade(blue.light, shadingFor(pale)))
    }

    @Test
    fun aLightHalfStillDarkens() {
        val shaded = textShade(blue.light, shadingFor(paper.light))
        assertTrue(shaded.luminance() <= blue.light.luminance())
        assertTrue(contrastRatio(shaded, paper.light.paper) >= MinTextContrast)
    }
}
