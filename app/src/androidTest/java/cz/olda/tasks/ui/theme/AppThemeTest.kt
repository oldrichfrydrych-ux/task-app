package cz.olda.tasks.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * That a palette actually reaches the screen, and that the surfaces Material fills in for us
 * come from it too.
 *
 * The sheet case is the one that matters: `surfaceContainerLow` is what every bottom sheet in
 * this app draws itself on, quick-add included, and nothing passes it a colour.
 */
class AppThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun carbonPaintsTheBackgroundGraphite() {
        var background: Color? = null
        composeRule.setContent {
            AppTheme(palette = ThemeCatalog.builtIn.getValue(ThemeId.Carbon), darkTheme = false) {
                background = MaterialTheme.colorScheme.background
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFF121416), background)
    }

    @Test
    fun aSheetUnderCarbonIsNotWhite() {
        var sheet: Color? = null
        composeRule.setContent {
            AppTheme(palette = ThemeCatalog.builtIn.getValue(ThemeId.Carbon), darkTheme = false) {
                sheet = MaterialTheme.colorScheme.surfaceContainerLow
            }
        }
        composeRule.waitForIdle()
        assertTrue("a sheet under Carbon was ${sheet?.luminance()}", sheet!!.luminance() < 0.1f)
    }

    @Test
    fun theBarAndTheShadingFollowTheTheme() {
        var bar: Color? = null
        var lighten: Boolean? = null
        composeRule.setContent {
            AppTheme(palette = ThemeCatalog.builtIn.getValue(ThemeId.Sepia), darkTheme = false) {
                bar = LocalBottomBarColors.current.container
                lighten = LocalThemeShading.current.lighten
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFF3A2A16), bar)
        assertEquals(false, lighten)
    }

    @Test
    fun carbonsLightHalfStillShadesAsADarkOne() {
        var lighten: Boolean? = null
        composeRule.setContent {
            AppTheme(palette = ThemeCatalog.builtIn.getValue(ThemeId.Carbon), darkTheme = false) {
                lighten = LocalThemeShading.current.lighten
            }
        }
        composeRule.waitForIdle()
        assertEquals(true, lighten)
    }

    /** Review Focus 5: with Android's "remove animations" on, a switch lands at once. */
    @Test
    fun withAnimationsOffTheNewColourIsThereImmediately() {
        val palette = mutableStateOf<ThemePalette>(ThemeCatalog.paper)
        var background: Color? = null
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(palette = palette.value, darkTheme = false, animationsEnabled = false) {
                background = MaterialTheme.colorScheme.background
            }
        }
        palette.value = ThemeCatalog.builtIn.getValue(ThemeId.Carbon)
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(Color(0xFF121416), background)
    }

    /** And with them on, it is on its way rather than already there. */
    @Test
    fun withAnimationsOnTheColourTravels() {
        val palette = mutableStateOf<ThemePalette>(ThemeCatalog.paper)
        var background: Color? = null
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(palette = palette.value, darkTheme = false, animationsEnabled = true) {
                background = MaterialTheme.colorScheme.background
            }
        }
        palette.value = ThemeCatalog.builtIn.getValue(ThemeId.Carbon)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue("it jumped instead of travelling", background != Color(0xFF121416))
        composeRule.mainClock.advanceTimeBy(2_000)
        assertEquals(Color(0xFF121416), background)
    }

    @Test
    fun noPaletteMeansTheLookTheAppShippedWith() {
        var background: Color? = null
        composeRule.setContent {
            AppTheme(darkTheme = false) { background = MaterialTheme.colorScheme.background }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFFFAF7F3), background)
    }
}
