package cz.olda.tasks.data.day

/**
 * The shortest a block is **drawn**, whatever its real length.
 *
 * At a legible scale a fifteen-minute task is a sliver, and the 44 dp touch-target rule and "sized
 * by duration" cannot both hold for short tasks. So nothing is drawn shorter than about one line
 * of text and everything stays grabbable, draggable and resizable — while the label always carries
 * the true range, so the block never lies about what it is.
 */
const val BLOCK_FLOOR_MINUTES = 50

/**
 * The shortest gap worth offering as a drop target. A slot too small to hit is a worse promise
 * than none, so anything under this is left as plain space.
 */
const val SMALLEST_OFFERED_SLOT_MINUTES = 15

/**
 * One of the day's tasks, reduced to what placing it needs. [List.timedTasks] in `DayBusy.kt`
 * builds these, and is the one place that knows a task with no time takes no block and a task with
 * no length counts as half an hour.
 */
data class TimedTask(val id: Long, val startMinute: Int, val lengthMinutes: Int)

/**
 * Where one block goes.
 *
 * [startMinute] and [endMinute] are the truth, for the label. [drawnStartMinute] and
 * [drawnEndMinute] are what is painted, after [BLOCK_FLOOR_MINUTES] is applied — they are what the
 * side-by-side layout and the free slots are worked out from, because what collides on screen is
 * what is drawn and not what is true.
 *
 * [column] of 1 out of [columns] of 3 means "the middle third".
 */
data class PlacedBlock(
    val id: Long,
    val startMinute: Int,
    val endMinute: Int,
    val drawnStartMinute: Int,
    val drawnEndMinute: Int,
    val column: Int,
    val columns: Int,
)

/** A gap in the day, drawn dashed and offered as a drop target. [endMinute] is exclusive. */
data class FreeSlot(val startMinute: Int, val endMinute: Int) {
    val lengthMinutes: Int get() = endMinute - startMinute
}

/** One day, placed: the window it spans, its blocks, and the gaps between them. */
data class DayLayout(
    val window: DayWindow,
    val blocks: List<PlacedBlock>,
    val freeSlots: List<FreeSlot>,
)

/**
 * Places a day's [timed] tasks inside [window] and finds the gaps.
 *
 * Tasks that overlap **once drawn** are laid out side by side at equal widths, keeping their true
 * starts: pushing a later one down would unpin the grid from its own hour ruler, which is the one
 * thing a time grid must not do. Three overlapping tasks are each a third wide.
 */
fun layOutDay(timed: List<TimedTask>, window: DayWindow): DayLayout {
    val drawn = timed
        .map { task ->
            PlacedBlock(
                id = task.id,
                startMinute = task.startMinute,
                endMinute = task.startMinute + task.lengthMinutes,
                drawnStartMinute = task.startMinute,
                drawnEndMinute = task.startMinute + maxOf(task.lengthMinutes, BLOCK_FLOOR_MINUTES),
                column = 0,
                columns = 1,
            )
        }
        .sortedBy { it.drawnStartMinute }

    return DayLayout(
        window = window,
        blocks = drawn.clusters().flatMap { it.inColumns() },
        freeSlots = gapsIn(window, drawn),
    )
}

/**
 * Runs of blocks that form one connected overlapping group. A block joins the run while its drawn
 * start is before the furthest drawn end reached so far; the first that is not starts a new run.
 */
private fun List<PlacedBlock>.clusters(): List<List<PlacedBlock>> {
    val clusters = mutableListOf<MutableList<PlacedBlock>>()
    var reach = Int.MIN_VALUE
    forEach { block ->
        if (clusters.isEmpty() || block.drawnStartMinute >= reach) {
            clusters += mutableListOf(block)
            reach = block.drawnEndMinute
        } else {
            clusters.last() += block
            reach = maxOf(reach, block.drawnEndMinute)
        }
    }
    return clusters
}

/**
 * Gives each block in one cluster the lowest column free at its drawn start, then gives every
 * block in the cluster the same width — so a cluster of three is three thirds, and nobody is
 * pushed out however many overlap.
 */
private fun List<PlacedBlock>.inColumns(): List<PlacedBlock> {
    val endOfColumn = mutableListOf<Int>()
    val placed = map { block ->
        val free = endOfColumn.indexOfFirst { it <= block.drawnStartMinute }
        val column = if (free >= 0) free else endOfColumn.size
        if (free >= 0) endOfColumn[free] = block.drawnEndMinute else endOfColumn += block.drawnEndMinute
        block.copy(column = column)
    }
    return placed.map { it.copy(columns = endOfColumn.size) }
}

/**
 * The gaps inside [window] that no drawn block covers, dropping any shorter than
 * [SMALLEST_OFFERED_SLOT_MINUTES]. Built from the **drawn** ranges through [mergedBusy], so no
 * dashed "drop a task here" can ever sit under a block.
 */
private fun gapsIn(window: DayWindow, blocks: List<PlacedBlock>): List<FreeSlot> {
    val taken = mergedBusy(
        blocks.map { Busy(it.drawnStartMinute, it.drawnEndMinute - it.drawnStartMinute) },
        window.startMinute,
        window.endMinute,
    )

    val slots = mutableListOf<FreeSlot>()
    var open = window.startMinute
    taken.forEach { span ->
        if (span.startMinute > open) slots += FreeSlot(open, span.startMinute)
        open = span.startMinute + span.lengthMinutes
    }
    if (open < window.endMinute) slots += FreeSlot(open, window.endMinute)

    return slots.filter { it.lengthMinutes >= SMALLEST_OFFERED_SLOT_MINUTES }
}
