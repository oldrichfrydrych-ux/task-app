package cz.olda.tasks.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.ThemePalette
import cz.olda.tasks.ui.theme.ThemeRole
import cz.olda.tasks.ui.theme.toHex
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The custom theme editor: seven colours, two halves, no Save button. */
@RunWith(AndroidJUnit4::class)
class ThemeEditorScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sevenRolesAreEditableAndTheWarningColourIsNot() {
        setEditor()
        listOf("paper", "card", "ink", "quietInk", "lines", "accent", "bar")
            .forEach { composeRule.onNodeWithTag("theme-role-$it").assertExists() }
        composeRule.onNodeWithTag("theme-role-error").assertDoesNotExist()
    }

    @Test
    fun theToggleChoosesWhichHalfIsEdited() {
        val written = mutableListOf<Triple<Boolean, ThemeRole, String>>()
        setEditor(onSetColour = { dark, role, hex -> written += Triple(dark, role, hex) })
        composeRule.onNodeWithTag("theme-half-dark").performClick()
        composeRule.onNodeWithTag("theme-role-paper").performClick()
        composeRule.onNodeWithTag("hex-field").performTextReplacement("#101010")
        assertEquals(Triple(true, ThemeRole.Paper, "#101010"), written.last())
    }

    @Test
    fun thePreviewFollowsTheToggle() {
        setEditor()
        composeRule.onNodeWithTag("theme-preview-custom-light").assertExists()
        composeRule.onNodeWithTag("theme-half-dark").performClick()
        composeRule.onNodeWithTag("theme-preview-custom-dark").assertExists()
    }

    @Test
    fun startingFromAThemeReseedsIt() {
        var seeded: ThemeId? = null
        setEditor(onSeedFrom = { seeded = it })
        composeRule.onNodeWithTag("theme-start-from").performScrollTo().performClick()
        composeRule.onNodeWithTag("theme-start-from-mist").performScrollTo().performClick()
        assertEquals(ThemeId.Mist, seeded)
    }

    /** The warning never blocks: the rule docs/design.md already set for list colours. */
    @Test
    fun unreadableInkWarnsAndStillSaves() {
        val written = mutableListOf<String>()
        val unreadable = ThemePalette(
            light = ThemeCatalog.paper.light.copy(ink = Color(0xFFFAF7F3)),
            dark = ThemeCatalog.paper.dark,
        )
        setEditor(custom = unreadable, onSetColour = { _, _, hex -> written += hex })
        composeRule.onNodeWithTag("theme-contrast-warning").assertIsDisplayed()
        composeRule.onNodeWithTag("theme-role-ink").performScrollTo().performClick()
        // A second unreadable colour, not the one the field already holds: a text field asked to
        // set the value it already has reports no change, so the same hex would prove nothing.
        composeRule.onNodeWithTag("hex-field").performTextReplacement("#FAF7F2")
        assertEquals("#FAF7F2", written.last())
    }

    @Test
    fun aReadableThemeShowsNoWarning() {
        setEditor()
        composeRule.onNodeWithTag("theme-contrast-warning").assertDoesNotExist()
    }

    @Test
    fun thePickerOffersTheSameRoleFromTheFiveThemes() {
        setEditor()
        composeRule.onNodeWithTag("theme-role-paper").performClick()
        ThemeCatalog.builtIn.values.forEach { theme ->
            composeRule.onNodeWithTag("swatch-${theme.light.paper.toHex()}").assertExists()
        }
    }

    private fun setEditor(
        custom: ThemePalette = ThemeCatalog.paper,
        onSetColour: (Boolean, ThemeRole, String) -> Unit = { _, _, _ -> },
        onSeedFrom: (ThemeId) -> Unit = {},
    ) {
        composeRule.setContent {
            AppTheme {
                ThemeEditorContent(
                    custom = custom,
                    onSetColour = onSetColour,
                    onSeedFrom = onSeedFrom,
                    onBack = {},
                )
            }
        }
    }
}
