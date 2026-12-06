package cz.olda.tasks.ui

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guard that stops an animation test from passing on a phone with animations switched off.
 *
 * Every test here that asserts a mid-animation state drives Compose's own clock, which makes it
 * look independent of the phone. It is not: Android's `animator_duration_scale` reaches Compose
 * as a motion duration scale, and at zero every animation finishes in its first frame. A fold
 * test then advances 16 ms, finds the row already gone, and passes - saying nothing about the
 * animation it was written to measure. This has happened here: a device run left the scale at
 * zero and the fold assertions lied in both directions for a day.
 *
 * Which is why the scale is checked before such a test runs, and why the complaint names the
 * setting - the next person to meet it should not have to find this comment to fix it.
 */
class AnimationScaleTest {

    @Test fun aPhoneWithAnimationsOnHasNothingToAnswerFor() {
        assertNull("scale 1 is the normal phone; it must pass silently", animationScaleRefusal(1f))
    }

    @Test fun animationsSwitchedOffAreRefusedAndTheSettingIsNamed() {
        val refusal = animationScaleRefusal(0f)
        assertNotNull("scale 0 must be refused", refusal)
        val said = refusal.orEmpty()
        assertTrue(
            "the refusal must name the setting to change, was: $said",
            said.contains("animator_duration_scale"),
        )
        assertTrue(
            "the refusal must quote the scale it found, was: $said",
            said.contains("0.0"),
        )
    }

    @Test fun aSlowedDownPhoneIsRefusedToo() {
        // Not only zero: a scale of 0.5 halves every duration, so a test asserting that something
        // is still mid-flight after 16 ms measures a different animation than the one that ships.
        assertNotNull("scale 0.5 must be refused", animationScaleRefusal(0.5f))
        assertNotNull("scale 2 must be refused", animationScaleRefusal(2f))
    }
}
