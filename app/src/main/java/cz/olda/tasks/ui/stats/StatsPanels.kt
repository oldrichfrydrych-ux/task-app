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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.stats.ListShare
import cz.olda.tasks.data.stats.StatsSummary
import cz.olda.tasks.ui.components.SplitBar
import cz.olda.tasks.ui.components.SplitBarHeight
import cz.olda.tasks.ui.components.formatFocusTime
import cz.olda.tasks.ui.components.formatLength
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The statistics screen's panels: one label, one shape, at most one explaining line each.
 *
 * **A panel that cannot say anything says nothing.** Each of these returns early rather than
 * drawing a confident nought — an empty on-time bar or a planned-time sentence about two tasks
 * would be a statistic in name only. That rule is why the summary's fields are nullable.
 *
 * The Focus panel keeps to it: with no focused time in the window it is not drawn, because "0 min"
 * would be a confident statement about a feature that may never have been used.
 */

/** The tallest a day's column is drawn; the busiest day of the window gets this. */
private val ChartHeight = 56.dp

/** A day with something on it is never thinner than this, however big its neighbour is. */
private val MinimumColumn = 3.dp

/** A day with nothing on it: a baseline tick, so the gap keeps its place without pretending. */
private val EmptyColumn = 1.dp

/** Between two columns, and between two day labels, so a label sits under its own column. */
private val ColumnGap = 4.dp

/** The only period short enough to name every day of: seven. */
private const val LabelledDays = 7

/**
 * Past this many days the chart is not drawn at all.
 *
 * The gaps between columns are a fixed 4 dp whatever the count, so they eat the width as the count
 * grows: at two hundred days a weighted column measures zero pixels and the chart is a blank strip
 * — the empty shape the spec's non-goals forbid, and the All period reaches it by ordinary daily
 * use. Week and Month are inside the limit and always draw; All draws until a day per column stops
 * being a shape anyone can read, and after that the number and the average carry the panel alone.
 */
private const val MaxDayColumns = 62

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
        DayColumns(summary.perDay, summary.fromDay, tagPrefix = "stats")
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
        // Last, like the on-time panel's "of N completions that had a day": the qualifier reads
        // after the numbers it qualifies. The spec makes this a goal — Today's bar counts the tasks
        // that fell on today, this screen counts the completions that happened, and the two numbers
        // disagreeing without a word of explanation is how the screen would lose its trust.
        Quiet(
            text = stringResource(R.string.stats_done_counted),
            modifier = Modifier.testTag("stats-done-counted"),
        )
    }
}

/**
 * One column a day, scaled against the busiest day of the window.
 *
 * **Scaled with a floor, not purely by weight.** The 31 tasks imported from TickTick share one
 * completion time, so one column is 31 and its neighbours are 3; a pure proportion would leave
 * those as a hairline and the chart would read as a spike beside nothing at all.
 *
 * [tagPrefix] keeps the Done and Focus charts' test tags apart: both are on the one screen.
 */
@Composable
private fun DayColumns(perDay: List<Int>, fromDay: Long, tagPrefix: String) {
    if (perDay.size > MaxDayColumns) return
    val busiest = (perDay.maxOrNull() ?: 0).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(ChartHeight),
            horizontalArrangement = Arrangement.spacedBy(ColumnGap),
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
                        .testTag("$tagPrefix-column-$index"),
                )
            }
        }
        if (perDay.size == LabelledDays) DayLabels(perDay.size, fromDay, tagPrefix)
    }
}

/**
 * The weekday under each column.
 *
 * The spec's sketch has them, and "no axes, no gridlines" is not about labels: the panel is meant
 * to answer *where is it sticking*, and that answer is a day's name rather than a position counted
 * back from the right edge. Only the seven-day period gets them — thirty names do not fit across a
 * phone, and the All period has no fixed length to label at all.
 *
 * The names come from the phone's own locale, like every other date in this app, while the copy
 * around them stays English.
 */
@Composable
private fun DayLabels(count: Int, fromDay: Long, tagPrefix: String) {
    val formatter = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ColumnGap),
    ) {
        repeat(count) { index ->
            Text(
                text = LocalDate.ofEpochDay(fromDay + index).format(formatter),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f).testTag("$tagPrefix-day-label-$index"),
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
 * time worked is the Focus panel's, and the wording here says which of the two this is.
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

/**
 * Time worked in the window, from the focus timer: the total, a column a day, where it went by
 * list and the few tasks that took most of it.
 *
 * Draws nothing at all without any focused time. Time with no task is in the total and the chart
 * but in neither of the two lists, which is how a session started on its own still counts.
 */
@Composable
fun FocusPanel(summary: StatsSummary, modifier: Modifier = Modifier) {
    if (summary.focusMillis <= 0) return
    Column(
        modifier = modifier.fillMaxWidth().testTag("stats-focus"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelLabel(stringResource(R.string.stats_focus))
        Text(
            text = formatFocusTime(summary.focusMillis),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("stats-focus-total"),
        )
        // Whole minutes, which is as fine as a column can show; a day under a minute is a tick.
        DayColumns(
            perDay = summary.focusPerDayMillis.map { (it / 60_000L).toInt() },
            fromDay = summary.focusFromDay,
            tagPrefix = "stats-focus",
        )
        if (summary.focusByList.isNotEmpty()) {
            Column(
                modifier = Modifier.testTag("stats-focus-bylist"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // The bar's weights are whole minutes, never below one: a list with thirty seconds
                // of focus is a sliver of the bar, not a zero-width segment.
                SplitBar(
                    shares = summary.focusByList.map {
                        ListShare(it.name, it.colorHex, (it.millis / 60_000L).toInt().coerceAtLeast(1))
                    },
                )
                // `map` is inline, so it can ask for strings; `joinToString`'s lambda cannot.
                Quiet(
                    summary.focusByList
                        .map { stringResource(R.string.stats_focus_list_line, it.name, formatFocusTime(it.millis)) }
                        .joinToString(" · "),
                    modifier = Modifier.testTag("stats-focus-bylist-line"),
                )
            }
        }
        if (summary.focusBusiestTasks.isNotEmpty()) {
            PanelLabel(stringResource(R.string.stats_focus_busiest))
            summary.focusBusiestTasks.forEachIndexed { index, task ->
                Quiet(
                    text = stringResource(R.string.stats_focus_task_line, task.title, formatFocusTime(task.millis)),
                    modifier = Modifier.testTag("stats-focus-task-$index"),
                )
            }
        }
    }
}

/** One decimal, and the UI's own language: "5.9 a day", never "5,9" on a Czech phone. */
private fun formatAverage(average: Double): String = String.format(Locale.US, "%.1f", average)
