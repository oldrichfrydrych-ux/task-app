package cz.olda.tasks.ui.stats

import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import cz.olda.tasks.data.stats.ListShare
import cz.olda.tasks.data.stats.StatsPeriod
import cz.olda.tasks.data.stats.StatsSummary
import cz.olda.tasks.ui.theme.AppTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The panels, each handed a summary and read back.
 *
 * Nothing here touches a database or a ViewModel: a panel is a function of a [StatsSummary], which
 * is what makes the honesty rules testable — a null means the panel does not draw, and that is a
 * thing a test can see.
 */
class StatsPanelsTest {
    @get:Rule
    val rule = createComposeRule()

    /** A Wednesday, so a seven-day window runs Wed to Tue and a reversed chart cannot pass. */
    private val wednesday = LocalDate.of(2026, 12, 2).toEpochDay()

    private fun summary(
        doneTotal: Int = 10,
        perDay: List<Int> = listOf(1, 2, 1, 0, 2, 3, 1),
        fromDay: Long = wednesday,
        averagePerDay: Double = 1.43,
        streakDays: Int = 3,
        onTime: Int = 7,
        late: Int = 2,
        medianDaysLate: Int? = 2,
        withADay: Int = 9,
        shares: List<ListShare> = listOf(ListShare("Práce", "#FF8A65", 6), ListShare("Domácnost", "#4DB6AC", 4)),
        overdueOpen: Int = 3,
        oldestOverdueDays: Int? = 11,
        inboxWithoutADay: Int = 2,
        plannedMinutes: Int? = 570,
        completedPlannedMinutes: Int? = 375,
    ) = StatsSummary(
        period = StatsPeriod.Week,
        doneTotal = doneTotal,
        perDay = perDay,
        fromDay = fromDay,
        averagePerDay = averagePerDay,
        streakDays = streakDays,
        onTime = onTime,
        late = late,
        medianDaysLate = medianDaysLate,
        withADay = withADay,
        shares = shares,
        overdueOpen = overdueOpen,
        oldestOverdueDays = oldestOverdueDays,
        inboxWithoutADay = inboxWithoutADay,
        plannedMinutes = plannedMinutes,
        completedPlannedMinutes = completedPlannedMinutes,
    )

    // --- Done ---

    @Test
    fun theDonePanelShowsTheTotalAndTheAverage() {
        rule.setContent { AppTheme { DonePanel(summary(doneTotal = 41, averagePerDay = 5.9)) } }

        rule.onNodeWithTag("stats-done").assertTextContains("41", substring = true)
        rule.onNodeWithTag("stats-done-average").assertTextContains("5.9", substring = true)
    }

    @Test
    fun theDonePanelShowsTheStreak() {
        rule.setContent { AppTheme { DonePanel(summary(streakDays = 9)) } }

        rule.onNodeWithTag("stats-streak").assertTextContains("9", substring = true)
    }

    /** A run of nothing is not a run of zero: the line goes away rather than saying "0 days". */
    @Test
    fun theDonePanelHidesAStreakOfZero() {
        rule.setContent { AppTheme { DonePanel(summary(streakDays = 0)) } }

        rule.onNodeWithTag("stats-streak").assertDoesNotExist()
    }

    @Test
    fun theDonePanelDrawsAColumnPerDayOfTheWindow() {
        rule.setContent { AppTheme { DonePanel(summary(perDay = List(7) { 1 })) } }

        repeat(7) { rule.onNodeWithTag("stats-column-$it").assertExists() }
        rule.onNodeWithTag("stats-column-7").assertDoesNotExist()
    }

    /**
     * Review Focus 2. The 31 tasks imported from TickTick share one `completedAt`, so one column is
     * 31 and the rest are 3. A column that scales purely by weight would leave the small days as a
     * hairline, and the chart would read as a single spike beside nothing at all.
     */
    @Test
    fun oneHugeDayLeavesTheSmallDaysVisible() {
        rule.setContent {
            AppTheme { DonePanel(summary(perDay = listOf(0, 31, 3, 3, 2, 1, 4))) }
        }

        val small = rule.onNodeWithTag("stats-column-5").getUnclippedBoundsInRoot().height
        assertTrue("a one-task day beside a 31-task day must still be a mark: $small", small >= 2.dp)
    }

