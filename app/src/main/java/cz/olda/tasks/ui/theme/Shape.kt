package cz.olda.tasks.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * The corners Material's own components draw with.
 *
 * Until this existed the app passed [androidx.compose.material3.MaterialTheme] no `Shapes` at
 * all, so every sheet, dialog, chip and text field silently used Material's 4/8/12/16/28dp
 * scale while the app's own surfaces used 16-22dp. The visible result was a quick-add sheet
 * whose top was rounder than the cards behind it, and six dialogs rounder than anything near
 * them.
 *
 * The five roles are the spec's table. `extraLarge` is the one that shows most: a bottom
 * sheet's top corners come from it, so 22dp here is what puts the sheet inside the app's
 * documented 16-22 range instead of Material's 28.
 *
 * The three roles Material 3 1.5.0 added - `largeIncreased`, `extraLargeIncreased` and
 * `extraExtraLarge` - are deliberately left at their defaults: only
 * `FloatingActionButtonDefaults` reads them, and this app draws no floating action button.
 * Giving them figures would be inventing a scale nothing consults.
 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(22.dp),
)
