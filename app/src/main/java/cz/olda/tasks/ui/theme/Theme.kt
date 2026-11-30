package cz.olda.tasks.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * The app's colours, from the theme in force.
 *
 * Dynamic colour (Material You wallpaper colours) stays off, so a theme Olda chose is the theme
 * he gets. [darkTheme] still decides which half of that theme he sees — theming sits inside
 * Android's light/dark setting rather than replacing it — and Carbon is simply dark in both.
 *
 * [palette] defaults to Paper, so every preview and every test that does not care about theming
 * gets the look the app shipped with, without being told. `MainActivity` passes Olda's choice.
 */
@Composable
fun AppTheme(
    palette: ThemePalette = ThemeCatalog.paper,
    darkTheme: Boolean = isSystemInDarkTheme(),
    animationsEnabled: Boolean = systemAnimationsEnabled(),
    // Defaulted to the spec's Red, Orange and Blue, so every test and preview that does not care
    // about them gets the presets without being told. MainActivity passes Olda's own choices.
    priorityColors: PriorityColors = PriorityColors.Default,
    content: @Composable () -> Unit,
) {
    val half = palette.half(darkTheme)
    CompositionLocalProvider(
        LocalBottomBarColors provides bottomBarColorsFrom(half),
        LocalAnimationsEnabled provides animationsEnabled,
        LocalPriorityColors provides priorityColors,
        LocalThemeShading provides shadingFor(half),
        LocalThemePalette provides palette,
    ) {
        MaterialTheme(
            colorScheme = materialSchemeFrom(half),
            typography = Typography,
            content = content,
        )
    }
}

/**
 * Whether the phone allows animations: false when Accessibility -> Remove animations has set
 * the animator duration scale to 0.
 *
 * Read once rather than observed: it is a setting people set and leave, and a restart picks
 * up a change. It is a default of [AppTheme] rather than something the theme imposes, so a
 * caller - a test, or a screen with its own reason - can still say no.
 */
@Composable
fun systemAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        animationsEnabled(
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ),
        )
    }
}
