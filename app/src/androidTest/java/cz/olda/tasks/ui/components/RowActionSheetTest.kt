package cz.olda.tasks.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a long press offers: all four actions, including the two already on the swipes.
 *
 * Olda decided that on 4 December - a menu that hides what you already have on a gesture makes
 * you remember which gesture is which, and remembering is the thing this app is for.
 */
@RunWith(AndroidJUnit4::class)
class RowActionSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val picked = mutableListOf<SwipeAction>()

    private fun sheet() {
        compose.setContent {
            AppTheme {
                RowActionSheetContent(
                    taskTitle = "Zavolat na úřad",
                    onPick = { picked += it },
                )
            }
        }
    }

    @Test
    fun itNamesTheTaskAndOffersAllFour() {
        sheet()

        compose.onNodeWithTag("row-action-title").assertTextContains("Zavolat na úřad", substring = true)
        compose.onNodeWithTag("row-action-done").assertIsDisplayed()
        compose.onNodeWithTag("row-action-tomorrow").assertIsDisplayed()
        compose.onNodeWithTag("row-action-reschedule").assertIsDisplayed()
        compose.onNodeWithTag("row-action-delete").assertIsDisplayed()
    }

    @Test
    fun pickingDoneHandsBackDone() {
        sheet()

        compose.onNodeWithTag("row-action-done").performClick()

        assertEquals(listOf(SwipeAction.Done), picked)
    }

    @Test
    fun pickingDeleteHandsBackDelete() {
        sheet()

        compose.onNodeWithTag("row-action-delete").performClick()

        assertEquals(listOf(SwipeAction.Delete), picked)
    }

    @Test
    fun pickingRescheduleHandsBackReschedule() {
        sheet()

        compose.onNodeWithTag("row-action-reschedule").performClick()

        assertEquals(listOf(SwipeAction.Reschedule), picked)
    }

    @Test
    fun pickingTomorrowHandsBackTomorrow() {
        sheet()

        compose.onNodeWithTag("row-action-tomorrow").performClick()

        assertEquals(listOf(SwipeAction.Tomorrow), picked)
    }
}
