package cz.olda.tasks.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cz.olda.tasks.ui.AnimationsOn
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

    /**
     * Animations must actually be running, or every assertion in this class that advances the
     * clock by hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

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

    /**
     * Material's own components — sheets, dialogs, chips, pull-to-refresh — read their springs
     * from the scheme the theme provides, and the library's default is the *standard* one, which
     * never overshoots. The app's own code has used expressive springs since Phase 1, so until
     * this was set the two halves of one screen moved differently.
     */
    @Test
    fun materialsOwnComponentsMoveOnTheExpressiveScheme() {
        var spatial: SpringSpec<Float>? = null
        var effects: SpringSpec<Float>? = null
        composeRule.setContent {
            AppTheme {
                spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>() as SpringSpec<Float>
                effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>() as SpringSpec<Float>
            }
        }
        composeRule.waitForIdle()
        // Expressive's own tokens. Standard would be 0.9 / 700.
        assertEquals(0.8f, spatial!!.dampingRatio, 0.001f)
        assertEquals(380f, spatial!!.stiffness, 0.001f)
        assertEquals(1.0f, effects!!.dampingRatio, 0.001f)
        assertEquals(1600f, effects!!.stiffness, 0.001f)
    }

    /**
     * And they are the same numbers `AppMotion` has been carrying by hand since the scheme was
     * internal. The moment they disagree, that copy is stale and should be deleted in favour of
     * `MaterialTheme.motionScheme`.
     */
    @Test
    fun theLibrarysSchemeAgreesWithTheTokensWeCopied() {
        var spatial: SpringSpec<Float>? = null
        composeRule.setContent {
            AppTheme { spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>() as SpringSpec<Float> }
        }
        composeRule.waitForIdle()
        val ours = AppMotion.spatial<Float>()
        assertEquals(ours.dampingRatio, spatial!!.dampingRatio, 0.001f)
        assertEquals(ours.stiffness, spatial!!.stiffness, 0.001f)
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

    /**
     * Material's own corners, replaced by the app's.
     *
     * The app has never passed [MaterialTheme] a `Shapes`, so every sheet, dialog, chip and
     * text field in it has silently drawn on Material's 4/8/12/16/28dp scale while the app's
     * own surfaces use 16-22dp. `extraLarge` is the tell: 28dp of rounding on the top of a
     * bottom sheet, against cards of 16dp directly behind it.
     */
    @Test
    fun materialDrawsWithTheAppsCorners() {
        var shapes: Shapes? = null
        composeRule.setContent { AppTheme { shapes = MaterialTheme.shapes } }
        composeRule.waitForIdle()
        assertEquals(RoundedCornerShape(8.dp), shapes!!.extraSmall)
        assertEquals(RoundedCornerShape(12.dp), shapes!!.small)
        assertEquals(RoundedCornerShape(16.dp), shapes!!.medium)
        assertEquals(RoundedCornerShape(20.dp), shapes!!.large)
        assertEquals(RoundedCornerShape(22.dp), shapes!!.extraLarge)
    }
}
