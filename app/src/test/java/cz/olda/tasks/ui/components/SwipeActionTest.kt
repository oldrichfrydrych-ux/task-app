package cz.olda.tasks.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which action sits on which side of a row, and what happens when Olda moves one.
 *
 * The rule he settled on 4 December: a side holds one action, and picking an action the **other**
 * side already holds swaps the two rather than letting the same action sit on both. The
 * alternative was a silent duplicate or an error message, and neither is what he meant by moving
 * an action from one side to the other.
 *
 * [SwipeAction.None] is the exception: "nothing" is not an action, so both sides may be empty.
 */
class SwipeActionTest {

    @Test
    fun `an unknown stored value reads as the default`() {
        assertEquals(SwipeAction.Done, SwipeAction.fromStored("rozsviť", SwipeAction.Done))
        assertEquals(SwipeAction.Reschedule, SwipeAction.fromStored(null, SwipeAction.Reschedule))
        assertEquals(SwipeAction.Delete, SwipeAction.fromStored("", SwipeAction.Delete))
    }

    @Test
    fun `every action survives a trip through its stored name`() {
        SwipeAction.entries.forEach { action ->
            assertEquals(action, SwipeAction.fromStored(action.stored, SwipeAction.None))
        }
    }

    @Test
    fun `the defaults are done on the right and reschedule on the left`() {
        assertEquals(SwipeAction.Done, SwipeMapping.Default.right)
        assertEquals(SwipeAction.Reschedule, SwipeMapping.Default.left)
    }

    @Test
    fun `picking the action the other side holds swaps them`() {
        val swapped = SwipeMapping.Default.withPick(SwipeSide.Left, SwipeAction.Done)

        assertEquals(SwipeAction.Done, swapped.left)
        assertEquals(SwipeAction.Reschedule, swapped.right)
    }

    @Test
    fun `picking none does not swap anything`() {
        val mapping = SwipeMapping(right = SwipeAction.None, left = SwipeAction.Reschedule)

        val both = mapping.withPick(SwipeSide.Left, SwipeAction.None)

        assertEquals(SwipeAction.None, both.left)
        assertEquals(SwipeAction.None, both.right)
    }

    @Test
    fun `picking what this side already holds changes nothing`() {
        assertEquals(
            SwipeMapping.Default,
            SwipeMapping.Default.withPick(SwipeSide.Right, SwipeAction.Done),
        )
    }

    @Test
    fun `picking an action neither side holds just takes that side`() {
        val mapping = SwipeMapping.Default.withPick(SwipeSide.Right, SwipeAction.Delete)

        assertEquals(SwipeAction.Delete, mapping.right)
        assertEquals(SwipeAction.Reschedule, mapping.left)
    }
}