    @Test
    fun aDayWithNothingIsABaselineTickNotAGap() {
        rule.setContent { AppTheme { DonePanel(summary(perDay = listOf(0, 0, 0, 0, 0, 0, 5))) } }

        rule.onNodeWithTag("stats-column-0").assertExists()
        assertTrue(
            "an empty day must be shorter than a five-task one",
            rule.onNodeWithTag("stats-column-0").getUnclippedBoundsInRoot().height <
                rule.onNodeWithTag("stats-column-6").getUnclippedBoundsInRoot().height,
        )
    }

    /**
     * The spec's own goal: Today's bar counts tasks that *fell on* today, this screen counts
     * completions that *happened*. Olda ticks something that was due last week and the two numbers
     * disagree on purpose — so the panel has to say which of the two it is.
     */
    @Test
    fun theDonePanelSaysItCountsByTheDayTicked() {
        rule.setContent { AppTheme { DonePanel(summary()) } }

        rule.onNodeWithTag("stats-done-counted").assertTextContains("ticked", substring = true)
    }

    /**
     * The All period grows a day a day and the 4 dp gaps do not shrink with it, so past about two
     * months of history every weighted column is thinner than a hairline and the chart is a blank
     * strip — the empty shape the spec's non-goals forbid, arriving by ordinary use. The number and
     * the average still say something, so they stay and the chart goes.
     */
    @Test
    fun theDonePanelDrawsNoColumnsForAPeriodTooLongToDraw() {
        rule.setContent { AppTheme { DonePanel(summary(perDay = List(200) { 1 })) } }

        rule.onNodeWithTag("stats-column-0").assertDoesNotExist()
        rule.onNodeWithTag("stats-done").assertExists()
        rule.onNodeWithTag("stats-done-average").assertExists()
    }

    /** The 30-day period is the longest one with a fixed length, and it must always draw. */
    @Test
    fun theDonePanelDrawsEveryDayOfAThirtyDayPeriod() {
        rule.setContent { AppTheme { DonePanel(summary(perDay = List(30) { 1 })) } }

        rule.onNodeWithTag("stats-column-29").assertExists()
    }

    /**
     * The spec's sketch draws "Mo Tu We Th Fr Sa Su" under the columns, and "no axes, no gridlines"
     * is not about labels: the panel's job is "where is it sticking?", which wants a day's name and
     * not a position counted back from the right edge.
     *
     * The window here starts on a Wednesday, so a chart drawn backwards or off by one fails.
     */
    @Test
    fun theWeekChartNamesItsDays() {
        rule.setContent { AppTheme { DonePanel(summary(perDay = List(7) { 1 })) } }

        val short = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
        rule.onNodeWithTag("stats-day-label-0")
            .assertTextContains(LocalDate.of(2026, 12, 2).format(short))
        rule.onNodeWithTag("stats-day-label-6")
            .assertTextContains(LocalDate.of(2026, 12, 8).format(short))
    }

    /** Thirty labels do not fit across a phone, so the longer periods go without. */
    @Test
    fun theMonthChartNamesNoDays() {
        rule.setContent { AppTheme { DonePanel(summary(perDay = List(30) { 1 })) } }

        rule.onNodeWithTag("stats-day-label-0").assertDoesNotExist()
    }

    // --- On time ---

    @Test
    fun theOnTimeBarCarriesACountOfCompletionsThatHadADay() {
        rule.setContent { AppTheme { OnTimePanel(summary(onTime = 32, late = 9, withADay = 36)) } }

        rule.onNodeWithTag("stats-ontime").assertTextContains("32", substring = true)
        rule.onNodeWithTag("stats-ontime-of").assertTextContains("36", substring = true)
    }

    @Test
    fun theOnTimePanelSaysNothingAboutLatenessWhenNothingWasLate() {
        rule.setContent {
            AppTheme { OnTimePanel(summary(onTime = 9, late = 0, medianDaysLate = null, withADay = 9)) }
        }

        rule.onNodeWithTag("stats-typically-late").assertDoesNotExist()
    }

    @Test
    fun theOnTimePanelDoesNotDrawWithoutASingleDatedCompletion() {
        rule.setContent {
            AppTheme { OnTimePanel(summary(onTime = 0, late = 0, medianDaysLate = null, withADay = 0)) }
        }

        rule.onNodeWithTag("stats-ontime").assertDoesNotExist()
    }

