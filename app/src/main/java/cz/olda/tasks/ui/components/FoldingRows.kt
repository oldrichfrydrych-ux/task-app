package cz.olda.tasks.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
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
 * How long after the hold a held row is dropped even if no item is on screen to say it folded.
 *
 * A row normally reports its own end: the fold finishes, `onGone` fires, the row is forgotten. In a
 * lazy list it may not be there to report anything - scrolled out of sight, its item disposed
 * mid-fold - and a row nobody drops is a row that comes back struck through the next time Olda
 * scrolls past. So the holder waits this long after the hold and drops it anyway.
 *
 * It is a backstop, not the fold's clock: [FoldClockTest] pins it at half again the fold of a tall
 * row, so it never snatches a row away while it is still collapsing on screen. The margin is the
 * point - a tall two-line title folds for 299 ms, and this clock counts in real time while the
 * animation advances on frame time, so a janky stretch must not be able to close the gap.
 */
internal const val FoldCeilingMillis = 600L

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
    private val collapsingIds: MutableMap<Long, Boolean>,
    private val tracker: CompletionTracker,
    private val animate: Boolean,
) {
    val isEmpty: Boolean get() = rows.isEmpty()

    /** A row that was not in the first load and is not on its way out has arrived, so it unfurls. */
    fun entering(row: Folding): Boolean =
        animate && !row.leaving && row.item.task.id !in firstLoad

    /** True once the hold has elapsed: this row should be collapsing now, on screen or not. */
    fun collapsing(row: Folding): Boolean = collapsingIds[row.item.task.id] == true

    fun gone(id: Long) {
        held.remove(id)
        collapsingIds.remove(id)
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
    val collapsing = remember { mutableStateMapOf<Long, Boolean>() }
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
        // A row that came back - undo - is no longer folding, and is not collapsing either.
        held.keys.filter { it in present }.forEach {
            held.remove(it)
            collapsing.remove(it)
        }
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

    // The fold's clock lives here, above the items, and not in the row it belongs to. In a lazy
    // list the folding row is an item like any other, so Olda scrolling past it disposes it - and a
    // timer in a disposed composition never fires. The row would be left in `held` for good and
    // would come back struck through every time he scrolled back to it.
    //
    // `key(id)` is what makes each held row its own clock: one `LaunchedEffect` per id, started
    // when the row is held and cancelled when it is removed, whether by its own fold or by undo.
    held.keys.sorted().forEach { id ->
        key(id) {
            LaunchedEffect(id) {
                // Fill the circle and strike the title first; collapse once that has registered.
                delay(HoldMillis)
                collapsing[id] = true
                // And if there is no row on screen to say the fold ended, end it here.
                delay(FoldCeilingMillis)
                held.remove(id)
                collapsing.remove(id)
                if (tracker.justActedOn?.id == id) tracker.justActedOn = null
            }
        }
    }

    return FoldingRows(rows, memory.firstLoad, held, collapsing, tracker, animate)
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
    collapsing: Boolean,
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
    // Seeded from `collapsing`, not only from `entering`: a row whose hold has already elapsed
    // while it was off screen must not arrive open and fold a second time. It arrives closed.
    val state = remember { MutableTransitionState(!entering && !collapsing) }

    LaunchedEffect(collapsing) { state.targetState = !collapsing }

    if (collapsing && state.isIdle && !state.currentState) {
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

