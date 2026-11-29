package cz.olda.tasks.ui.quickadd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The quick-add sheet remembers a length Olda picked in one saved-state key: "" means he has not
 * touched the chip and the parser decides, "none" means he chose No length, anything else is the
 * minutes.
 *
 * The case that matters here is the fourth one nobody meant to create: a stored value that is
 * **neither**. It used to come back pinned with no length — indistinguishable from "he chose No
 * length" — which locks the parser out of the field until it is emptied.
 */
class LengthPinTest {

    @Test fun anUntouchedChipLetsTheParserDecide() {
        val pin = LengthPin.of(UNPINNED)
        assertFalse(pin.pinned)
        assertNull(pin.minutes)
    }

    @Test fun noLengthIsPinnedWithNoMinutes() {
        val pin = LengthPin.of(NO_LENGTH)
        assertTrue(pin.pinned)
        assertNull(pin.minutes)
    }

    @Test fun aNumberIsPinnedAtThatManyMinutes() {
        val pin = LengthPin.of("45")
        assertTrue(pin.pinned)
        assertEquals(45, pin.minutes)
    }

    /** The hole: a value that is not a number and not "none" must not become a sticky null. */
    @Test fun aValueThatCannotBeReadLetsTheParserDecide() {
        listOf("banana", "45min", "", " ", "-", "9999999999999").forEach { stored ->
            if (stored == UNPINNED) return@forEach
            val pin = LengthPin.of(stored)
            assertFalse("'$stored' should not pin the chip", pin.pinned)
            assertNull("'$stored' should carry no minutes", pin.minutes)
        }
    }
}
