package cz.olda.tasks.ui.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The focus start goes through the same gates as every other cue: the Zvuky setting, the ringer and
 * the samples having loaded. Only the start is a cue - the two end-of-round sounds belong to
 * notification channels, which Settings -> Sounds reaches differently: Off posts the bell to the
 * silent channel (`FocusBellChannelTest`) instead of dropping a cue, and the ringer is Android's own.
 */
class FocusCueTest {

    private var level = SoundLevel.All
    private var ringerNormal = true

    private val decision = CueDecision(
        level = { level },
        ringerNormal = { ringerNormal },
        loaded = { true },
    )

    @Test
    fun theFocusStartIsSilentWhenSoundsAreOff() {
        level = SoundLevel.Off
        assertNull(decision.decide(Cue.FocusStart))
    }

    @Test
    fun theFocusStartIsSilentWhenThePhoneIsOnSilent() {
        ringerNormal = false
        assertNull(decision.decide(Cue.FocusStart))
    }

    @Test
    fun theFocusStartIsHeardAtImportantAndAll_theDesignFilesItUnderImportant() {
        for (heard in listOf(SoundLevel.Important, SoundLevel.All)) {
            level = heard
            assertNotNull("$heard", decision.decide(Cue.FocusStart))
        }
    }

    @Test
    fun theFocusStartDoesNotTouchTheDoneStreak() {
        decision.decide(Cue.FocusStart)
        assertEquals(0, decision.decide(Cue.Done)?.step)
        assertEquals(0, decision.decide(Cue.FocusStart)?.step)
    }
}
