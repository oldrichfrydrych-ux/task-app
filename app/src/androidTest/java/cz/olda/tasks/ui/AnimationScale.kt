package cz.olda.tasks.ui

import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/**
 * Refuses to let an animation test run on a phone whose animations are not at full speed.
 *
 * Android's `animator_duration_scale` reaches Compose as a motion duration scale, so at zero
 * every animation finishes in its first frame - and a test that advances the clock 16 ms and
 * finds the animation already over passes while measuring nothing. Driving Compose's own clock
 * does not protect against it. Any scale other than 1 measures a different animation than the
 * one that ships, so all of them are refused rather than only zero.
 *
 * The scale is not read and repaired here on purpose: it is Olda's phone and his setting, and a
 * test suite that quietly rewrites device settings is how it got left at zero for a day in the
 * first place. The refusal says what to put back.
 */
internal fun animationScaleRefusal(scale: Float): String? =
    if (scale == 1f) {
        null
    } else {
        "animator_duration_scale is $scale on this phone, not 1, so animations do not run at " +
            "their real speed and this test would measure nothing. Put it back with: adb shell " +
            "settings put global animator_duration_scale 1 (and the same for " +
            "transition_animation_scale and window_animation_scale)."
    }

/** What the phone has the animator scale set to right now; 1 when it has never been changed. */
internal fun deviceAnimationScale(): Float = Settings.Global.getFloat(
    InstrumentationRegistry.getInstrumentation().targetContext.contentResolver,
    Settings.Global.ANIMATOR_DURATION_SCALE,
    1f,
)

/**
 * One line in a test class that asserts a mid-animation state: `@get:Rule val animations =
 * AnimationsOn()`. Fails the test before it runs rather than letting it pass for the wrong
 * reason.
 */
class AnimationsOn : ExternalResource() {
    override fun before() {
        animationScaleRefusal(deviceAnimationScale())?.let { throw AssertionError(it) }
    }
}
