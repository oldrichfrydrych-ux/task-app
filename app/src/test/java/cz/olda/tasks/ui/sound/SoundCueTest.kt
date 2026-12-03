package cz.olda.tasks.ui.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Every gate between "something happened" and "the phone makes a noise", with nothing Android in
 * sight: the level, the ringer, whether the samples are even loaded yet, and which step of the
 * streak a Hotovo gets.
 *
 * All three facts are read **per play**, which is what the per-play tests here are about: a level
 * captured when the process started would need a restart to change, and a ringer read once would
 * keep chirping after the phone was silenced.
 */
class SoundCueTest {

    private var level = SoundLevel.All
    private var ringerNormal = true
    private var loaded = true
    private var clock = 0L

    private val decision = CueDecision(
        level = { level },
        ringerNormal = { ringerNormal },
        loaded = { loaded },
        streak = DoneStreak { clock },
    )

    @Test
    fun theNoOpPlayerPlaysNothingAndDoesNotThrow() {
        for (cue in Cue.entries) NoSounds.play(cue)
    }

    @Test
    fun aCueIsDroppedWhileTheLevelForbidsIt() {
        level = SoundLevel.Important
        assertNull(decision.decide(Cue.Add))
        assertNotNull(decision.decide(Cue.Done))
    }

    @Test
    fun aSilentRingerDropsEveryCue() {
        ringerNormal = false
        for (cue in Cue.entries) assertNull("$cue", decision.decide(cue))
    }

    @Test
    fun nothingPlaysBeforeTheSamplesHaveLoaded() {
        loaded = false
        for (cue in Cue.entries) assertNull("$cue", decision.decide(cue))
    }

    @Test
    fun theLevelIsReadPerPlay_changingItTakesEffectWithoutARestart() {
        level = SoundLevel.Off
        assertNull(decision.decide(Cue.Done))
        level = SoundLevel.All
        assertNotNull(decision.decide(Cue.Done))
    }

    @Test
    fun aDoneAdvancesTheStreakOnlyWhenItWasActuallyPlayed() {
        ringerNormal = false
        assertNull(decision.decide(Cue.Done))
        clock += 500
        ringerNormal = true
        assertEquals(0, decision.decide(Cue.Done)?.step)
    }

    @Test
    fun undoResetsTheStreak() {
        assertEquals(0, decision.decide(Cue.Done)?.step)
        clock += 500
        assertEquals(1, decision.decide(Cue.Done)?.step)
        decision.decide(Cue.Undo)
        clock += 500
        assertEquals(0, decision.decide(Cue.Done)?.step)
    }

    @Test
    fun dayDoneResetsTheStreak() {
        assertEquals(0, decision.decide(Cue.Done)?.step)
        clock += 500
        assertEquals(1, decision.decide(Cue.Done)?.step)
        decision.decide(Cue.DayDone)
        clock += 500
        assertEquals(0, decision.decide(Cue.Done)?.step)
    }

    @Test
    fun onlyDoneCarriesAStep() {
        for (cue in Cue.entries.filter { it != Cue.Done }) {
            assertEquals("$cue", 0, decision.decide(cue)?.step)
        }
    }
}
