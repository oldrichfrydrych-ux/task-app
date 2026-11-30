package cz.olda.tasks.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** Dark enough to read white-ish paper against, without the hardness of pure black. */
val NearBlack = Color(0xFF121212)

/**
 * The colour of a large glyph drawn on [background] — the `+` on the add button, an icon.
 *
 * White wherever white reaches 3.0:1, which is the bar for a large glyph and the standard the
 * shipped app already sets: white on its coral button is 3.88:1. A rule of "whichever has more
 * contrast" would turn that glyph black, which is not the app Olda has.
 */
fun onColorFor(background: Color): Color =
    if (contrastRatio(Color.White, background) >= 3.0f) Color.White else NearBlack

/**
 * The colour of body text on [background]: whichever of white and [NearBlack] can actually be
 * read there. Used for the tinted containers, where 3.0:1 is not enough.
 */
fun readableOn(background: Color): Color =
    if (contrastRatio(Color.White, background) >= contrastRatio(NearBlack, background)) Color.White else NearBlack

/**
 * The whole Material colour scheme for one half of a theme.
 *
 * `Theme.kt` used to name fourteen roles and leave the other thirty-five on Material's own
 * baseline — a faintly lavender near-white. That is invisible under one warm palette and fatal
 * under Carbon, where the quick-add sheet (`surfaceContainerLow`) and every dialog
 * (`surfaceContainerHigh`) would open near-white with near-white text on them.
 *
 * The container ramp climbs from the paper through the card and on past it, because in every
 * theme the card is a step up from the paper. Mixing towards [AppPalette.ink] therefore darkens
 * in a light half and lightens in a dark one, which is what makes one rule serve both.
 *
 * Material's `…Fixed` roles are left on the baseline: nothing in this app draws with them.
 */
fun materialSchemeFrom(palette: AppPalette): ColorScheme = with(palette) {
    val base = if (darkHalf) darkColorScheme() else lightColorScheme()
    base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = lerp(accent, card, ContainerTint),
        onPrimaryContainer = readableOn(lerp(accent, card, ContainerTint)),
        inversePrimary = accent,

        secondary = nowLine,
        onSecondary = onColorFor(nowLine),
        secondaryContainer = lerp(nowLine, card, ContainerTint),
        onSecondaryContainer = readableOn(lerp(nowLine, card, ContainerTint)),

        tertiary = nowLineText,
        onTertiary = onColorFor(nowLineText),
        tertiaryContainer = lerp(nowLineText, card, ContainerTint),
        onTertiaryContainer = readableOn(lerp(nowLineText, card, ContainerTint)),

        background = paper,
        onBackground = ink,
        surface = card,
        onSurface = ink,
        surfaceVariant = paper,
        onSurfaceVariant = quietInk,
        surfaceTint = accent,

        surfaceContainerLowest = paper,
        surfaceContainerLow = lerp(paper, card, 0.5f),
        surfaceContainer = card,
        surfaceContainerHigh = lerp(card, ink, RaisedTint),
        surfaceContainerHighest = lerp(card, ink, RaisedTint * 2),
        surfaceDim = paper,
        surfaceBright = lerp(card, ink, RaisedTint * 2),

        inverseSurface = ink,
        inverseOnSurface = paper,

        error = error,
        onError = readableOn(error),
        errorContainer = lerp(error, card, ContainerTint),
        onErrorContainer = readableOn(lerp(error, card, ContainerTint)),

        outline = quietInk,
        outlineVariant = lines,
        scrim = Color.Black,
    )
}

/** The bottom bar is a dark pill in both halves, so its colours are the palette's own. */
fun bottomBarColorsFrom(palette: AppPalette): BottomBarColors = BottomBarColors(
    container = palette.bar,
    selectedPill = palette.barSelectedPill,
    onSelected = palette.onBar,
    onUnselected = palette.onBarUnselected,
    addButton = palette.accent,
    onAddButton = palette.onAccent,
)

/** How far a `…Container` is mixed towards the card: far enough to be a tint, not a block. */
private const val ContainerTint = 0.85f

/** One step of the raised-surface ramp, towards the ink. */
private const val RaisedTint = 0.06f
