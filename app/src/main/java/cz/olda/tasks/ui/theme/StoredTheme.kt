package cz.olda.tasks.ui.theme

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import cz.olda.tasks.R
import cz.olda.tasks.data.SettingsRepository.Companion.THEME_ID
import cz.olda.tasks.data.SettingsRepository.Companion.customThemeKey

/**
 * The eight colours a custom theme stores per half.
 *
 * Seven are [editable] — the ones the editor offers. `Error` is stored and seeded with the rest
 * but never shown: it paints Delete buttons and the sync-failure line, and a red that cannot be
 * read is worse than a red Olda did not choose.
 */
enum class ThemeRole(val key: String, @param:StringRes val nameRes: Int, val editable: Boolean = true) {
    Paper("paper", R.string.theme_role_paper),
    Card("card", R.string.theme_role_card),
    Ink("ink", R.string.theme_role_ink),
    QuietInk("quietInk", R.string.theme_role_quiet_ink),
    Lines("lines", R.string.theme_role_lines),
    Accent("accent", R.string.theme_role_accent),
    Bar("bar", R.string.theme_role_bar),
    Error("error", R.string.theme_role_error, editable = false),
}

/** Which theme the stored rows say is on. Anything unrecognised is Paper. */
fun storedThemeId(stored: Map<String, String>): ThemeId = ThemeId.fromKey(stored[THEME_ID])

/**
 * The palette the stored rows describe.
 *
 * One of the five is returned exactly as `ThemeCatalog` holds it. `custom` is assembled from its
 * eight roles per half, each falling back to Paper's value for that role when the key is absent
 * or does not parse — so a half-finished write, or a backup restored from before theming, costs
 * one colour rather than a screen Olda cannot read.
 */
fun themeFrom(stored: Map<String, String>): ThemePalette {
    val id = storedThemeId(stored)
    ThemeCatalog.builtIn[id]?.let { return it }
    return ThemePalette(
        light = customHalf(stored, dark = false),
        dark = customHalf(stored, dark = true),
    )
}

/**
 * Every row a custom theme needs, copied from [from]. Written when Olda first switches to Custom,
 * and again whenever he starts it from another theme, so a custom theme is always complete rather
 * than seven colours laid over somebody else's six.
 */
fun customSeed(from: ThemePalette): Map<String, String> =
    listOf(false to from.light, true to from.dark).flatMap { (dark, half) ->
        ThemeRole.entries.map { role -> customThemeKey(dark, role.key) to half.colourFor(role).toHex() }
    }.toMap()

fun AppPalette.colourFor(role: ThemeRole): Color = when (role) {
    ThemeRole.Paper -> paper
    ThemeRole.Card -> card
    ThemeRole.Ink -> ink
    ThemeRole.QuietInk -> quietInk
    ThemeRole.Lines -> lines
    ThemeRole.Accent -> accent
    ThemeRole.Bar -> bar
    ThemeRole.Error -> error
}

private fun customHalf(stored: Map<String, String>, dark: Boolean): AppPalette {
    val fallback = ThemeCatalog.paper.half(dark)
    fun role(role: ThemeRole): Color =
        stored[customThemeKey(dark, role.key)]?.let { parseHex(it) } ?: fallback.colourFor(role)

    val paper = role(ThemeRole.Paper)
    val card = role(ThemeRole.Card)
    val ink = role(ThemeRole.Ink)
    val accent = role(ThemeRole.Accent)
    val bar = role(ThemeRole.Bar)
    // The shading of the now line is judged against this half as it is being built, so a custom
    // paper that is darker than Paper's lightens the now line instead of darkening it.
    val shading = shadingFor(paper, card)
    val onBar = if (contrastRatio(ink, bar) >= contrastRatio(paper, bar)) ink else paper
    return AppPalette(
        paper = paper,
        card = card,
        ink = ink,
        quietInk = role(ThemeRole.QuietInk),
        lines = role(ThemeRole.Lines),
        accent = accent,
        onAccent = onColorFor(accent),
        error = role(ThemeRole.Error),
        nowLine = accent,
        nowLineText = textShade(accent, shading),
        bar = bar,
        barSelectedPill = lerp(bar, onBar, SelectedPillTint),
        onBar = onBar,
        onBarUnselected = lerp(onBar, bar, UnselectedTint),
    )
}

/** How far the selected tab's pill is lifted off the bar it sits on. */
private const val SelectedPillTint = 0.12f

/** How far an unselected tab's icon is faded back towards the bar. */
private const val UnselectedTint = 0.45f
