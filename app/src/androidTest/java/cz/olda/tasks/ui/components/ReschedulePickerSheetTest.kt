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
import java.time.LocalDate

/**
 * Where *Přeplánovat* lands: three days worth a tap and a calendar behind them.
 *
 * Each row carries the date it means, because "next week" is a promise Olda should not have to
 * check against a calendar — and because the row he wants is usually the one whose date he
 * recognises. The hour is deliberately absent from all of it: this moves the day.
 */
@RunWith(AndroidJUnit4::class)
class ReschedulePickerSheetTest {

    @get:Rule
    val compose = createComposeRule()

    /** A Friday, so "next week" is the Monday three days on and cannot be confused with tomorrow. */
    private val friday = LocalDate.of(2026, 12, 4)
    private val picked = mutableListOf<LocalDate>()

    private fun sheet(today: LocalDate = friday) {
        compose.setContent {
            AppTheme {
                ReschedulePickerContent(
                    taskTitle = "Zavolat na úřad",
                    today = today,
                    onPick = { picked += it },
                    onPickDate = {},
                )
            }
        }
    }

    @Test
    fun itOffersTodayTomorrowNextWeekAndADate() {
        sheet()

        compose.onNodeWithTag("reschedule-today").assertIsDisplayed()
        compose.onNodeWithTag("reschedule-tomorrow").assertIsDisplayed()
        compose.onNodeWithTag("reschedule-next-week").assertIsDisplayed()
        compose.onNodeWithTag("reschedule-pick-date").assertIsDisplayed()
    }

    @Test
    fun itNamesTheTaskItIsAbout() {
        sheet()

        compose.onNodeWithTag("reschedule-title").assertTextContains("Zavolat na úřad", substring = true)
    }

    /** Nothing to work out: the row says which day it means. */
    @Test
    fun eachRowShowsTheDateItMeans() {
        sheet()

        compose.onNodeWithTag("reschedule-tomorrow").assertTextContains("5", substring = true)
        compose.onNodeWithTag("reschedule-next-week").assertTextContains("7", substring = true)
    }

    @Test
    fun pickingTomorrowHandsBackTomorrowsDate() {
        sheet()

        compose.onNodeWithTag("reschedule-tomorrow").performClick()

        assertEquals(listOf(friday.plusDays(1)), picked)
    }

    @Test
    fun pickingTodayHandsBackToday() {
        sheet()

        compose.onNodeWithTag("reschedule-today").performClick()

        assertEquals(listOf(friday), picked)
    }

    /** "Next week" is the coming Monday, which from a Friday is three days on, not seven. */
    @Test
    fun nextWeekIsTheComingMonday() {
        sheet()

        compose.onNodeWithTag("reschedule-next-week").performClick()

        assertEquals(listOf(LocalDate.of(2026, 12, 7)), picked)
    }

    /** From a Monday, "next week" is the Monday after — never the day you are standing on. */
    @Test
    fun nextWeekFromAMondayIsTheMondayAfter() {
        sheet(today = LocalDate.of(2026, 12, 7))

        compose.onNodeWithTag("reschedule-next-week").performClick()

        assertEquals(listOf(LocalDate.of(2026, 12, 14)), picked)
    }

    @Test
    fun chooseADateAsksForThePicker() {
        var asked = 0
        compose.setContent {
            AppTheme {
                ReschedulePickerContent(
                    taskTitle = "Zavolat na úřad",
                    today = friday,
                    onPick = { picked += it },
                    onPickDate = { asked++ },
                )
            }
        }

        compose.onNodeWithTag("reschedule-pick-date").performClick()

        assertEquals(1, asked)
        assertEquals("choosing a date picks no day by itself", emptyList<LocalDate>(), picked)
    }
}
