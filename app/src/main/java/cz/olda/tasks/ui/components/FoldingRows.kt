package cz.olda.tasks.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import kotlinx.coroutines.delay

/**
 * How long a completed row stays visible, filled and struck through, before it collapses.
 * Short enough not to delay anything, long enough to read as "done" rather than as "gone".
 */
internal const val HoldMillis = 120L

/**
 * A row held past its data so it can fold: where in the list it was when it left, and whether
 * what took it away was a completion - which is what decides if it folds struck through.
 */
internal class Folding(val item: TaskWithList, val index: Int, val asDone: Boolean = false) {
    /** True when this row has no data behind it any more and is only here to fold. */
    val leaving: Boolean get() = index >= 0
}

/** What a list has seen, outside snapshot state so writing it costs no recomposition. */
private class RowMemory {
    var last: List<TaskWithList> = emptyList()

    /**
     * The ids that were in the first non-empty list. Every screen composes its rows with an
     * empty list before Room answers, so "has this list settled yet" cannot be a flag set after
     * the first composition: it would mark the real first load as new and unfurl everything.
     * Belonging to that first load is a property of the row, not of a moment.
     */
    val firstLoad = mutableSetOf<Long>()
    var loaded = false
}

/**
 * The rows a list should draw, which is not quite the rows it was given.
 *
 * A row Olda acted on does not simply vanish. Ticking it, or swiping it to *Hotovo* or *Smazat*,
 * writes to the repository, which re-emits the list without that row - so the row has to outlive
 * its own data to animate at all. Only rows he acted on are held: rows leave for many other
 * reasons, and folding a search result on every keystroke would be absurd, which is what
 * [LocalCompletionTracker] is for.
 */
internal class FoldingRows(
    val rows: List<Folding>,
    private val firstLoad: Set<Long>,
    private val held: MutableMap<Long, Folding>,
    private val tracker: CompletionTracker,
    private val animate: Boolean,
) {
    val isEmpty: Boolean get() = rows.isEmpty()

    /** A row that was not in the first load and is not on its way out has arrived, so it unfurls. */
    fun entering(row: Folding): Boolean =
        animate && !row.leaving && row.item.task.id !in firstLoad

    fun gone(id: Long) {
        held.remove(id)
        // Stop remembering the gesture once its row has gone, or the same task restored and
        // later re-filed would fold on a departure nobody asked for.
        if (tracker.justActedOn?.id == id) tracker.justActedOn = null
    }
}

/**
 * Both places that draw task rows call this: [TaskListSection], and the Day view's overdue strip.
 * The strip drew its rows straight until it was measured against the spec - "a row that leaves
 * because of a gesture folds, whichever gesture it was" - and on a Today screen whose tasks are
 * mostly overdue, the strip is where nearly every tick lands.
 */
@Composable
internal fun rememberFoldingRows(items: List<TaskWithList>): FoldingRows {
    val animate = LocalAnimationsEnabled.current
    val tracker = LocalCompletionTracker.current
    val held = remember { mutableStateMapOf<Long, Folding>() }
    val memory = remember { RowMemory() }

    remember(items) {
        val present = items.mapTo(mutableSetOf()) { it.task.id }
        val actedOn = tracker.justActedOn
        if (animate && actedOn != null && actedOn.id !in present) {
            val wasAt = memory.last.indexOfFirst { it.task.id == actedOn.id }
            if (wasAt >= 0) {
                held[actedOn.id] = Folding(memory.last[wasAt], wasAt, actedOn.asDone)
            }
        }
        // A row that came back - undo - is no longer folding.
        held.keys.filter { it in present }.forEach { held.remove(it) }
        if (!memory.loaded && items.isNotEmpty()) {
            memory.loaded = true
            memory.firstLoad.addAll(present)
        }
        memory.last = items
        Unit
    }

    // One ordered list, with each held row spliced back where it was. Drawing the held rows
    // after the live ones would send the row Olda just ticked to the bottom before it folded,
    // which only looks right when it was the last row anyway.
    val rows = buildList {
        items.forEach { add(Folding(it, -1)) }
        held.values.sortedBy { it.index }.forEach { row ->
            add(row.index.coerceIn(0, size), row)
        }
    }

    return FoldingRows(rows, memory.firstLoad, held, tracker, animate)
}

/**
 * One row, with the fold around it.
 *
 * [timeColumn] is the shared date column a section measures for all its rows; the overdue strip
 * has none and passes null, so each of its rows is as wide as its own date.
 */
@Composable
internal fun FoldingRow(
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
    modifier: Modifier = Modifier,
) {
    val state = remember { MutableTransitionState(!entering) }

    LaunchedEffectOnFolding(folding, state)

    if (folding && state.isIdle && !state.currentState) {
        SideEffect { onGone() }
    }

    AnimatedVisibility(
        modifier = modifier,
        visibleState = state,
        // The height on both sides is the row fold; only the fade differs, because the words
        // should be gone before the gap is, not with it.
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

/** Separate so the transition's own state is the only thing the effect keys on. */
@Composable
private fun LaunchedEffectOnFolding(folding: Boolean, state: MutableTransitionState<Boolean>) {
    androidx.compose.runtime.LaunchedEffect(folding) {
        if (folding) {
            // Fill the circle and strike the title first; collapse once that has registered.
            delay(HoldMillis)
            state.targetState = false
        } else {
            state.targetState = true
        }
    }
}
