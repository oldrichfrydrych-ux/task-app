package cz.olda.tasks.ui.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Zvuky setting is the one thing in the app that decides whether a sound is heard at all, so
 * what each of its three levels lets through is pinned here rather than read off the player.
 */
class SoundLevelTest {

    /** Everything but the reminder, which no level governs. */
    private val workCues = Cue.entries.filter { it != Cue.Reminder }

    @Test
    fun importantAllowsDoneAndDayDoneOnly() {
        assertEquals(
            listOf(Cue.Done, Cue.DayDone),
            workCues.filter { SoundLevel.Important.allows(it) },
        )
    }

    @Test
    fun allAllowsEveryWorkCue() {
        assertEquals(workCues, workCues.filter { SoundLevel.All.allows(it) })
    }

    @Test
    fun offAllowsNoWorkCue() {
        assertEquals(emptyList<Cue>(), workCues.filter { SoundLevel.Off.allows(it) })
    }

    @Test
    fun everyLevelAllowsReminder() {
        for (level in SoundLevel.entries) {
            assertTrue("$level should let the reminder through", level.allows(Cue.Reminder))
        }
    }

    @Test
    fun anUnknownOrAbsentStoredValueIsImportant() {
        assertEquals(SoundLevel.Important, SoundLevel.fromStored(null))
        assertEquals(SoundLevel.Important, SoundLevel.fromStored(""))
        assertEquals(SoundLevel.Important, SoundLevel.fromStored("loud"))
    }

    @Test
    fun storedRoundTripsThroughFromStored() {
        for (level in SoundLevel.entries) {
            assertEquals(level, SoundLevel.fromStored(level.stored))
        }
    }
}
