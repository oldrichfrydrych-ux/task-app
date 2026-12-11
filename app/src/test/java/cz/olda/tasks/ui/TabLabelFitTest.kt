package cz.olda.tasks.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the bar keeps its labels. The numbers are the ones measured on Olda's phone with five tabs
 * (354 dp wide at 560 dpi, font scale 0.9): a tab is 185 px across and "Upcoming" is 177.5 px of text, which is
 * wider than the part of a tab the selected pill leaves straight.
 */
class TabLabelFitTest {

    private val inset = 14

    @Test
    fun labelsStayWhenEveryOneFitsInsideTheTab() {
        assertTrue(tabLabelsFit(listOf(105, 98, 85, 104), tabWidth = 185, inset = inset))
    }

    @Test
    fun oneLabelThatDoesNotFitTakesAllOfThemOff() {
        // "Upcoming" among the rest: 177 of the 157 left once the pill's curve is allowed for.
        assertFalse(tabLabelsFit(listOf(105, 178, 98, 85, 104), tabWidth = 185, inset = inset))
    }

    @Test
    fun aLabelExactlyAsWideAsTheRoomFits() {
        assertTrue(tabLabelsFit(listOf(157), tabWidth = 185, inset = inset))
        assertFalse(tabLabelsFit(listOf(158), tabWidth = 185, inset = inset))
    }
}
