package cz.olda.tasks.ui.today.day

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One gesture at a time, and nothing written unless the gesture that started is the one that ends.
 *
 * The lift already refused a second lift; the resize had no such guard and no way back. Both live
 * on the same holder, so both are tested here — on the PC, because none of it needs a screen.
 */
class DayDragStateTest {

    private fun lifted(id: Long = 1L) = DayDragState().also {
        it.lift(id = id, rootX = 10f, rootY = 10f, grabY = 0f)
    }

    @Test fun aResizeStartsAndReportsItsLength() {
        val drag = DayDragState()

        assertTrue(drag.startResize(7L))
        drag.previewResize(7L, 90)

        assertEquals(7L, drag.resizingTaskId)
        assertEquals(90, drag.previewLengthMinutes)
        assertEquals(90, drag.endResize(7L))
    }

    @Test fun endResizeClearsThePreview() {
        val drag = DayDragState()
        drag.startResize(7L)
        drag.previewResize(7L, 90)

        drag.endResize(7L)

        assertNull(drag.resizingTaskId)
        assertNull(drag.previewLengthMinutes)
    }

    @Test fun abandonResizeWritesNothing() {
        val drag = DayDragState()
        drag.startResize(7L)
        drag.previewResize(7L, 90)

        drag.abandonResize()

        assertNull(drag.resizingTaskId)
        assertNull(drag.previewLengthMinutes)
        assertNull("nothing left to write", drag.endResize(7L))
    }

    @Test fun endResizeIgnoresAnIdThatIsNotResizing() {
        val drag = DayDragState()
        drag.startResize(7L)
        drag.previewResize(7L, 90)

        assertNull(drag.endResize(8L))
        assertEquals("and the real one is untouched", 7L, drag.resizingTaskId)
    }

    @Test fun previewFromAnotherIdIsIgnored() {
        val drag = DayDragState()
        drag.startResize(7L)
        drag.previewResize(7L, 90)

        drag.previewResize(8L, 15)

        assertEquals(90, drag.previewLengthMinutes)
    }

    /** Review Focus 2: one gesture at a time. */
    @Test fun aResizeIsRefusedWhileABlockIsInTheAir() {
        val drag = lifted(id = 1L)

        assertFalse(drag.startResize(2L))
        assertNull(drag.resizingTaskId)
    }

    @Test fun aLiftIsRefusedWhileAResizeIsInFlight() {
        val drag = DayDragState()
        drag.startResize(7L)

        drag.lift(id = 8L, rootX = 10f, rootY = 10f, grabY = 0f)

        assertNull(drag.liftedTaskId)
    }

    @Test fun aSecondResizeIsRefusedWhileOneIsInFlight() {
        val drag = DayDragState()
        drag.startResize(7L)

        assertFalse(drag.startResize(8L))
        assertEquals(7L, drag.resizingTaskId)
    }

    /**
     * A gesture that moved can never also be a tap, so the guard that stops an abandoned long
     * press opening the task must let go the moment the finger does move. It used to be cleared
     * only by the tap it suppressed, so the **next** tap on that block — after a perfectly normal
     * drag — was swallowed and nothing happened.
     */
    @Test fun movingClearsTheGuardOnTheNextTap() {
        val drag = lifted(id = 1L)

        drag.moveTo(10f, 40f)
        drag.abandon()

        assertFalse("a tap after a drag that moved must get through", drag.consumeLift(1L))
    }

    @Test fun aLongPressThatWentNowhereStillSuppressesItsTap() {
        val drag = lifted(id = 1L)

        drag.abandon()

        assertTrue(drag.consumeLift(1L))
        assertFalse("and only once", drag.consumeLift(1L))
    }

    @Test fun aTapOnAnotherBlockIsNeverSuppressed() {
        val drag = lifted(id = 1L)
        drag.abandon()

        assertFalse(drag.consumeLift(2L))
    }

    @Test fun aResizeCanStartOnceTheLiftIsOver() {
        val drag = lifted(id = 1L)
        drag.abandon()

        assertTrue(drag.startResize(2L))
    }
}
