package cz.olda.tasks.platform

import cz.olda.tasks.ui.sound.SoundLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which channel a bell is posted to. The channel carries the sound, so this is the whole decision
 * about whether the bell is heard: Settings -> Sounds set to Off means the silent channel, any
 * other level means the channel for what ended.
 */
class FocusBellChannelTest {

    @Test
    fun aRoundRingsOnTheFocusEndChannelAtEveryLevelButOff() {
        for (level in listOf(SoundLevel.All, SoundLevel.Important)) {
            assertEquals("focus_end_v1", bellChannelId(FocusBell.Kind.ROUND, level))
        }
    }

    @Test
    fun aBreakRingsOnTheBreakEndChannelAtEveryLevelButOff() {
        for (level in listOf(SoundLevel.All, SoundLevel.Important)) {
            assertEquals("break_end_v1", bellChannelId(FocusBell.Kind.BREAK, level))
        }
    }

    @Test
    fun withSoundsOffBothBellsGoToTheSilentChannel() {
        for (kind in FocusBell.Kind.entries) {
            assertEquals("focus_silent_v1", bellChannelId(kind, SoundLevel.Off))
        }
    }

    /**
     * Both focus notification ids must stay **negative**. `Notifications.post` uses a reminder's
     * task id as its notification id, task ids start at 1 and only grow, so a positive id here
     * would one day replace some task's reminder or be replaced by it - which happened once already
     * in this phase. Nothing but this stops an edit putting it back.
     */
    @Test
    fun theFocusNotificationIdsCanNeverCollideWithATasksReminder() {
        assertTrue("a task id could claim the ongoing notification", FocusNotifications.ONGOING_ID < 0)
        assertTrue("a task id could claim the bell", FocusNotifications.BELL_ID < 0)
        assertNotEquals(
            "ringing would replace the ongoing notification",
            FocusNotifications.ONGOING_ID,
            FocusNotifications.BELL_ID,
        )
    }

    @Test
    fun theOldBellChannelIsRetiredAndNeverPostedTo() {
        assertTrue("focus_bell_v1" in FocusNotifications.retiredChannelIds)
        for (kind in FocusBell.Kind.entries) for (level in SoundLevel.entries) {
            assertFalse(bellChannelId(kind, level) in FocusNotifications.retiredChannelIds)
        }
    }
}
