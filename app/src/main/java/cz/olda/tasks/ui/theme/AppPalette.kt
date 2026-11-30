package cz.olda.tasks.ui.theme

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import cz.olda.tasks.R

/**
 * Every colour one theme uses in one mode.
 *
 * A theme is colours and nothing else: no layout, no spacing, no typeface
 * (`docs/superpowers/specs/2026-11-30-theming-design.md`). Seven of these are the ones Olda can
 * set in a custom theme — [paper], [card], [ink], [quietInk], [lines], [accent] and [bar]. [error]
 * is a theme's colour but not one he picks: a red that cannot be read is worse than a red he did
 * not choose. The remaining six are stated here for the five built-in themes, so they look
 * deliberate rather than computed, and derived for a custom one.
 */
data class AppPalette(
    /** The background behind everything. */
    val paper: Color,
    /** Surfaces sitting on the paper: the Tomorrow row, the Lists tiles, dialogs. */
    val card: Color,
    /** Titles and body text. */
    val ink: Color,
    /** Times, list names, counts. */
    val quietInk: Color,
    /** The rail, the day grid, dividers. */
    val lines: Color,
    /** The add button. */
    val accent: Color,
    /** The `+` glyph on the add button. A large glyph, so 3:1 is its bar, not 4.5:1. */
    val onAccent: Color,
    /** Delete buttons, the sync-failure line, the contrast warning. */
    val error: Color,
    val nowLine: Color,
    val nowLineText: Color,
    /** The floating bottom pill. */
    val bar: Color,
    val barSelectedPill: Color,
    val onBar: Color,
    val onBarUnselected: Color,
) {
    /**
     * Whether this half is dark, judged by its own paper rather than by Android's setting.
     *
     * Carbon's *light* half is dark on purpose, so `isSystemInDarkTheme()` stops being a usable
     * proxy for "which way do I shift a colour" the moment that theme exists.
     */
    val darkHalf: Boolean get() = paper.luminance() < 0.5f
}

/** One theme: the half Android's light setting shows, and the half its dark setting shows. */
data class ThemePalette(val light: AppPalette, val dark: AppPalette) {
    fun half(darkMode: Boolean): AppPalette = if (darkMode) dark else light
}

/**
 * The six themes Settings offers. [key] is what the settings table stores; [nameRes] is what the
 * screen shows.
 *
 * `Custom` has no entry in [ThemeCatalog]: its colours are rows in the settings table, not values
 * in this file.
 */
enum class ThemeId(val key: String, @param:StringRes val nameRes: Int) {
    Paper("paper", R.string.theme_paper),
    Sepia("sepia", R.string.theme_sepia),
    Mist("mist", R.string.theme_mist),
    Forest("forest", R.string.theme_forest),
    Carbon("carbon", R.string.theme_carbon),
    Custom("custom", R.string.theme_custom),
    ;

    companion object {
        /**
         * A stored key that is not one of the six — a typo, a value a later version wrote, a
         * restored backup from before theming — reads as Paper rather than throwing on a screen
         * that was only asking which colours to use.
         */
        fun fromKey(key: String?): ThemeId = entries.firstOrNull { it.key == key } ?: Paper
    }
}
