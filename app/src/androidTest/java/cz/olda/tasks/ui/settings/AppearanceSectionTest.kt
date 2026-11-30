package cz.olda.tasks.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.R
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.ThemePalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The row of six theme cards in Settings. */
@RunWith(AndroidJUnit4::class)
class AppearanceSectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allSixThemesAreOffered() {
        setSection(current = ThemeId.Paper)
        ThemeId.entries.forEach { composeRule.onNodeWithTag("theme-card-${it.key}").assertExists() }
    }

    @Test
    fun tappingOneAsksForIt() {
        var picked: ThemeId? = null
        setSection(current = ThemeId.Paper, onPick = { picked = it })
        composeRule.onNodeWithTag("theme-card-sepia").performClick()
        assertEquals(ThemeId.Sepia, picked)
    }

    /** A curious tap on Custom switches to it and nothing more; the editor is its own row. */
    @Test
    fun tappingCustomDoesNotOpenTheEditor() {
        var edited = false
        var picked: ThemeId? = null
        setSection(current = ThemeId.Paper, onPick = { picked = it }, onEditCustom = { edited = true })
        composeRule.onNodeWithTag("theme-card-custom").performScrollTo().performClick()
        assertEquals(ThemeId.Custom, picked)
        assertFalse(edited)
    }

    /**
     * Editing a theme you cannot see is pointless, and worse than pointless: the first colour
     * written would make `pickTheme` think Custom had already been seeded, so the next tap on the
     * Custom card would give Paper's fifteen colours plus that one, instead of the theme he was
     * looking at.
     */
    @Test
    fun editingTheCustomThemeSwitchesToItFirst() {
        var picked: ThemeId? = null
        var edited = false
        setSection(current = ThemeId.Paper, onPick = { picked = it }, onEditCustom = { edited = true })
        composeRule.onNodeWithTag("theme-edit-custom").performClick()
        assertEquals(ThemeId.Custom, picked)
        assertTrue(edited)
    }

    @Test
    fun editingWhileAlreadyOnCustomSwitchesNothing() {
        var picked: ThemeId? = null
        setSection(current = ThemeId.Custom, onPick = { picked = it })
        composeRule.onNodeWithTag("theme-edit-custom").performClick()
        assertNull(picked)
    }

    @Test
    fun theOneInForceIsTheOneMarked() {
        setSection(current = ThemeId.Forest)
        composeRule.onNodeWithTag("theme-card-forest").assertIsSelected()
        composeRule.onNodeWithTag("theme-card-paper").assertIsNotSelected()
    }

    /**
     * Review Focus 1: a custom theme with ink the colour of its paper makes every screen
     * unreadable, the editor included. Each card drawing itself in its own theme is the way out —
     * Paper's card stays legible whatever Custom has become.
     */
    @Test
    fun everyCardIsDrawnInItsOwnThemeWhateverIsOn() {
        val blackOnBlack = ThemePalette(
            light = ThemeCatalog.paper.light.copy(ink = Color.Black, paper = Color.Black, card = Color.Black),
            dark = ThemeCatalog.paper.dark.copy(ink = Color.Black, paper = Color.Black, card = Color.Black),
        )
        composeRule.setContent {
            AppTheme(palette = blackOnBlack) {
                AppearanceSection(
                    current = ThemeId.Custom,
                    custom = blackOnBlack,
                    darkMode = false,
                    onPick = {},
                    onEditCustom = {},
                )
            }
        }
        // The card merges its children's semantics, so the preview is only in the unmerged tree.
        composeRule.onNodeWithTag("theme-preview-paper", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.theme_paper)).assertIsDisplayed()
    }

    private fun setSection(
        current: ThemeId,
        custom: ThemePalette = ThemeCatalog.paper,
        onPick: (ThemeId) -> Unit = {},
        onEditCustom: () -> Unit = {},
    ) {
        composeRule.setContent {
            AppTheme {
                AppearanceSection(
                    current = current,
                    custom = custom,
                    darkMode = false,
                    onPick = onPick,
                    onEditCustom = onEditCustom,
                )
            }
        }
    }
}