    // --- By list ---

    @Test
    fun theByListPanelNamesEveryShareWithItsCount() {
        rule.setContent {
            AppTheme {
                ByListPanel(
                    summary(
                        shares = listOf(
                            ListShare("Práce", "#FF8A65", 18),
                            ListShare("Domácnost", "#4DB6AC", 11),
                        ),
                    ),
                )
            }
        }

        rule.onNodeWithText("Práce 18 · Domácnost 11").assertIsDisplayed()
    }

    @Test
    fun theByListBarDescribesItselfForAScreenReader() {
        rule.setContent {
            AppTheme { ByListPanel(summary(shares = listOf(ListShare("Práce", "#FF8A65", 18)))) }
        }

        rule.onNodeWithTag("stats-bylist-bar").assertContentDescriptionContains("Práce 18", substring = true)
    }

    @Test
    fun theByListPanelDoesNotDrawWithoutShares() {
        rule.setContent { AppTheme { ByListPanel(summary(shares = emptyList())) } }

        rule.onNodeWithTag("stats-bylist").assertDoesNotExist()
    }

    // --- Waiting ---

    @Test
    fun theWaitingPanelHidesTheOldestLineWithNothingOverdue() {
        rule.setContent {
            AppTheme { WaitingPanel(summary(overdueOpen = 0, oldestOverdueDays = null)) }
        }

        rule.onNodeWithTag("stats-waiting").assertExists()
        rule.onNodeWithTag("stats-waiting-oldest").assertDoesNotExist()
    }

    @Test
    fun theWaitingPanelCountsTheOverdueAndTheOldest() {
        rule.setContent { AppTheme { WaitingPanel(summary(overdueOpen = 7, oldestOverdueDays = 11)) } }

        rule.onNodeWithTag("stats-waiting-overdue").assertTextContains("7", substring = true)
        rule.onNodeWithTag("stats-waiting-oldest").assertTextContains("11", substring = true)
    }

    @Test
    fun theWaitingPanelSaysNothingAboutAnEmptyInbox() {
        rule.setContent { AppTheme { WaitingPanel(summary(inboxWithoutADay = 0)) } }

        rule.onNodeWithTag("stats-waiting-inbox").assertDoesNotExist()
    }

    @Test
    fun aQuietWaitingPanelDoesNotDrawAtAll() {
        rule.setContent {
            AppTheme { WaitingPanel(summary(overdueOpen = 0, oldestOverdueDays = null, inboxWithoutADay = 0)) }
        }

        rule.onNodeWithTag("stats-waiting").assertDoesNotExist()
    }

    // --- Planned time ---

    @Test
    fun thePlannedTimePanelDoesNotDrawWhenPlannedMinutesIsNull() {
        rule.setContent {
            AppTheme { PlannedTimePanel(summary(plannedMinutes = null, completedPlannedMinutes = null)) }
        }

        rule.onNodeWithTag("stats-planned").assertDoesNotExist()
    }

    @Test
    fun thePlannedTimePanelReadsAsASentenceAboutPlannedTime() {
        rule.setContent {
            AppTheme { PlannedTimePanel(summary(plannedMinutes = 570, completedPlannedMinutes = 375)) }
        }

        rule.onNodeWithTag("stats-planned-line").assertTextContains("planned", substring = true)
    }

    @Test
    fun thePlannedTimePanelSurvivesZeroPlannedMinutes() {
        rule.setContent {
            AppTheme { PlannedTimePanel(summary(plannedMinutes = 0, completedPlannedMinutes = 0)) }
        }

        rule.onNodeWithTag("stats-planned").assertExists()
    }

    // --- Focus, which Phase 5 owns ---

    /**
     * The design keeps a place for focus time and draws nothing until Phase 5 writes a session.
     * A panel reading "0 h 0 m" would be a lie about a feature that does not exist.
     */
    @Test
    fun thereIsNoFocusPanelYet() {
        val panels = StatsPanelsTest::class.java.classLoader!!
            .loadClass("cz.olda.tasks.ui.stats.StatsPanelsKt")
            .declaredMethods
            .map { it.name }

        assertTrue(
            "a Focus panel must wait for Phase 5, not ship as noughts: $panels",
            panels.none { it.contains("Focus") },
        )
    }
}
