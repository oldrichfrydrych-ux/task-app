package cz.olda.tasks.ui.stats

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.data.stats.ListShare
import cz.olda.tasks.data.stats.StatsPeriod
import cz.olda.tasks.data.stats.StatsSummary
import cz.olda.tasks.ui.theme.AppTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The screen itself: the header, the three period chips, and which of the panels it draws.
 *
 * Given a summary rather than a ViewModel, the way `SettingsContent` is, so the test needs no
 * database and the honesty rules are visible as composition and not as a query.
 */
@RunWith(AndroidJUnit4::class)
class StatsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val full = StatsSummary(
        period = StatsPeriod.Week,
        doneTotal = 41,
        perDay = listOf(1, 3, 6, 2, 5, 8, 3),
        fromDay = LocalDate.of(2026, 12, 2).toEpochDay(),
        averagePerDay = 5.9,
        streakDays = 9,
        onTime = 32,
        late = 9,
        medianDaysLate = 2,
        withADay = 41,
        shares = listOf(ListShare("Práce", "#FF8A65", 18), ListShare("Domácnost", "#4DB6AC", 11)),
        overdueOpen = 7,
        oldestOverdueDays = 11,
        inboxWithoutADay = 3,
        plannedMinutes = 570,
        completedPlannedMinutes = 375,
        focusMillis = 0,
        focusPerDayMillis = List(7) { 0L },
        focusFromDay = LocalDate.of(2026, 12, 2).toEpochDay(),
        focusByList = emptyList(),
        focusBusiestTasks = emptyList(),
    )

    private val nothing = full.copy(
        doneTotal = 0,
        perDay = List(7) { 0 },
        averagePerDay = 0.0,
        streakDays = 0,
        onTime = 0,
        late = 0,
        medianDaysLate = null,
        withADay = 0,
        shares = emptyList(),
        plannedMinutes = null,
        completedPlannedMinutes = null,
    )

    private fun screen(
        summary: StatsSummary? = full,
        period: StatsPeriod = StatsPeriod.Week,
        onPickPeriod: (StatsPeriod) -> Unit = {},
        onBack: () -> Unit = {},
    ) {
        compose.setContent {
            AppTheme {
                StatsContent(
                    summary = summary,
                    period = period,
                    onPickPeriod = onPickPeriod,
                    onBack = onBack,
                )
            }
        }
    }

    @Test
    fun theScreenHasAHeaderAndAWayBack() {
        var backs = 0
        screen(onBack = { backs++ })

        compose.onNodeWithTag("screen-Stats").assertExists()
        compose.onNodeWithTag("stats-header").assertIsDisplayed()
        compose.onNodeWithTag("stats-back").performClick()

        assertEquals(1, backs)
    }

    @Test
    fun theThreePeriodChipsAreThere() {
        screen()

        compose.onNodeWithTag("stats-period-Week").assertIsDisplayed()
        compose.onNodeWithTag("stats-period-Month").assertIsDisplayed()
        compose.onNodeWithTag("stats-period-All").assertIsDisplayed()
    }

    @Test
    fun pickingThirtyDaysAsksForThatPeriod() {
        var picked: StatsPeriod? = null
        screen(onPickPeriod = { picked = it })

        compose.onNodeWithTag("stats-period-Month").performClick()

        assertEquals(StatsPeriod.Month, picked)
    }

    /**
     * Tapping a chip resubscribes, and `stateIn` keeps the last value while that happens — so for
     * an instant the chip said *All* and the numbers were still the week's. Every summary carries
     * the period it was counted for, so the screen waits instead of showing the wrong one.
     */
    @Test
    fun aSummaryFromAnotherPeriodDrawsNoPanels() {
        screen(summary = full, period = StatsPeriod.All)

        compose.onNodeWithTag("stats-done").assertDoesNotExist()
        compose.onNodeWithTag("stats-empty").assertDoesNotExist()
        compose.onNodeWithTag("stats-period-All").assertIsDisplayed()
    }

    @Test
    fun anEmptyPeriodIsOneSentenceAndNoPanels() {
        screen(summary = nothing)

        compose.onNodeWithTag("stats-empty").assertIsDisplayed()
        compose.onNodeWithTag("stats-done").assertDoesNotExist()
        compose.onNodeWithTag("stats-ontime").assertDoesNotExist()
        compose.onNodeWithTag("stats-bylist").assertDoesNotExist()
        compose.onNodeWithTag("stats-planned").assertDoesNotExist()
    }

    /** The chips stay: an empty week is a reason to look at a longer period, not a dead end. */
    @Test
    fun anEmptyPeriodKeepsThePeriodChips() {
        screen(summary = nothing)

        compose.onNodeWithTag("stats-period-All").assertIsDisplayed()
    }

    @Test
    fun aSummaryWithDataDrawsThePanels() {
        screen()

        compose.onNodeWithTag("stats-empty").assertDoesNotExist()
        compose.onNodeWithTag("stats-done").assertExists()
        compose.onNodeWithTag("stats-ontime").assertExists()
        compose.onNodeWithTag("stats-bylist").assertExists()
        compose.onNodeWithTag("stats-waiting").assertExists()
    }

    /** Null is "not read yet", which is not the same as an empty period and must not claim to be. */
    @Test
    fun nothingLoadedYetSaysNeitherThatItIsEmptyNorThatItIsFull() {
        screen(summary = null)

        compose.onNodeWithTag("stats-empty").assertDoesNotExist()
        compose.onNodeWithTag("stats-done").assertDoesNotExist()
        compose.onNodeWithTag("stats-period-Week").assertIsDisplayed()
    }

    @Test
    fun theHeaderNamesTheScreen() {
        screen()

        compose.onNodeWithText("Statistics").assertIsDisplayed()
    }
}
