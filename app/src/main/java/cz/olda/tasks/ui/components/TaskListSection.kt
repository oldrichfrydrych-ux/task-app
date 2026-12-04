package cz.olda.tasks.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import kotlinx.coroutines.delay

/**
 * How long a completed row stays visible, filled and struck through, before it collapses.
 * Short enough not to delay anything, long enough to read as "done" rather than as "gone".
 */
private const val HoldMillis = 120L

/**
 * A row held past its data so it can fold: where in the list it was when it left, and whether
 * what took it away was a completion - which is what decides if it folds struck through.
 */
private class Folding(val item: TaskWithList, val index: Int, val asDone: Boolean = false)

/** What this section has seen, outside snapshot state so writing it costs no recomposition. */
private class RowMemory {
    var last: List<TaskWithList> = emptyList()

    /**
     * The ids that were in the first non-empty list. Every screen composes its sections with
     * an empty list before Room answers, so "has this section settled yet" cannot be a flag
     * set after the first composition: it would mark the real first load as new and unfurl
     * the whole list. Belonging to that first load is a property of the row, not of a moment.
     */
    val firstLoad = mutableSetOf<Long>()
    var loaded = false
}

/**
 * A header (tagged with [headerModifier]) and its rows, each showing its date when [showDate]
 * and its list name unless [showList] is off - which is for screens where every row is in the
 * same list, such as the Inbox.
 * Renders nothing at all when there is nothing to show.
 *
 * A row Olda acted on does not simply vanish. Ticking it, or swiping it to *Hotovo* or *Smazat*,
 * writes to the repository, which re-emits this list without that row - so the row has to outlive
 * its own data to animate at all: the section keeps drawing it, as done, until it has folded away.
 * Only rows he acted on are held - rows leave for many other reasons, and folding a search result
 * on every keystroke would be absurd - which is what [LocalCompletionTracker] is for. The header
 * is held too, so it cannot disappear out from over a row that is still folding.
 */
@Composable
fun TaskListSection(
    title: String?,
    items: List<TaskWithList>,
    onToggleDone: (Long) -> Unit,
    onClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    showDate: Boolean = false,
    showList: Boolean = true,
    gestures: RowGestures? = null,
) {
    val animate = LocalAnimationsEnabled.current
    val tracker = LocalCompletionTracker.current
    val folding = remember { mutableStateMapOf<Long, Folding>() }
    val memory = remember { RowMemory() }

    remember(items) {
        val present = items.mapTo(mutableSetOf()) { it.task.id }
        val actedOn = tracker.justActedOn
        if (animate && actedOn != null && actedOn.id !in present) {
            val wasAt = memory.last.indexOfFirst { it.task.id == actedOn.id }
            if (wasAt >= 0) {
                folding[actedOn.id] = Folding(memory.last[wasAt], wasAt, actedOn.asDone)
            }
        }
        // A row that came back - undo - is no longer folding.
        folding.keys.filter { it in present }.forEach { folding.remove(it) }
        if (!memory.loaded && items.isNotEmpty()) {
            memory.loaded = true
            memory.firstLoad.addAll(present)
        }
        memory.last = items
        Unit
    }

    if (items.isEmpty() && folding.isEmpty()) return

    // One ordered list, with each held row spliced back where it was. Drawing the held rows
    // after the live ones would send the row Olda just ticked to the bottom of its section
    // before it folded, which only looks right when it was the last row anyway.
    val rows = buildList {
        items.forEach { add(Folding(it, -1)) }
        folding.values.sortedBy { it.index }.forEach { held ->
            add(held.index.coerceIn(0, size), held)
        }
    }

    // One date column for the whole section, as wide as its widest date, so the titles start in
    // the same place instead of stepping in and out with the length of each row's date. A row
    // cannot work this out by itself: what decides it is what its neighbours say.
    val measurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    // Both of a row's lines count: the day and the time of day sit one above the other, so the
    // column has to hold whichever of them is wider.
    val timeLines = rows.flatMap { rowTime(it.item.task, showDate).lines }
    val timeColumn = remember(timeLines, timeStyle, density) {
        val widest = timeLines
            .maxOfOrNull { measurer.measure(it, timeStyle, softWrap = false).size.width }
            ?: 0
        if (widest > 0) with(density) { widest.toDp() } else null
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = headerModifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        rows.forEach { row ->
            val id = row.item.task.id
            val isFolding = row.index >= 0
            key(id) {
                FoldingRow(
                    item = row.item,
                    folding = isFolding,
                    entering = animate && !isFolding && id !in memory.firstLoad,
                    showDate = showDate,
                    showList = showList,
                    timeColumn = timeColumn,
                    onToggleDone = { if (!isFolding) onToggleDone(id) },
                    onClick = { if (!isFolding) onClick(id) },
                    asDone = row.asDone,
                    gestures = gestures,
                    onGone = {
                        folding.remove(id)
                        // Stop remembering the gesture once its row has gone, or the same task
                        // restored and later re-filed would fold on a departure nobody asked for.
                        if (tracker.justActedOn?.id == id) tracker.justActedOn = null
                    },
                )
            }
        }
    }
}

@Composable
private fun FoldingRow(
    item: TaskWithList,
    folding: Boolean,
    entering: Boolean,
    showDate: Boolean,
    showList: Boolean,
    timeColumn: Dp?,
    asDone: Boolean,
    gestures: RowGestures?,
    onToggleDone: () -> Unit,
    onClick: () -> Unit,
    onGone: () -> Unit,
) {
    val state = remember { MutableTransitionState(!entering) }

    LaunchedEffect(folding) {
        if (folding) {
            // Fill the circle and strike the title first; collapse once that has registered.
            delay(HoldMillis)
            state.targetState = false
        } else {
            state.targetState = true
        }
    }

    if (folding && state.isIdle && !state.currentState) {
        SideEffect { onGone() }
    }

    AnimatedVisibility(
        visibleState = state,
        // The height on both sides is [AppMotion.rowFold]; only the fade differs, because the
        // words should be gone before the gap is, not with it.
        enter = expandVertically(AppMotion.rowFoldIn()) + fadeIn(AppMotion.effects()),
        exit = shrinkVertically(AppMotion.rowFoldOut()) + fadeOut(AppMotion.fastEffects()),
    ) {
        val row: @Composable () -> Unit = {
            TaskRow(
                item = item,
                onToggleDone = onToggleDone,
                onClick = onClick,
                showDate = showDate,
                showList = showList,
                timeColumn = timeColumn,
                // Folding is not the same as completed: a row on its way out after *Zítra* keeps
                // its own look, because it is still a task waiting for him.
                showAsDone = folding && asDone,
                onLongClick = gestures?.let { g -> { g.onLongPress(item) } },
            )
        }
        if (gestures != null) {
            // Inside the fold, not around it, and kept for the fold as well as before it: a row
            // the swipe has already carried off the edge must not spring back into place to
            // collapse. What Olda sees close is the gap it left.
            SwipeActionBox(onAction = { if (!folding) gestures.onSwipe(item, it) }) { row() }
        } else {
            row()
        }
    }
}
