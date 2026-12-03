package cz.olda.tasks.ui.sound

import android.os.Build
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * What a completion feels like.
 *
 * Haptics are **not** governed by the Zvuky setting. They are what carries a tick on a phone
 * switched to silent, which is the whole reason the player checks the ringer at all - take them
 * away with the sound and the silent phone confirms nothing.
 *
 * `CONFIRM` arrived in Android 11. The app's floor is 29, so there is exactly one version below
 * it, and that one gets a plain click rather than nothing.
 */
fun confirmFeedback(apiLevel: Int = Build.VERSION.SDK_INT): HapticFeedbackType =
    if (apiLevel >= 30) HapticFeedbackType.Confirm else HapticFeedbackType.ContextClick

/**
 * What a block landing feels like: the short tick the platform uses for a value stepping to the
 * next notch, which is what a drop on a five-minute grid is.
 */
val DropFeedback: HapticFeedbackType = HapticFeedbackType.SegmentTick
