package cz.olda.tasks.ui.theme

import androidx.compose.ui.graphics.Color
import cz.olda.tasks.data.SettingsRepository.Companion.customThemeKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the settings table reads back as.
 *
 * Everything here is a case Olda can reach without doing anything unusual: a fresh install, a
 * backup restored from before theming, a key some later version wrote differently. None of them
 * may produce a screen he cannot read, so every one of them lands on Paper's value for that role.
 */
class StoredThemeTest {

    private val paper = ThemeCatalog.paper

    @Test
    fun nothingStoredIsPaper() {
        assertEquals(ThemeId.Paper, storedThemeId(emptyMap()))
        assertEquals(paper, themeFrom(emptyMap()))
    }

    @Test
    fun anUnknownIdIsPaper() {
        assertEquals(paper, themeFrom(mapOf("theme.id" to "burgundy")))
    }

    @Test
    fun aStoredIdPicksItsTheme() {
        assertEquals(ThemeId.Mist, storedThemeId(mapOf("theme.id" to "mist")))
        assertEquals(ThemeCatalog.builtIn.getValue(ThemeId.Mist), themeFrom(mapOf("theme.id" to "mist")))
    }

    @Test
    fun customTakesTheStoredColours() {
        val sepia = ThemeCatalog.builtIn.getValue(ThemeId.Sepia)
        val stored = customSeed(sepia) +
            mapOf("theme.id" to "custom", customThemeKey(dark = false, role = "paper") to "#FFEEDD")
        val custom = themeFrom(stored)
        assertEquals(Color(0xFFFFEEDD), custom.light.paper)
        assertEquals(sepia.light.ink, custom.light.ink)
        assertEquals(sepia.dark.card, custom.dark.card)
    }

    @Test
    fun aMissingOrJunkRoleFallsBackToPaperAndLeavesTheRestAlone() {
        val stored = mapOf(
            "theme.id" to "custom",
            customThemeKey(dark = false, role = "paper") to "not a colour",
            customThemeKey(dark = false, role = "ink") to "#102030",
        )
        val custom = themeFrom(stored)
        assertEquals(paper.light.paper, custom.light.paper)
        assertEquals(Color(0xFF102030), custom.light.ink)
        assertEquals(paper.dark.card, custom.dark.card)
    }

    @Test
    fun customDerivesWhatItDoesNotStore() {
        val stored = customSeed(paper) +
            mapOf("theme.id" to "custom", customThemeKey(dark = false, role = "accent") to "#C9F24A")
        val light = themeFrom(stored).light
        assertEquals(NearBlack, light.onAccent)
        assertEquals(Color(0xFFC9F24A), light.nowLine)
        assertTrue(contrastRatio(light.nowLineText, light.paper) >= MinTextContrast)
        assertTrue(contrastRatio(light.onBar, light.bar) >= MinTextContrast)
        assertTrue(contrastRatio(light.onBarUnselected, light.bar) >= 3.0f)
    }

    @Test
    fun aSeedCarriesEightRolesPerHalf() {
        val seed = customSeed(paper)
        assertEquals(16, seed.size)
        ThemeRole.entries.forEach { role ->
            assertTrue(role.key, seed.containsKey(customThemeKey(dark = false, role = role.key)))
            assertTrue(role.key, seed.containsKey(customThemeKey(dark = true, role = role.key)))
        }
        assertEquals(7, ThemeRole.entries.count { it.editable })
    }

    @Test
    fun aSeedRoundTripsTheThemeItCameFrom() {
        ThemeCatalog.builtIn.forEach { (id, theme) ->
            val custom = themeFrom(customSeed(theme) + mapOf("theme.id" to "custom"))
            assertEquals("${id.key} paper", theme.light.paper, custom.light.paper)
            assertEquals("${id.key} ink", theme.light.ink, custom.light.ink)
            assertEquals("${id.key} bar", theme.dark.bar, custom.dark.bar)
            assertEquals("${id.key} error", theme.dark.error, custom.dark.error)
            assertEquals("${id.key} onAccent", theme.light.onAccent, custom.light.onAccent)
        }
    }
}
