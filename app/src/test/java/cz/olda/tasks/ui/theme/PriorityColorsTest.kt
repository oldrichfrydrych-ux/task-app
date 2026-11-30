package cz.olda.tasks.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The colours of the priority bar, which `docs/design.md` says Olda can change in
 * Settings → Colours: "p1 Red, p2 Orange, p3 Blue, p4 no colour".
 */
class PriorityColorsTest {

    /** Paper, the theme these cases have always meant. */
    private val lightShading = shadingFor(ThemeCatalog.paper.light)
    private val darkShading = shadingFor(ThemeCatalog.paper.dark)

    @Test
    fun theDefaultsAreTheOnesTheSpecNames() {
        val red = ListPalette.first { it.name == "Red" }.light.toHex()
        val orange = ListPalette.first { it.name == "Orange" }.light.toHex()
        val blue = ListPalette.first { it.name == "Blue" }.light.toHex()
        assertEquals(red, PriorityColors.Default.hexFor(1))
        assertEquals(orange, PriorityColors.Default.hexFor(2))
        assertEquals(blue, PriorityColors.Default.hexFor(3))
    }

    /** p4 is "no colour (secondary text)", so there is no bar at all. */
    @Test
    fun thereIsNoFourthColour() {
        assertNull(PriorityColors.Default.hexFor(4))
        assertNull(PriorityColors.Default.hexFor(0))
        assertNull(PriorityColors.Default.hexFor(9))
    }

    @Test
    fun aChosenColourReplacesTheDefault() {
        val chosen = PriorityColors.Default.with(priority = 1, hex = "#123456")
        assertEquals("#123456", chosen.hexFor(1))
        assertEquals("the others are left alone", PriorityColors.Default.hexFor(2), chosen.hexFor(2))
    }

    @Test
    fun aColourThatCannotBeReadFallsBackToTheDefault() {
        assertEquals(PriorityColors.Default.hexFor(1), PriorityColors.Default.with(1, "nonsense").hexFor(1))
        assertEquals(PriorityColors.Default.hexFor(2), PriorityColors.Default.with(2, "").hexFor(2))
    }

    @Test
    fun changingTheFourthChangesNothing() =
        assertEquals(PriorityColors.Default, PriorityColors.Default.with(4, "#123456"))

    // --- the shade the bar is actually drawn in ---

    /**
     * The bar is the colour itself in light mode, not a darkened one: [textShade] darkens for
     * readability, which is right for text on a card and wrong for a 3dp bar that *is* the colour.
     */
    @Test
    fun inLightModeTheBarIsTheColourItself() {
        val red = ListPalette.first { it.name == "Red" }
        assertEquals(red.light, priorityShade(red.light, lightShading))
        assertEquals(Color(0xFF123456), priorityShade(Color(0xFF123456), lightShading))
    }

    /** In dark mode a preset uses its own dark value, which is what the bar has always done. */
    @Test
    fun inDarkModeAPresetUsesItsOwnDarkShade() {
        val red = ListPalette.first { it.name == "Red" }
        assertEquals(red.dark, priorityShade(red.light, darkShading))
    }

    /** And a colour he typed himself gets a lighter shade worked out for it. */
    @Test
    fun inDarkModeACustomColourIsLightened() {
        val navy = Color(0xFF101840)
        val shade = priorityShade(navy, darkShading)
        assertEquals("it must change", true, shade != navy)
        assertEquals("towards white", true, shade.red >= navy.red && shade.blue >= navy.blue)
    }
}
