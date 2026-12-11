package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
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

    /**
     * The whole decision, end to end, for the case that was broken: a session **paused** and left
     * that way gets his phone back.
     *
     * `QuietMode` does exactly these two steps - ask [runHoldsTheQuiet] about the row, hand the
     * answer to [QuietRestore.decide] - so composing them here is the decision itself and not a
     * rehearsal of it. The platform half is one line of its own.
     *
     * Before this, `decide` was told a paused session counts as running, and a paused session's
     * elapsed time is frozen, so no threshold anywhere could ever free the filter: pause and walk
     * away left his phone on priority-only for good.
     */
    @Test fun aSessionPausedAndLeftThatWayGetsHisFilterBack() {
        val now = 1_800_000_000_000L
        val shelved = FocusSessionEntity(
            id = 1, taskId = null, startedAt = now - 20 * 60_000L, endedAt = null,
            pausedAt = now - 60_000L, pausedMillis = 0,
            mode = FocusMode.POMODORO, plannedMillis = 25 * 60_000L,
        )

        val holdsIt = runHoldsTheQuiet(shelved, now)

        assertFalse("a paused session owes the phone nothing", holdsIt)
        assertEquals(
            "so his own filter goes back, without waiting for a timer that can never fire",
            all,
            QuietRestore.decide(stored = all, current = priority, hasRunning = holdsIt, hasOpenBreak = false),
        )
    }

    @Test fun aFilterChangedByHandUnderTheAppIsLeftAlone() {
        assertNull(QuietRestore.decide(stored = all, current = alarmsOnly, hasRunning = false, hasOpenBreak = false))
        assertNull(QuietRestore.decide(stored = all, current = all, hasRunning = false, hasOpenBreak = false))
    }
}
