package cz.olda.tasks.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where the pill may be drawn: the slice of the row the thumb has actually opened.
 *
 * The row has no background of its own - in the mockups it sits straight on the page - so a pill
 * drawn behind it shows *through* it rather than being hidden by it. Olda saw that on 4 December:
 * the pill hung in the space while the row sprang back, and then vanished all at once when the
 * row landed. Clipping what is drawn to the gap gives the pill the only honest place to be, and
 * closes it continuously as the row returns, so there is nothing left to vanish.
 *
 * This is the geometry on its own. It is deliberately not the measurement: the pill is still
 * measured against the whole row, so the word inside it is never laid out into a sliver and
 * broken mid-way - it is simply revealed as the gap widens.
 */
class SwipeGapTest {

    @Test
    fun `a swipe to the right opens the gap at the left edge`() {
        assertEquals(0f to 30f, revealedGap(offset = 30f, width = 100f))
    }

    @Test
    fun `a swipe to the left opens the gap at the right edge`() {
        assertEquals(70f to 100f, revealedGap(offset = -30f, width = 100f))
    }

    @Test
    fun `a row back in its place opens nothing at all`() {
        assertEquals(0f to 0f, revealedGap(offset = 0f, width = 100f))
    }

    @Test
    fun `a swipe carrying the row off the edge never opens more than the row`() {
        assertEquals(0f to 100f, revealedGap(offset = 150f, width = 100f))
        assertEquals(0f to 100f, revealedGap(offset = -150f, width = 100f))
    }

    /** A row that has not been measured yet has no gap to speak of. */
    @Test
    fun `a row of no width opens nothing`() {
        assertEquals(0f to 0f, revealedGap(offset = 30f, width = 0f))
    }
}
