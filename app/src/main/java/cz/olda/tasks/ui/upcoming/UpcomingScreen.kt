package cz.olda.tasks.ui.upcoming

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cz.olda.tasks.ui.components.SyncRefreshBox
import cz.olda.tasks.ui.components.FoldedRepeatsRow
import cz.olda.tasks.ui.components.RepeatsChip
import java.time.LocalDate
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.data.UpcomingDay
import cz.olda.tasks.ui.components.EmptyStateText
import cz.olda.tasks.ui.components.FoldingRows
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.components.RowGestures
import cz.olda.tasks.ui.components.rememberFoldingRows
import cz.olda.tasks.ui.components.rememberRowGestures
import cz.olda.tasks.ui.components.rememberTimeColumn
import cz.olda.tasks.ui.components.taskListSection
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Open tasks due after today, a section per day with the date as its header. */
@Composable
fun UpcomingScreen(
    viewModel: UpcomingViewModel,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gestures = rememberRowGestures(viewModel)
    SyncRefreshBox {
        UpcomingContent(
            days = state.days,
            hideRepeats = state.hideRepeats,
            onHideRepeats = viewModel::setHideRepeats,
            onToggleDone = gestures.complete,
            onOpenTask = onOpenTask,
            modifier = modifier,
            gestures = gestures,
        )
    }
}

/**
 * One day's two folds and their two date columns, worked out above the list because a lazy builder
 * block cannot `remember` anything.
 */
private class DayRows(
    val day: UpcomingDay,
    val tasks: FoldingRows,
    val tasksColumn: Dp?,
    val repeats: FoldingRows,
    val repeatsColumn: Dp?,
)

/** The stateless body of [UpcomingScreen]; [days] is null until the first load. */
@Composable
fun UpcomingContent(
    days: List<UpcomingDay>?,
    onToggleDone: (Long) -> Unit,
    onOpenTask: (Long) -> Unit,
    hideRepeats: Boolean = false,
    onHideRepeats: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    gestures: RowGestures? = null,
) {
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault())
    // Which days have been peeked at, for this visit only: the screen's own state, not a setting.
    var peeking by rememberSaveable { mutableStateOf(emptySet<LocalDate>()) }
    // Every one of these has to be called here rather than inside the list: a lazy builder block
    // is not a composable scope, so no `remember` is available down there. Each day's own fold is
    // wrapped in `key`, or a day dropping out would shift every later day's remembered state onto
    // its neighbour.
    val perDay = days.orEmpty().map { day ->
        key(day.date) {
            val tasks = rememberFoldingRows(day.tasks)
            val repeats = rememberFoldingRows(day.hiddenRepeats)
            DayRows(
                day = day,
                tasks = tasks,
                tasksColumn = rememberTimeColumn(tasks.rows, showDate = false),
                repeats = repeats,
                repeatsColumn = rememberTimeColumn(repeats.rows, showDate = false),
            )
        }
    }
    // The side margin the scrolling Column carried for everything below the chip. On each item
    // rather than on the list's `contentPadding`, which would inset ScreenHeader too - and it
    // pads itself.
    val sideMargin = Modifier.padding(horizontal = 20.dp)

    LazyColumn(modifier = modifier.fillMaxSize().testTag("screen-Upcoming")) {
        item(key = "upcoming/header", contentType = "header") {
            ScreenHeader(title = stringResource(R.string.upcoming), titleModifier = Modifier.testTag("upcoming-header"))
        }
        item(key = "upcoming/chip") {
            // The same chip as Today's, reading the same remembered choice.
            Box(modifier = sideMargin) {
                RepeatsChip(hidden = hideRepeats, onToggle = onHideRepeats)
            }
        }
        // What `spacedBy(16.dp)` used to put *between* the blocks below the chip, and the 4.dp the
        // scrolling Column had above the first of them. A lazy list has one arrangement for all of
        // its items, so the gap goes on each block - and is only spent by a block that really
        // draws something, which is why it is a function and not an index.
        var first = true
        fun gap(): Dp = if (first) {
            first = false
            4.dp
        } else {
            16.dp
        }

        perDay.forEach { d ->
            val date = d.day.date
            taskListSection(
                section = "$date",
                title = date.format(formatter),
                rows = d.tasks,
                timeColumn = d.tasksColumn,
                onToggleDone = onToggleDone,
                onClick = onOpenTask,
                headerModifier = Modifier.testTag("upcoming-day-$date"),
                itemModifier = sideMargin,
                gestures = gestures,
                gapAbove = if (d.tasks.isEmpty) 0.dp else gap(),
            )
            // A section with no rows draws no title, so a day whose every task is a hidden repeat
            // would show a bare "1 repeat hidden" with no date on it — and two such days would be
            // indistinguishable. The date goes in on its own.
            if (d.day.tasks.isEmpty() && d.day.hiddenRepeats.isNotEmpty()) {
                val top = gap()
                item(key = "$date/bare-date") {
                    Text(
                        text = date.format(formatter),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = sideMargin.padding(top = top).testTag("upcoming-day-$date"),
                    )
                }
            }
            // One folded row per day, so a day of nothing but repeats still appears and says so.
            if (d.day.hiddenRepeats.isNotEmpty()) {
                val top = gap()
                item(key = "$date/folded") {
                    FoldedRepeatsRow(
                        count = d.day.hiddenRepeats.size,
                        expanded = date in peeking,
                        onToggle = {
                            peeking = if (date in peeking) peeking - date else peeking + date
                        },
                        modifier = sideMargin.padding(top = top).testTag("folded-repeats-$date"),
                    )
                }
                if (date in peeking) {
                    // No `gestures`, as in 0.16 and as Today's own peeked repeats still are. The
                    // old call passed its four arguments by position and let `gestures` default
                    // to null; naming them made it easy to pass one here by mistake, and a
                    // right-hand swipe can be mapped to Smazat - one occurrence of a series
                    // deleted by a gesture that never did anything.
                    taskListSection(
                        section = "repeats/$date",
                        title = null,
                        rows = d.repeats,
                        timeColumn = d.repeatsColumn,
                        onToggleDone = onToggleDone,
                        onClick = onOpenTask,
                        itemModifier = sideMargin,
                        gapAbove = if (d.repeats.isEmpty) 0.dp else gap(),
                    )
                }
            }
        }
        if (days != null && days.isEmpty()) {
            val top = gap()
            item(key = "upcoming/empty") {
                EmptyStateText(
                    text = stringResource(R.string.upcoming_empty),
                    modifier = sideMargin.padding(top = top).testTag("upcoming-empty"),
                )
            }
        }
        // The clearance the old scrolling Column carried as its own bottom padding.
        item(key = "upcoming/bottom") { Spacer(Modifier.height(12.dp)) }
    }
}
