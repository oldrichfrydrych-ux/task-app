package cz.olda.tasks.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Material 3 Expressive motion, copied rather than read.
 *
 * material3 1.4.0 keeps the whole scheme internal — `MotionScheme`, `MotionScheme.expressive()`,
 * `MaterialTheme.motionScheme` and `MaterialExpressiveTheme` are all `internal` — so app code
 * cannot ask the library for these specs. The values below are its `ExpressiveMotionTokens`
 * (`SpringDefaultSpatialDamping` and friends, generated from Material token set v0_14_0),
 * named here the way the scheme names them so a later reader can diff the two.
 *
 * `MotionTest` pins every number. If a future Compose version makes the scheme public, delete
 * this object and read it from the library instead.
 *
 * **Spatial** specs move or resize things and are allowed to overshoot. **Effects** specs carry
 * colour and alpha, where overshoot would be a flicker, so they are critically damped.
 */
object AppMotion {

    fun <T> spatial(): SpringSpec<T> = cast(DefaultSpatial)

    fun <T> fastSpatial(): SpringSpec<T> = cast(FastSpatial)

    fun <T> slowSpatial(): SpringSpec<T> = cast(SlowSpatial)

    fun <T> effects(): SpringSpec<T> = cast(DefaultEffects)

    fun <T> fastEffects(): SpringSpec<T> = cast(FastEffects)

    fun <T> slowEffects(): SpringSpec<T> = cast(SlowEffects)

    /**
     * The same springs, for the three things that are measured in real units: dp, pixel sizes and
     * pixel offsets.
     *
     * A spring with no `visibilityThreshold` stops at 0.01 of whatever it animates, which is right
     * for an alpha or a scale and two decades too fine for a size in pixels. At 0.8 damping and
     * 380 stiffness that tail is about 0.3 s long, and for an `expandVertically` or a
     * `slideInHorizontally` it is 0.3 s in which nothing visible happens, the animation is still
     * running, and `AnimatedVisibility` has not yet taken the node out of the tree. These carry
     * the thresholds Compose's own defaults use, so the animation ends when it looks ended.
     *
     * Only the specs that are actually used on such a value are here; the generic ones above stay
     * for alpha, scale and colour, where 0.01 is the right place to stop.
     */
    fun spatialDp(): SpringSpec<Dp> = DpSpatial

    fun spatialSize(): SpringSpec<IntSize> = SizeSpatial

    fun spatialOffset(): SpringSpec<IntOffset> = OffsetSpatial

    /**
     * A row opening into a list. Spatial, and allowed its small overshoot: a height growing past
     * its mark and coming back is the liveliness the expressive scheme is for.
     */
    fun rowFoldIn(): SpringSpec<IntSize> = SizeSpatial

    /**
     * A row folding out of a list. Not the same spring as [rowFoldIn], for one reason.
     *
     * The exit used `fastEffects` until this was measured: at stiffness 3800 a row lost 90% of its
     * height in 63 ms - four frames - so a ticked task did not fold, it blinked out and the gap
     * shut. But the obvious repair, giving the exit the spatial spring the row opens with, is
     * wrong too: that spring is under-damped, and a height aimed at zero that undershoots is
     * clamped at zero while the spring is still settling. The row then sits invisible but still
     * holding its place for another 144 ms. `MotionTest` pins both ends, and
     * `TaskListSectionTest.theFoldCollapsesSmoothly` catches it on a real screen.
     *
     * So: critically damped, which cannot overshoot, at the slow effects stiffness - 90% of the
     * height gone in 137 ms, and nothing left over.
     */
    fun rowFoldOut(): SpringSpec<IntSize> = SizeFoldOut

    private val DefaultSpatial = spring<Any>(dampingRatio = 0.8f, stiffness = 380f)
    private val FastSpatial = spring<Any>(dampingRatio = 0.6f, stiffness = 800f)
    private val SlowSpatial = spring<Any>(dampingRatio = 0.8f, stiffness = 200f)
    private val DefaultEffects = spring<Any>(dampingRatio = 1.0f, stiffness = 1600f)
    private val FastEffects = spring<Any>(dampingRatio = 1.0f, stiffness = 3800f)
    private val SlowEffects = spring<Any>(dampingRatio = 1.0f, stiffness = 800f)

    private val DpSpatial =
        spring(dampingRatio = 0.8f, stiffness = 380f, visibilityThreshold = Dp.VisibilityThreshold)
    private val SizeSpatial =
        spring(dampingRatio = 0.8f, stiffness = 380f, visibilityThreshold = IntSize.VisibilityThreshold)
    /** The slow effects numbers, typed for a size: see [rowFoldOut] for why it is not a spatial one. */
    private val SizeFoldOut =
        spring(dampingRatio = 1.0f, stiffness = 800f, visibilityThreshold = IntSize.VisibilityThreshold)
    private val OffsetSpatial =
        spring(dampingRatio = 0.8f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

    /**
     * One instance per spec rather than one per call site, as the library itself does. The cast
     * is safe because a `SpringSpec` holds nothing of type `T` once `visibilityThreshold` is
     * null, which it is for all six: damping and stiffness are plain floats, and the type only
     * reappears when the spec is vectorised against a converter at animation time. The four
     * typed specs above hold a threshold, so they are built at their own type and never cast.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T> cast(spec: SpringSpec<Any>): SpringSpec<T> = spec as SpringSpec<T>
}

/**
 * False when the phone's animator duration scale is 0, which is what Accessibility →
 * Remove animations sets. Separate from the composable that reads the setting so it can be
 * tested without a device.
 */
fun animationsEnabled(animatorScale: Float): Boolean = animatorScale != 0f

/**
 * Whether this app may animate. Everything that moves checks it and jumps to its final state
 * when it is false; nothing else about the app changes.
 */
val LocalAnimationsEnabled: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { true }
