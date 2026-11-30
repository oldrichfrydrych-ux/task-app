package cz.olda.tasks.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The floating bottom bar is a dark pill in both light and dark mode, so its colours
 * do not fit Material's light/dark roles. [AppTheme] hands them down here instead.
 */
data class BottomBarColors(
    val container: Color,
    val selectedPill: Color,
    val onSelected: Color,
    val onUnselected: Color,
    val addButton: Color,
    val onAddButton: Color,
)

/**
 * Paper's light half, so a preview or a test that never names a theme still gets the app's
 * own bar rather than nothing. [AppTheme] replaces it with the theme in force.
 */
val LocalBottomBarColors = staticCompositionLocalOf { bottomBarColorsFrom(ThemeCatalog.paper.light) }
