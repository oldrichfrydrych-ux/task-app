package cz.olda.tasks.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.data.stats.StatsPeriod
import cz.olda.tasks.data.stats.StatsSummary
import cz.olda.tasks.data.stats.isEmpty
import cz.olda.tasks.ui.components.ScreenHeader

/**
 * Looking back: how it went, and where it drags.
 *
 * Reached from a row in Settings rather than from a tab — Olda's call on 8 December. It is not a
 * daily screen; it is somewhere to go once in a while, which is why it is six quiet panels and
 * not a dashboard.
 */
@Composable
fun StatsScreen(viewModel: StatsViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val summary by viewModel.state.collectAsStateWithLifecycle()
    val period by viewModel.period.collectAsStateWithLifecycle()
    StatsContent(
        summary = summary,
        period = period,
        onPickPeriod = viewModel::setPeriod,
        onBack = onBack,
        modifier = modifier,
    )
}

/**
 * [summary] being null means **not read yet** and draws no panels and no empty state: a screen
 * that says "nothing completed" for the half-second before the first query returns would be
 * wrong more often than it was right.
 */
@Composable
fun StatsContent(
    summary: StatsSummary?,
    period: StatsPeriod,
    onPickPeriod: (StatsPeriod) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("screen-Stats"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        ScreenHeader(
            title = stringResource(R.string.stats_title),
            titleModifier = Modifier.testTag("stats-header"),
            onBack = onBack,
            backModifier = Modifier.testTag("stats-back"),
        )

        // The chips stay whatever the summary says: an empty week is a reason to look at a longer
        // period, not a dead end.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsPeriod.entries.forEach { option ->
                FilterChip(
                    selected = option == period,
                    onClick = { onPickPeriod(option) },
                    label = { Text(stringResource(option.label)) },
                    modifier = Modifier.testTag("stats-period-${option.name}"),
                )
            }
        }

        // Null means not read yet. A summary for another period means the chip has just been
        // tapped and `stateIn` is still holding the previous period's numbers: drawing them under
        // the new chip would be a lie for as long as the query takes. Every summary carries the
        // period it was counted for, so the screen can simply wait.
        if (summary == null || summary.period != period) return@Column
        if (summary.isEmpty) {
            Text(
                text = stringResource(R.string.stats_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("stats-empty"),
            )
            // Nothing ticked is not nothing done: a week of focusing with no task finished still
            // has its time to show, and the panel itself says nothing when there is none.
            FocusPanel(summary)
            return@Column
        }

        DonePanel(summary)
        OnTimePanel(summary)
        ByListPanel(summary)
        WaitingPanel(summary)
        PlannedTimePanel(summary)
        FocusPanel(summary)
    }
}

private val StatsPeriod.label: Int
    get() = when (this) {
        StatsPeriod.Week -> R.string.stats_period_week
        StatsPeriod.Month -> R.string.stats_period_month
        StatsPeriod.All -> R.string.stats_period_all
    }
