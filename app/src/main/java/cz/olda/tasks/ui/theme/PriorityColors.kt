package cz.olda.tasks.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colour of the priority bar for p1, p2 and p3.
 *
 * `docs/design.md`, Colours: "p1 Red, p2 Orange, p3 Blue, p4 no colour (secondary text); each can
 * be changed in Settings → Colours." Stored as light-mode hex values, one per priority; the dark
 * shade is worked out by [priorityShade] rather than stored, so Olda only ever picks one colour.
 *
 * A value that cannot be read as a colour falls back to the preset, so a half-finished write or a
 * value some later phase stored in another shape cannot leave a row with no bar.
 */
data class PriorityColors(
    val p1: String = presetHex("Red"),
    val p2: String = presetHex("Orange"),
    val p3: String = presetHex("Blue"),
) {
    /** The light-mode hex for [priority], or null for p4 and anything that is not a priority. */
    fun hexFor(priority: Int): String? {
        val stored = when (priority) {
            1 -> p1
            2 -> p2
            3 -> p3
            else -> return null
        }
        return if (parseHex(stored) != null) stored else Default.rawFor(priority)
    }

    /** A copy with [priority] set to [hex]. p4 has no colour, so setting it changes nothing. */
    fun with(priority: Int, hex: String): PriorityColors = when (priority) {
        1 -> copy(p1 = hex)
        2 -> copy(p2 = hex)
        3 -> copy(p3 = hex)
        else -> this
    }

    private fun rawFor(priority: Int): String? = when (priority) {
        1 -> p1
        2 -> p2
        3 -> p3
        else -> null
    }

    companion object {
        val Default = PriorityColors()
    }
    // Where these are stored is `SettingsRepository.priorityColourKey`, deliberately not here:
    // this file is about what the colours are, not where they live, and `data/` must not take a
    // dependency on Compose for Phase 8.
}

private fun presetHex(name: String): String = ListPalette.first { it.name == name }.light.toHex()

/**
 * The colour the priority bar is actually drawn in.
 *
 * On a light paper it is the colour itself: the bar **is** the colour, unlike text in a list's
 * colour, which [textShade] darkens to stay readable on a card. On a dark paper it reuses
 * [textShade], which already gives a preset its own `dark` value and works a lighter shade out for
 * anything else — so a preset looks exactly as it always has, and a colour Olda typed is lightened
 * rather than left to disappear into the background.
 *
 * "Dark" is the theme's own paper, not Android's setting: under Carbon the app is dark while the
 * phone says light.
 */
fun priorityShade(color: Color, shading: ThemeShading): Color =
    if (shading.lighten) textShade(color, shading) else color

/**
 * The priority colours in force. Defaults to the presets, so every screen and every test that does
 * not care about them reads the spec's values without being told.
 */
val LocalPriorityColors = compositionLocalOf { PriorityColors.Default }

/**
 * The colour priority [priority] is drawn in, or null for p4, which `docs/design.md` gives no
 * colour of its own ("p4 no colour (secondary text)").
 *
 * Read from the composition rather than hard-coded, because the spec says each priority's colour
 * can be changed in Settings → Colours. It lives here, beside the colours themselves, because
 * three places draw a priority now — a task row's bar, and the task page's stripe and pills — and
 * three copies of the same two lines is three places for them to drift apart.
 */
@Composable
fun priorityColor(priority: Int, shading: ThemeShading = LocalThemeShading.current): Color? {
    val hex = LocalPriorityColors.current.hexFor(priority) ?: return null
    return parseHex(hex)?.let { priorityShade(it, shading) }
}

/**
 * The colour a priority's *name* is written in, or null for p4.
 *
 * [priorityColor] is the graphic - a bar, a stripe, a dot - and so it is the colour itself on a
 * light paper. Text needs more: [textShade] darkens it until it keeps the 4.5:1 the spec asks for
 * on a card. Both read the same stored hex, so a colour Olda changes moves them together.
 */
@Composable
fun priorityTextColor(priority: Int, shading: ThemeShading = LocalThemeShading.current): Color? {
    val hex = LocalPriorityColors.current.hexFor(priority) ?: return null
    return parseHex(hex)?.let { textShade(it, shading) }
}
