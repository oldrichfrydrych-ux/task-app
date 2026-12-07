package cz.olda.tasks.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How many titles a 2x2 box has room for.
 *
 * The numbers themselves belong to the device test, which measures the real `TextView`s in the
 * real layout; what is pinned here is the shape of the answer, which is what a widget on a home
 * screen depends on: never more rows than the widget has, never a negative number, never more
 * rows in a smaller box, and fewer rows as the text grows.
 */
class RowsThatFitTest {

    @Test
    fun aBoxThatCouldHoldAnythingStillOnlyGetsThreeRows() {
        assertEquals(3, rowsThatFit(heightDp = 600, fontScale = 1f))
    }

    @Test
    fun aBoxWithNoRoomAsksForNoRows() {
        assertEquals(0, rowsThatFit(heightDp = 20, fontScale = 1f))
        assertTrue("never a negative number of rows", rowsThatFit(heightDp = 0, fontScale = 4f) >= 0)
    }

    @Test
    fun aTallerBoxNeverShowsFewerRows() {
        val rows = (40..240 step 10).map { rowsThatFit(heightDp = it, fontScale = 1f) }

        assertEquals("a taller box must never show fewer rows", rows.sorted(), rows)
    }

    /**
     * The "+N more" line is paid for only when there is something to say. Three titles and three
     * rows need no such line, and a widget that reserved one anyway would drop a title it had
     * room for - and then have to say "+1 more" after all.
     */
    @Test
    fun theMoreLineIsOnlyPaidForWhenSomethingIsCutOff() {
        val box = 112

        assertTrue(
            "three titles that fit must not be cut to make room for a line about them",
            rowsThatFit(heightDp = box, fontScale = 1f, titles = 3) >=
                rowsThatFit(heightDp = box, fontScale = 1f, titles = 40),
        )
    }

    /** The whole point: doubling the text size is a box that holds less, not rows drawn outside it. */
    @Test
    fun largerTextMeansFewerRowsInTheSameBox() {
        val normal = rowsThatFit(heightDp = 160, fontScale = 1f)
        val doubled = rowsThatFit(heightDp = 160, fontScale = 2f)

        assertTrue("$doubled rows at 2x against $normal at 1x", doubled < normal)
    }
}
