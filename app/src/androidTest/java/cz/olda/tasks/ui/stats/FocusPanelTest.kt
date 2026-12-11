package cz.olda.tasks.ui.stats

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.data.stats.FocusListTime
import cz.olda.tasks.data.stats.FocusTaskTime
import cz.olda.tasks.data.stats.StatsPeriod
import cz.olda.tasks.data.stats.StatsSummary
import cz.olda.tasks.ui.theme.AppTheme
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Focus panel, handed a summary and read back.
 *
 * It follows the screen's honesty rule: with no focused time at all it draws nothing, because
 * "0 min" would be a confident statement about a feature he has not used.
 */
@RunWith(AndroidJUnit4::class)
class FocusPanelTest {

    @get:Rule
    val rule = createComposeRule()

    private val minute = 60_000L

    private fun summary(
        doneTotal: Int = 4,
        focusMillis: Long = 0,
        focusByList: List<FocusListTime> = emptyList(),
        focusBusiestTasks: List<FocusTaskTime> = emptyList(),
    ) = StatsSummary(
        period = StatsPeriod.Week,
        doneTotal = doneTotal,
        perDay = List(7) { if (doneTotal > 0) 1 else 0 },
        fromDay = LocalDate.of(2026, 12, 2).toEpochDay(),
        averagePerDay = doneTotal / 7.0,
        streakDays = 0,
        onTime = 0,
        late = 0,
        medianDaysLate = null,
        withADay = 0,
        shares = emptyList(),
        overdueOpen = 0,
        oldestOverdueDays = null,
        inboxWithoutADay = 0,
        plannedMinutes = null,
        completedPlannedMinutes = null,
        focusMillis = focusMillis,
        focusPerDayMillis = List(7) { if (it == 2) focusMillis else 0L },
        focusFromDay = LocalDate.of(2026, 12, 2).toEpochDay(),
        focusByList = focusByList,
        focusBusiestTasks = focusBusiestTasks,
    )

    private fun content(summary: StatsSummary) {
        rule.setContent {
            AppTheme {
                StatsContent(summary = summary, period = StatsPeriod.Week, onPickPeriod = {}, onBack = {})
            }
        }
    }

    @Test
    fun theFocusPanelSaysNothingWithNoSessionsAtAll() {
        rule.setContent { AppTheme { FocusPanel(summary(focusMillis = 0)) } }

        rule.onNodeWithTag("stats-focus").assertDoesNotExist()
    }

    @Test
    fun theScreenHasNoFocusPanelWithNoSessionsAtAll() {
        content(summary(focusMillis = 0))

        rule.onNodeWithTag("stats-done").assertIsDisplayed()
        rule.onNodeWithTag("stats-focus").assertDoesNotExist()
    }

    @Test
    fun theFocusPanelShowsTheTotal() {
        rule.setContent { AppTheme { FocusPanel(summary(focusMillis = 85 * minute)) } }

        rule.onNodeWithTag("stats-focus").assertIsDisplayed()
        rule.onNodeWithTag("stats-focus-total").assertTextContains("1 h 25", substring = true)
    }

    @Test
    fun theFocusPanelNamesTheListsAndTheBusiestTasks() {
        rule.setContent {
            AppTheme {
                FocusPanel(
                    summary(
                        focusMillis = 90 * minute,
                        focusByList = listOf(
                            FocusListTime("Práce", "#FF8A65", 60 * minute),
                            FocusListTime("Domácnost", "#4DB6AC", 30 * minute),
                        ),
                        focusBusiestTasks = listOf(
                            FocusTaskTime(7, "Write the report", 45 * minute),
                            FocusTaskTime(8, "Tidy the desk", 30 * minute),
                        ),
                    ),
                )
            }
        }

        rule.onNodeWithTag("stats-focus-bylist-line").assertTextContains("Práce", substring = true)
        rule.onNodeWithTag("stats-focus-bylist-line").assertTextContains("1 h", substring = true)
        rule.onNodeWithTag("stats-focus-bylist-line").assertTextContains("Domácnost", substring = true)
        rule.onNodeWithTag("stats-focus-task-0").assertTextContains("Write the report", substring = true)
        rule.onNodeWithTag("stats-focus-task-0").assertTextContains("45 min", substring = true)
        rule.onNodeWithTag("stats-focus-task-1").assertTextContains("Tidy the desk", substring = true)
    }

    /** The stray 31-minute row on his phone: time with no task and no list, which is still time. */
    @Test
    fun aTotalWithNoListOrTaskStillDrawsTheTotalAndNothingElse() {
        rule.setContent { AppTheme { FocusPanel(summary(focusMillis = 31 * minute)) } }

        rule.onNodeWithTag("stats-focus-total").assertTextContains("31 min", substring = true)
        rule.onNodeWithTag("stats-focus-bylist").assertDoesNotExist()
        rule.onNodeWithTag("stats-focus-task-0").assertDoesNotExist()
    }

    /** A week of focusing and no ticking is still a week of focusing. */
    @Test
    fun theFocusPanelIsDrawnEvenWhenNothingWasCompleted() {
        content(summary(doneTotal = 0, focusMillis = 25 * minute))

        rule.onNodeWithTag("stats-empty").assertIsDisplayed()
        rule.onNodeWithTag("stats-focus-total").assertIsDisplayed()
    }

    @Test
    fun underAMinuteIsSaidAsSuchNotAsZeroMinutes() {
        rule.setContent { AppTheme { FocusPanel(summary(focusMillis = 20_000L)) } }

        rule.onNodeWithTag("stats-focus-total").assertTextContains("Under a minute")
    }

    @Test
    fun theFocusPanelDrawsAColumnForEachDay() {
        rule.setContent { AppTheme { FocusPanel(summary(focusMillis = 25 * minute)) } }

        for (index in 0 until 7) rule.onNodeWithTag("stats-focus-column-$index").assertExists()
    }
}
