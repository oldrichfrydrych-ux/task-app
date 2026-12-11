package cz.olda.tasks.data.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietRestoreTest {
    private val all = QuietRestore.FILTER_ALL
    private val priority = QuietRestore.FILTER_PRIORITY
    private val alarmsOnly = 4

    @Test fun nothingIsRestoredWhileASessionIsRunning() {
        assertNull(QuietRestore.decide(stored = all, current = priority, hasRunning = true, hasOpenBreak = false))
    }

    @Test fun nothingIsRestoredDuringABreak() {
        assertNull(QuietRestore.decide(stored = all, current = priority, hasRunning = false, hasOpenBreak = true))
    }

    @Test fun nothingIsRestoredWhileASessionAndABreakAreBothOpen() {
        assertNull(QuietRestore.decide(stored = all, current = priority, hasRunning = true, hasOpenBreak = true))
    }

    @Test fun theStoredFilterIsRestoredWhenNeitherIsOpen() {
        assertEquals(all, QuietRestore.decide(stored = all, current = priority, hasRunning = false, hasOpenBreak = false))
    }

    @Test fun nothingIsStoredOrRestoredWhenDoNotDisturbWasAlreadyOn() {
        // Already on: the app does not engage, so nothing is stored, so nothing is ever put back.
        assertFalse(QuietRestore.mayEngage(alarmsOnly))
        assertFalse(QuietRestore.mayEngage(priority))
        assertTrue(QuietRestore.mayEngage(all))
        assertNull(QuietRestore.decide(stored = null, current = alarmsOnly, hasRunning = false, hasOpenBreak = false))
    }

    @Test fun aFilterChangedByHandUnderTheAppIsLeftAlone() {
        assertNull(QuietRestore.decide(stored = all, current = alarmsOnly, hasRunning = false, hasOpenBreak = false))
        assertNull(QuietRestore.decide(stored = all, current = all, hasRunning = false, hasOpenBreak = false))
    }
}
