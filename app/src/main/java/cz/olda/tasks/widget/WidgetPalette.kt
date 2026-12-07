package cz.olda.tasks.widget

import androidx.compose.ui.graphics.toArgb
import cz.olda.tasks.ui.theme.AppPalette

/**
 * One half of one theme, as the `Int` colours `RemoteViews` can be given.
 *
 * The widgets hold no colour of their own. The drawing Olda approved on 3 December is Paper's
 * light half - its pill is that half's `ink`, `#1F1B17` - so mapping parts to roles reproduces
 * the design and follows him to Carbon at the same time, instead of being a second place where
 * the app's colours are written down.
 *
 * [darkHalf] comes from the palette and never from Android's night setting, because the two
 * disagree: Carbon's *light* half is dark on purpose. Anything deciding "which way do I shift
 * this" has to ask the half.
 */
data class WidgetPalette(
    /** Behind everything, as `paper` is in the app. */
    val ground: Int,
    /**
     * Words and titles drawn straight on the ground, as `ink` is in the app.
     *
     * The same value as [pill] today, and not the same thing: one is what the Inbox widget's
     * titles are written in, the other is a shape's fill. A pill in some later shade would move
     * one and leave the other where the app has it.
     */
    val ink: Int,
    /** The quick-add pill: the app's `ink`. */
    val pill: Int,
    /** The words inside the pill, which is the ground again - the pill is an inversion. */
    val onPill: Int,
    /** The add circle. */
    val accent: Int,
    /** The `+` drawn on that circle. A large glyph, so 3:1 is its bar. */
    val onAccent: Int,
    /** Counts, list names, the faded sample sentence. */
    val quietInk: Int,
    /** Hairlines and dividers. */
    val lines: Int,
    /** Whether this half is dark, judged by its own paper. */
    val darkHalf: Boolean,
)

/** The one mapping from the app's roles to the widgets' parts. */
fun widgetPaletteOf(palette: AppPalette): WidgetPalette = WidgetPalette(
    ground = palette.paper.toArgb(),
    ink = palette.ink.toArgb(),
    pill = palette.ink.toArgb(),
    onPill = palette.paper.toArgb(),
    accent = palette.accent.toArgb(),
    onAccent = palette.onAccent.toArgb(),
    quietInk = palette.quietInk.toArgb(),
    lines = palette.lines.toArgb(),
    darkHalf = palette.darkHalf,
)
