package cz.olda.tasks.ui.components

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.runtime.mutableStateOf
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ColorPickerTest {
    @get:Rule
    val rule = createComposeRule()

    private val picked = mutableListOf<String>()

    private fun show(selected: String = "#3D6BE0") {
        picked.clear()
        rule.setContent { AppTheme { ColorPicker(selected = selected, onPick = { picked += it }) } }
        rule.waitUntil(10_000) { rule.onAllNodes(isSwatch).fetchSemanticsNodes().isNotEmpty() }
    }

    private val isSwatch = SemanticsMatcher("is a colour swatch") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("swatch-") == true
    }

    private fun typeHex(text: String) {
        rule.onNodeWithTag("hex-field").performTextClearance()
        if (text.isNotEmpty()) rule.onNodeWithTag("hex-field").performTextInput(text)
    }

    private fun exists(tag: String) =
        rule.onAllNodes(useUnmergedTree = true, matcher = SemanticsMatcher("tag $tag") {
            it.config.getOrNull(SemanticsProperties.TestTag) == tag
        }).fetchSemanticsNodes().isNotEmpty()

    /**
     * The theme editor hands the same picker a different colour when the Light/Dark toggle moves
     * under it. A field still showing the other half's colour would be a colour editor lying
     * about which colour is being edited.
     */
    @Test
    fun aNewSelectedColourReplacesWhatTheFieldShows() {
        val selected = mutableStateOf("#3D6BE0")
        rule.setContent { AppTheme { ColorPicker(selected = selected.value, onPick = {}) } }
        rule.onNodeWithTag("hex-field").assertTextContains("#3D6BE0")
        selected.value = "#23865A"
        rule.onNodeWithTag("hex-field").assertTextContains("#23865A")
    }

    @Test
    fun showsTwelvePresets() {
        show()
        assertEquals(12, rule.onAllNodes(isSwatch).fetchSemanticsNodes().size)
    }

    @Test
    fun pickingAPresetReportsItsHex() {
        show()
        val orange = ListPalette[1].light.toHex()
        rule.onNodeWithTag("swatch-$orange").performScrollTo().performClick()
        assertEquals(listOf(orange), picked)
    }

    @Test
    fun badHexShowsAnErrorAndSavesNothing() {
        show()
        for (bad in listOf("#GGGGGG", "fff", "")) {
            typeHex(bad)
            rule.waitUntil(10_000) { exists("hex-error") }
            rule.onNodeWithTag("hex-error", useUnmergedTree = true).assertIsDisplayed()
                .assertTextEquals("Enter a colour like #3D6BE0")
        }
        assertTrue("nothing may be reported for a bad hex, got $picked", picked.isEmpty())
        // and a good one afterwards clears the error and is reported
        typeHex("#112233")
        rule.waitUntil(10_000) { !exists("hex-error") }
        assertEquals(listOf("#112233"), picked.distinct())
    }

    @Test
    fun lowContrastWarnsButStillSaves() {
        show()
        typeHex("#111111")
        rule.waitUntil(10_000) { exists("contrast-warning") }
        rule.onNodeWithTag("contrast-warning").assertIsDisplayed()
        assertEquals("#111111", picked.last())
        assertTrue(!exists("hex-error"))
    }

    @Test
    fun aPresetShowsNoWarning() {
        show("#3D6BE0")
        rule.onNodeWithTag("hex-field").assertIsDisplayed()
        assertTrue(!exists("contrast-warning"))
    }

    @Test
    fun noPresetWarns() {
        show()
        for (preset in ListPalette) {
            val hex = preset.light.toHex()
            rule.onNodeWithTag("swatch-$hex").performScrollTo().performClick()
            rule.waitForIdle()
            assertTrue("$hex must not warn", !exists("contrast-warning"))
        }
        assertEquals(12, picked.size)
    }

    @Test
    fun aReadableCustomColourShowsNoWarning() {
        show()
        typeHex("#1F5FA8") // not a preset; fine on white and, lifted, on the dark card
        rule.waitUntil(10_000) { picked.lastOrNull() == "#1F5FA8" }
        rule.waitForIdle()
        assertTrue(!exists("contrast-warning"))
        assertTrue(!exists("hex-error"))
    }


    @Test
    fun aPaleColourIsDarkenedForTextSoItDoesNotWarn() {
        show()
        typeHex("#FFFF00") // unreadable raw on white, but its darker text shade clears 4.5:1
        rule.waitUntil(10_000) { picked.lastOrNull() == "#FFFF00" }
        rule.waitForIdle()
        assertTrue(!exists("contrast-warning"))
    }
    @Test
    fun aColourThatOnlyFailsOnTheDarkCardWarns() {
        show()
        typeHex("#000000") // 21:1 on white, but its lifted dark shade is 4.4:1 on the dark card
        rule.waitUntil(10_000) { exists("contrast-warning") }
        assertEquals("#000000", picked.last())
    }
}
