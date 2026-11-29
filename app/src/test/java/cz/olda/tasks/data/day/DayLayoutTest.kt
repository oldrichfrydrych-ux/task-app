package cz.olda.tasks.data.day

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where every block of a day sits, and where the gaps are. Pure, so the numbers below are the
 * specification and the grid only ever draws what this returns.
 */
class DayLayoutTest {

    private fun window(vararg t: TimedTask) =
        dayWindow(t.map { Busy(it.startMinute, it.lengthMinutes) })

    private fun layout(vararg t: TimedTask) = layOutDay(t.toList(), window(*t))

    @Test fun aBlockKeepsItsTrueStartAndEnd() {
        val block = layout(TimedTask(1, 600, 60)).blocks.single()
        assertEquals(1L, block.id)
        assertEquals(600, block.startMinute)
        assertEquals(660, block.endMinute)
    }

    /**
     * The spec: nothing is drawn shorter than one line of text, so everything can be grabbed —
     * but "the label always carries the true range", so the block never lies about what it is.
     */
    @Test fun aShortBlockIsFlooredButKeepsItsTrueRange() {
        val block = layout(TimedTask(1, 600, 15)).blocks.single()
        assertEquals(600, block.startMinute)
        assertEquals(615, block.endMinute)
        assertEquals(600, block.drawnStartMinute)
        assertEquals(600 + BLOCK_FLOOR_MINUTES, block.drawnEndMinute)
    }

    @Test fun aLongBlockIsNotFloored() {
        val block = layout(TimedTask(1, 600, 120)).blocks.single()
        assertEquals(600, block.drawnStartMinute)
        assertEquals(720, block.drawnEndMinute)
    }

    @Test fun oneBlockAloneIsFullWidth() {
        val block = layout(TimedTask(1, 600, 60)).blocks.single()
        assertEquals(0, block.column)
        assertEquals(1, block.columns)
    }

    @Test fun twoOverlappingBlocksSitSideBySide() {
        val blocks = layout(TimedTask(1, 600, 60), TimedTask(2, 630, 60)).blocks
        assertEquals(listOf(0, 1), blocks.map { it.column })
        assertTrue("both are half width", blocks.all { it.columns == 2 })
    }

    /** Review Focus 2: the spec settles two and leaves the rest here. */
    @Test fun threeOverlappingTasksEachTakeAThird() {
        val blocks = layout(TimedTask(1, 600, 120), TimedTask(2, 610, 120), TimedTask(3, 620, 120)).blocks
        assertEquals(3, blocks.size)
        assertEquals(listOf(0, 1, 2), blocks.map { it.column })
        assertTrue("each a third", blocks.all { it.columns == 3 })
    }

    @Test fun aFourthOverlapDoesNotPushAnyoneOut() {
        val blocks = layout(
            TimedTask(1, 600, 120), TimedTask(2, 610, 120),
            TimedTask(3, 620, 120), TimedTask(4, 630, 120),
        ).blocks
        assertEquals(listOf(1L, 2L, 3L, 4L), blocks.map { it.id })
        assertTrue("each a quarter", blocks.all { it.columns == 4 })
    }

    @Test fun blocksThatDoNotOverlapBothGetFullWidth() {
        val blocks = layout(TimedTask(1, 480, 60), TimedTask(2, 660, 60)).blocks
        assertTrue("each full width", blocks.all { it.columns == 1 && it.column == 0 })
    }

    /**
     * Two fifteen-minute tasks fifteen minutes apart do not overlap in truth, but both floor to
     * the same height and so collide on screen. The spec: they are laid out side by side, keeping
     * their true starts, because pushing the later one down would unpin the grid from its ruler.
     */
    @Test fun twoFlooredBlocksThatOnlyOverlapWhenDrawnSitSideBySide() {
        val blocks = layout(TimedTask(1, 480, 15), TimedTask(2, 495, 15)).blocks
        assertEquals(listOf(480, 495), blocks.map { it.startMinute })
        assertTrue("both floored blocks are half width", blocks.all { it.columns == 2 })
    }

    /** A block the floor does not reach is a block a later one can sit beside at full width. */
    @Test fun aFlooredBlockDoesNotWidenABlockItNeverTouches() {
        val blocks = layout(TimedTask(1, 480, 15), TimedTask(2, 600, 60)).blocks
        assertTrue("neither shares a cluster", blocks.all { it.columns == 1 })
    }

