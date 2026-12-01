package cz.olda.tasks.ui.quickadd

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How tall the soft keyboard was the last time the add-task sheet saw it.
 *
 * The sheet has to be the height it will keep from its very first frame. Otherwise Material
 * settles it around the content it can measure — no keyboard yet — and the keyboard then pushes it
 * somewhere else, which is the two movements the sheet is being rebuilt to stop. Android has no way
 * to ask how tall a *hidden* keyboard is, so the sheet reserves the height it measured last time
 * and keeps the figure up to date as it sees it.
 *
 * Held by whoever outlives the sheet — the shell — so closing and reopening keeps the figure. Two
 * known limits, both deliberate:
 *
 * - **The first opening after a cold start has nothing to reserve** and still steps. There is no
 *   honest value to start from: a hard-coded guess would be wrong on his next phone, and wrong in
 *   landscape on this one.
 * - **It keeps the tallest keyboard it has seen**, rather than the last. A figure that is too
 *   small would let the keyboard cover the field, which is worse than the gap left behind by
 *   switching to a shorter keyboard mid-session.
 * - **The figure is held whether or not a keyboard is on screen.** Dismissing the keyboard with
 *   Back does not close the sheet, and the sheet then stands at its full height with the room
 *   still reserved — a keyboard-sized gap under the buttons. That is the cost of the direction
 *   Olda chose: "the sheet comes up taller and stays one shape whatever the keyboard does". A
 *   reserve that followed the keyboard down would also follow it down every time a picker opened,
 *   since a dialog takes focus and drops the IME, and that is two movements on every chip tap
 *   against one gap on a path that is one more Back press from gone.
 */
class KeyboardReserve {
    /** The tallest keyboard seen so far, or zero before one has been seen. */
    var height: Dp by mutableStateOf(0.dp)
        private set

    /** Records a keyboard we can now see. Shorter ones are ignored; see the class note. */
    fun sawKeyboard(seen: Dp) {
        if (seen > height) height = seen
    }
}
