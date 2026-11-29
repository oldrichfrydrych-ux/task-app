package cz.olda.tasks.data.day

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The merge that [freeMinutes] used to do inside itself, lifted out so the grid's dashed free
 * slots use the same one. One merge function over two inputs — the true spans for the number, the
 * drawn ones for the slots — is what stops a second traversal drifting from the first.
 */
class MergedBusyTest {

    private fun merge(vararg busy: Busy) = mergedBusy(busy.toList(), DAY_START_MINUTE, DAY_END_MINUTE)

    @Test fun overlappingSpansComeBackAsOne() =
        assertEquals(listOf(Busy(600, 90)), merge(Busy(600, 60), Busy(630, 60)))

    @Test fun touchingSpansComeBackAsOne() =
        assertEquals(listOf(Busy(600, 120)), merge(Busy(600, 60), Busy(660, 60)))

    @Test fun aSpanInsideAnotherAddsNothing() =
        assertEquals(listOf(Busy(600, 120)), merge(Busy(600, 120), Busy(630, 30)))

    @Test fun spansApartStayApartAndComeBackInOrder() =
        assertEquals(
            listOf(Busy(600, 60), Busy(900, 45)),
            merge(Busy(900, 45), Busy(600, 60)),
        )

    @Test fun spansOutsideTheWindowAreDropped() {
        assertEquals(emptyList<Busy>(), merge(Busy(6 * 60, 60)))
        assertEquals(emptyList<Busy>(), merge(Busy(21 * 60, 60)))
    }

    @Test fun aSpanStraddlingTheEdgeIsClippedToTheWindow() =
        assertEquals(listOf(Busy(8 * 60, 30)), merge(Busy(7 * 60 + 30, 60)))

    @Test fun emptyAndNegativeSpansAreDropped() {
        assertEquals(emptyList<Busy>(), merge(Busy(600, 0)))
        assertEquals(emptyList<Busy>(), merge(Busy(600, -30)))
    }

    @Test fun anInvertedWindowMergesToNothing() =
        assertEquals(emptyList<Busy>(), mergedBusy(listOf(Busy(600, 60)), 720, 600))

    /** The refactor's contract: [freeMinutes] is the window less the sum of what this returns. */
    @Test fun freeMinutesIsStillTheWindowLessTheMerge() {
        val busy = listOf(Busy(600, 60), Busy(630, 60), Busy(900, 45))
        val taken = mergedBusy(busy, DAY_START_MINUTE, DAY_END_MINUTE).sumOf { it.lengthMinutes }
        assertEquals(12 * 60 - taken, freeMinutes(busy))
        assertEquals(12 * 60 - 135, freeMinutes(busy))
    }
}
