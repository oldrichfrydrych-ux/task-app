package cz.olda.tasks.ui.quickadd

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The figure the sheet reserves for a keyboard that is not on screen yet.
 *
 * Worth a test of its own because the rule is not the obvious one. It keeps the *tallest*
 * keyboard it has ever seen rather than the most recent, so that a figure which is too small can
 * never let the keyboard cover the field — and because the sheet is meant to stay one shape
 * whatever the keyboard does, that height is then held for the rest of the run.
 */
class KeyboardReserveTest {

    @Test fun nothingIsRememberedUntilAKeyboardHasBeenSeen() {
        assertEquals(0.dp, KeyboardReserve().height)
    }

    @Test fun aKeyboardThatHasBeenSeenIsRemembered() {
        val reserve = KeyboardReserve()
        reserve.sawKeyboard(400.dp)
        assertEquals(400.dp, reserve.height)
    }

    @Test fun theTallestKeyboardSeenIsWhatIsKeptNotTheLast() {
        val reserve = KeyboardReserve()
        reserve.sawKeyboard(400.dp)
        reserve.sawKeyboard(300.dp)
        // A shorter keyboard later in the session leaves a gap; a figure that was too small would
        // let the keyboard cover the field, which is the worse of the two.
        assertEquals(400.dp, reserve.height)
    }

    @Test fun aTallerKeyboardRaisesTheFigure() {
        val reserve = KeyboardReserve()
        reserve.sawKeyboard(300.dp)
        reserve.sawKeyboard(500.dp)
        assertEquals(500.dp, reserve.height)
    }
}
