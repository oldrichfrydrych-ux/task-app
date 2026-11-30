package cz.olda.tasks.ui.theme

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** Body text needs this much contrast against its background (WCAG AA). */
const val MinTextContrast = 4.5f

/**
 * How a colour that is not the theme's own — a list's, a tag's, a priority's — must be shifted
 * before text is drawn in it.
 *
 * [background] is the harder of the two surfaces such text can land on, the paper and the card:
 * the darker of them when the text will be dark, the lighter when it will be light. [lighten]
 * says which way to shift, and comes from the palette's own paper rather than from Android's
 * light/dark setting — Carbon's light half is dark, and mixing a blue towards black on graphite
 * would make it disappear.
 */
data class ThemeShading(val background: Color, val lighten: Boolean)

/** The shading rule for one half of a theme. */
fun shadingFor(palette: AppPalette): ThemeShading = shadingFor(palette.paper, palette.card)

/**
 * The shading rule for a half still being assembled, which is how a custom theme's derived
 * colours are worked out before there is an [AppPalette] to pass.
 */
fun shadingFor(paper: Color, card: Color): ThemeShading {
    val lighten = paper.luminance() < 0.5f
    val background = if (lighten) {
        if (paper.luminance() > card.luminance()) paper else card
    } else {
        if (paper.luminance() < card.luminance()) paper else card
    }
    return ThemeShading(background, lighten)
}

/** The shading in force. Defaults to Paper's light half, so a preview or a test that names no theme still shades. */
val LocalThemeShading: ProvidableCompositionLocal<ThemeShading> =
    staticCompositionLocalOf { shadingFor(ThemeCatalog.paper.light) }

/**
 * The whole theme in force, for the few places that need both halves at once — the colour
 * picker, which previews a colour light and dark side by side.
 */
val LocalThemePalette: ProvidableCompositionLocal<ThemePalette> =
    staticCompositionLocalOf { ThemeCatalog.paper }

private const val MaxShift = 0.5f
private const val Step = 0.05f

/**
 * The colour to draw text in for a list colour. The colour itself is the list's identity (dots,
 * rings, bars); text in it uses a shade that keeps 4.5:1 (docs/design.md, Look).
 *
 * The colour is mixed towards white or black in 5% steps, up to 50%, until it clears 4.5:1 on
 * [ThemeShading.background]. A preset keeps its own hand-picked dark shade when that shade is
 * itself readable there — true for all twelve presets in all five built-in themes, and the
 * reason a list looks the same in dark mode as it always has. A custom theme with a pale card
 * falls through to the computed shift. If even the 50% limit does not clear 4.5:1, the limit is
 * returned and [isReadableAsText] says false.
 */
fun textShade(color: Color, shading: ThemeShading): Color {
    if (shading.lighten) {
        ListPalette.firstOrNull { it.light.toHex() == color.toHex() }
            ?.takeIf { contrastRatio(it.dark, shading.background) >= MinTextContrast }
            ?.let { return it.dark }
        return shift(color, Color.White, shading.background)
    }
    return shift(color, Color.Black, shading.background)
}

/** True when [textShade] of [color] reaches 4.5:1 on the background it is drawn on. */
fun isReadableAsText(color: Color, shading: ThemeShading): Boolean =
    contrastRatio(textShade(color, shading), shading.background) >= MinTextContrast

private fun shift(color: Color, towards: Color, background: Color): Color {
    var amount = 0f
    while (amount < MaxShift && contrastRatio(lerp(color, towards, amount), background) < MinTextContrast) {
        amount += Step
    }
    return lerp(color, towards, amount.coerceAtMost(MaxShift))
}
