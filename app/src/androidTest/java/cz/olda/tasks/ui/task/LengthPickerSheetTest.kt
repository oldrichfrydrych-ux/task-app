package cz.olda.tasks.ui.task

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How long a task takes, picked from a list — the same shape as the repeat picker beside it, which
 * Olda chose on 28 November over a text field: a handful of lengths covers nearly everything, and
 * a list of rows makes each one a single tap.
 */
@RunWith(AndroidJUnit4::class)
class LengthPickerSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private var picked: Int? = -1

    private fun picker(current: Int?) {
        compose.setContent {
            AppTheme { LengthPickerContent(current = current, onPick = { picked = it }) }
        }
    }

    @Test
    fun itOffersNoneAndTheSixLengths() {
        picker(current = null)

        compose.onNodeWithTag("length-none").assertIsDisplayed()
        LengthChoices.forEach { compose.onNodeWithTag("length-$it").assertIsDisplayed() }
        assertEquals("six lengths, as the design names them", listOf(15, 30, 45, 60, 90, 120), LengthChoices)
    }

    @Test
    fun theCurrentLengthIsMarked() {
        picker(current = 45)

        // useUnmergedTree: the row is clickable, so it merges its children's semantics.
        compose.onNodeWithTag("length-45-ticked", useUnmergedTree = true).assertExists()
    }

    @Test
    fun noLengthMarksNone() {
        picker(current = null)

        compose.onNodeWithTag("length-none-ticked", useUnmergedTree = true).assertExists()
    }

    @Test
    fun pickingALengthReportsItsMinutes() {
        picker(current = null)

        compose.onNodeWithTag("length-90").performClick()

        assertEquals(90, picked)
    }

    /** The Phase 3 repeat row had this bug: None has to report null, not nothing. */
    @Test
    fun pickingNoneReportsNull() {
        picker(current = 45)

        compose.onNodeWithTag("length-none").performClick()

        assertNull(picked)
    }

    @Test
    fun lengthsAreWrittenAsHoursAndMinutes() {
        assertEquals("15 min", formatLength(15))
        assertEquals("30 min", formatLength(30))
        assertEquals("45 min", formatLength(45))
        assertEquals("1 h", formatLength(60))
        assertEquals("1 h 30", formatLength(90))
        assertEquals("2 h", formatLength(120))
        assertEquals("2 h 15", formatLength(135))
    }
}