    @Test fun theGapsBetweenBlocksAreFreeSlots() {
        val slots = layout(TimedTask(1, 540, 60), TimedTask(2, 780, 60)).freeSlots
        assertEquals(
            listOf(FreeSlot(480, 540), FreeSlot(600, 780), FreeSlot(840, 1200)),
            slots,
        )
    }

    @Test fun aGapShorterThanFifteenMinutesIsNotOffered() {
        // 09:00-10:00 and 10:10-11:00: the ten minutes between them are plain space.
        val slots = layout(TimedTask(1, 540, 60), TimedTask(2, 610, 50)).freeSlots
        assertEquals(listOf(FreeSlot(480, 540), FreeSlot(660, 1200)), slots)
        assertEquals(15, SMALLEST_OFFERED_SLOT_MINUTES)
    }

    /** Review Focus 1: a day whose tasks are all untimed has no blocks at all. */
    @Test fun aDayWithNoTimedTasksIsOneFreeSlot() {
        val empty = layOutDay(emptyList(), dayWindow(emptyList()))
        assertEquals(emptyList<PlacedBlock>(), empty.blocks)
        assertEquals(listOf(FreeSlot(8 * 60, 20 * 60)), empty.freeSlots)
        assertEquals(DayWindow(8 * 60, 20 * 60), empty.window)
    }

    @Test fun aFullDayHasNoFreeSlots() =
        assertEquals(emptyList<FreeSlot>(), layout(TimedTask(1, 480, 12 * 60)).freeSlots)

    @Test fun theWindowStretchesForAnEarlyTask() {
        val laid = layout(TimedTask(1, 6 * 60 + 30, 60))
        assertEquals(6 * 60 + 30, laid.window.startMinute)
        assertEquals(20 * 60, laid.window.endMinute)
    }

    @Test fun aFreeSlotCarriesHowLongItIs() =
        assertEquals(60, FreeSlot(540, 600).lengthMinutes)

    /**
     * The invariant that replaces the plan's `theFreeSlotsSumToTheFreeMinutes`, which could not
     * hold: slots come from the drawn ranges so none can sit under a block, while the free number
     * comes from the true ones so it does not overstate what a short task costs. See the ledger.
     */
    @Test fun aFreeSlotNeverOverlapsADrawnBlock() {
        val laid = layout(TimedTask(1, 480, 15), TimedTask(2, 600, 60), TimedTask(3, 900, 30))
        laid.freeSlots.forEach { slot ->
            laid.blocks.forEach { block ->
                assertTrue(
                    "slot $slot overlaps block ${block.id}",
                    slot.endMinute <= block.drawnStartMinute || block.drawnEndMinute <= slot.startMinute,
                )
            }
        }
    }

    @Test fun theFreeSlotsNeverTotalMoreThanTheFreeMinutes() {
        val timed = listOf(TimedTask(1, 480, 15), TimedTask(2, 600, 60), TimedTask(3, 900, 30))
        val spans = timed.map { Busy(it.startMinute, it.lengthMinutes) }
        val laid = layOutDay(timed, dayWindow(spans))
        val slotted = laid.freeSlots.sumOf { it.lengthMinutes }
        val free = freeMinutes(spans, laid.window.startMinute, laid.window.endMinute)
        assertTrue("slots $slotted vs free $free", slotted <= free)
    }

    /** With nothing floored the two do agree, which is the case that must not drift. */
    @Test fun theFreeSlotsSumToTheFreeMinutesWhenNothingIsFloored() {
        val timed = listOf(TimedTask(1, 540, 60), TimedTask(2, 780, 120))
        val spans = timed.map { Busy(it.startMinute, it.lengthMinutes) }
        val laid = layOutDay(timed, dayWindow(spans))
        assertEquals(
            freeMinutes(spans, laid.window.startMinute, laid.window.endMinute),
            laid.freeSlots.sumOf { it.lengthMinutes },
        )
    }

    @Test fun theBlocksComeBackInTimeOrder() {
        val blocks = layout(TimedTask(3, 900, 30), TimedTask(1, 540, 60), TimedTask(2, 780, 60)).blocks
        assertEquals(listOf(540, 780, 900), blocks.map { it.startMinute })
    }
}
