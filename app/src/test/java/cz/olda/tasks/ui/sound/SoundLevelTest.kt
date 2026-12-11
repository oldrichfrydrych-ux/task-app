package cz.olda.tasks.ui.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Zvuky setting is the one thing in the app that decides whether a sound is heard at all, so
 * what each of its three levels lets through is pinned here rather than read off the player.
 */
class SoundLevelTest {

    /** Every cue there is: the app's own voice, all of it governed by the setting. */
    private val workCues = Cue.entries

    @Test
    fun importantAllowsDoneDayDoneAndTheFocusStartOnly() {
        assertEquals(
            listOf(Cue.Done, Cue.DayDone, Cue.FocusStart),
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

    /** Off means off: the reminder is not an exception here, it is not in this enum at all. */
    @Test
    fun offSilencesEveryCueThereIs() {
        assertTrue("a cue was added without a thought for Off", Cue.entries.isNotEmpty())
        for (cue in Cue.entries) {
            assertEquals(false, SoundLevel.Off.allows(cue))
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
