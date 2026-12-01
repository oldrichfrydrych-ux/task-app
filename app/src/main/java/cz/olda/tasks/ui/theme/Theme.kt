package cz.olda.tasks.ui.theme

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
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
    val half = animated(palette.half(darkTheme), animationsEnabled)
    CompositionLocalProvider(
        LocalBottomBarColors provides bottomBarColorsFrom(half),
        LocalAnimationsEnabled provides animationsEnabled,
        LocalPriorityColors provides priorityColors,
        LocalThemeShading provides shadingFor(half),
        LocalThemePalette provides palette,
    ) {
        MaterialTheme(
            colorScheme = materialSchemeFrom(half),
            // Material's own components — sheets, dialogs, chips, pull-to-refresh — read their
            // springs from here, and the library's default is the standard scheme, which never
            // overshoots. The app's own code has used the expressive springs since Phase 1
            // ([AppMotion]), so without this one line the two halves of a screen moved
            // differently: our pills bounced while every dialog arrived stiffly.
            motionScheme = MotionScheme.expressive(),
            typography = Typography,
            // Without this the app passed no `Shapes` at all and Material fell back to its
            // own 4/8/12/16/28dp scale, which is why sheets and dialogs were rounder than the
            // cards behind them. See [AppShapes].
            shapes = AppShapes,
            content = content,
        )
    }
}

/**
 * The same half, with every colour on its way to the new one rather than already there.
 *
 * Switching a theme is the one moment the whole screen changes at once, and a cut looks like a
 * fault. The specs are `effects` — critically damped — because an overshooting colour is a
 * flicker, not a bounce. With [animationsEnabled] false every value is the target itself, so
 * Android's "remove animations" gets an instant switch and no animation is left running.
 */
@Composable
private fun animated(target: AppPalette, animationsEnabled: Boolean): AppPalette {
    if (!animationsEnabled) return target

    @Composable
    fun fade(colour: Color) = animateColorAsState(colour, AppMotion.effects(), label = "theme").value

    return AppPalette(
        paper = fade(target.paper),
        card = fade(target.card),
        ink = fade(target.ink),
        quietInk = fade(target.quietInk),
        lines = fade(target.lines),
        accent = fade(target.accent),
        onAccent = fade(target.onAccent),
        error = fade(target.error),
        nowLine = fade(target.nowLine),
        nowLineText = fade(target.nowLineText),
        bar = fade(target.bar),
        barSelectedPill = fade(target.barSelectedPill),
        onBar = fade(target.onBar),
        onBarUnselected = fade(target.onBarUnselected),
    )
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
