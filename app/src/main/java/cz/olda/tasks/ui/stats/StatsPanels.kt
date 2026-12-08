package cz.olda.tasks.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.stats.StatsSummary
import cz.olda.tasks.ui.components.SplitBar
import cz.olda.tasks.ui.components.SplitBarHeight
import cz.olda.tasks.ui.components.formatLength
import java.util.Locale

/**
 * The statistics screen's panels: one label, one shape, at most one explaining line each.
 *
 * **A panel that cannot say anything says nothing.** Each of these returns early rather than
 * drawing a confident nought — an empty on-time bar or a planned-time sentence about two tasks
 * would be a statistic in name only. That rule is why the summary's fields are nullable.
 *
 * There is deliberately **no Focus panel**. Phase 5 writes the sessions it would count; until then
 * "0 h 0 m" would be a lie about a feature that does not exist, and the screen simply has room.
 */

/** The tallest a day's column is drawn; the busiest day of the window gets this. */
private val ChartHeight = 56.dp

/** A day with something on it is never thinner than this, however big its neighbour is. */
private val MinimumColumn = 3.dp

/** A day with nothing on it: a baseline tick, so the gap keeps its place without pretending. */
private val EmptyColumn = 1.dp

@Composable
private fun PanelLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** How many, how evenly, and how long the run is. */
@Composable
fun DonePanel(summary: StatsSummary, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelLabel(stringResource(R.string.stats_done))
        Text(
            text = pluralStringResource(R.plurals.stats_done_total, summary.doneTotal, summary.doneTotal),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("stats-done"),
        )
        DayColumns(summary.perDay)
        Quiet(
            text = stringResource(R.string.stats_done_average, formatAverage(summary.averagePerDay)),
            modifier = Modifier.testTag("stats-done-average"),
        )
        if (summary.streakDays > 0) {
            Quiet(
                text = pluralStringResource(R.plurals.stats_streak, summary.streakDays, summary.streakDays),
                modifier = Modifier.testTag("stats-streak"),
            )
        }
    }
}

/**
 * One column a day, scaled against the busiest day of the window.
 *
 * **Scaled with a floor, not purely by weight.** The 31 tasks imported from TickTick share one
 * completion time, so one column is 31 and its neighbours are 3; a pure proportion would leave
 * those as a hairline and the chart would read as a spike beside nothing at all.
 */
@Composable
private fun DayColumns(perDay: List<Int>) {
    val busiest = (perDay.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        modifier = Modifier.fillMaxWidth().height(ChartHeight),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        perDay.forEachIndexed { index, count ->
            val height = if (count == 0) {
                EmptyColumn
            } else {
                (ChartHeight * count / busiest).coerceAtLeast(MinimumColumn)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(height)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (count == 0) MaterialTheme.colorScheme.outlineVariant
                        else MaterialTheme.colorScheme.primary,
                    )
                    .testTag("stats-column-$index"),
            )
        }
    }
}

/**
 * Of the completions that had a day, how many landed on it.
 *
 * Draws nothing when none of them had a day: an on-time bar over no dated work would be a bar
 * about nothing.
 */
@Composable
fun OnTimePanel(summary: StatsSummary, modifier: Modifier = Modifier) {
    if (summary.withADay == 0) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelLabel(stringResource(R.string.stats_on_time))
        Row(
            modifier = Modifier.fillMaxWidth().height(SplitBarHeight),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (summary.onTime > 0) {
                Box(
                    modifier = Modifier
                        .weight(summary.onTime.toFloat())
                        .height(SplitBarHeight)
                        .clip(RoundedCornerShape(SplitBarHeight / 2))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            if (summary.late > 0) {
                Box(
                    modifier = Modifier
                        .weight(summary.late.toFloat())
                        .height(SplitBarHeight)
                        .clip(RoundedCornerShape(SplitBarHeight / 2))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        Quiet(
            text = stringResource(R.string.stats_on_time_split, summary.onTime, summary.late),
            modifier = Modifier.testTag("stats-ontime"),
        )
        summary.medianDaysLate?.let { days ->
            Quiet(
                text = pluralStringResource(R.plurals.stats_typically_late, days, days),
                modifier = Modifier.testTag("stats-typically-late"),
            )
        }
        Quiet(
            text = pluralStringResource(R.plurals.stats_on_time_of, summary.withADay, summary.withADay),
            modifier = Modifier.testTag("stats-ontime-of"),
        )
    }
}

/** Where the period's work went, in the lists' own colours. */
@Composable
fun ByListPanel(summary: StatsSummary, modifier: Modifier = Modifier) {
    if (summary.shares.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth().testTag("stats-bylist"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelLabel(stringResource(R.string.stats_by_list))
        SplitBar(shares = summary.shares, modifier = Modifier.testTag("stats-bylist-bar"))
        Quiet(summary.shares.joinToString(" · ") { "${it.name} ${it.count}" })
    }
}

/**
 * The one panel in the present tense: what is late now and what is sitting in the Inbox with no
 * day. Not a statistic about the period — a number Olda can act on — which is why it is here even
 * though it ignores the window entirely.
 */
@Composable
fun WaitingPanel(summary: StatsSummary, modifier: Modifier = Modifier) {
    if (summary.overdueOpen == 0 && summary.inboxWithoutADay == 0) return
    Column(
        modifier = modifier.fillMaxWidth().testTag("stats-waiting"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelLabel(stringResource(R.string.stats_waiting))
        if (summary.overdueOpen > 0) {
            Quiet(
                text = pluralStringResource(
                    R.plurals.stats_waiting_overdue,
                    summary.overdueOpen,
                    summary.overdueOpen,
                ),
                modifier = Modifier.testTag("stats-waiting-overdue"),
            )
            summary.oldestOverdueDays?.let { days ->
                Quiet(
                    text = pluralStringResource(R.plurals.stats_waiting_oldest, days, days),
                    modifier = Modifier.testTag("stats-waiting-oldest"),
                )
            }
        }
        if (summary.inboxWithoutADay > 0) {
            Quiet(
                text = pluralStringResource(
                    R.plurals.stats_waiting_inbox,
                    summary.inboxWithoutADay,
                    summary.inboxWithoutADay,
                ),
                modifier = Modifier.testTag("stats-waiting-inbox"),
            )
        }
    }
}

/**
 * Planned minutes finished against planned minutes blocked out — **planned, never worked**. The
 * app tracks no time yet; Phase 5's focus timer is what would, and the wording says so.
 *
 * Draws nothing below [cz.olda.tasks.data.stats.PLANNED_TIME_MINIMUM] lengths, which the summary
 * decides by leaving the field null.
 */
@Composable
fun PlannedTimePanel(summary: StatsSummary, modifier: Modifier = Modifier) {
    val planned = summary.plannedMinutes ?: return
    val completed = summary.completedPlannedMinutes ?: return
    Column(
        modifier = modifier.fillMaxWidth().testTag("stats-planned"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelLabel(stringResource(R.string.stats_planned_time))
        Quiet(
            text = stringResource(R.string.stats_planned_time_line, formatLength(completed), formatLength(planned)),
            modifier = Modifier.testTag("stats-planned-line"),
        )
    }
}

/** One decimal, and the UI's own language: "5.9 a day", never "5,9" on a Czech phone. */
private fun formatAverage(average: Double): String = String.format(Locale.US, "%.1f", average)
