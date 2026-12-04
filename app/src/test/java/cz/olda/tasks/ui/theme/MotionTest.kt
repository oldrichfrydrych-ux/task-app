package cz.olda.tasks.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {

    /**
     * These are Material's published expressive motion tokens. The app copies them because
     * material3 1.4.0 keeps the scheme internal, so this test is the only thing stopping a
     * later edit from drifting away from the specification.
     */
    @Test
    fun springsCarryTheMaterialExpressiveValues() {
        assertEquals(0.8f, AppMotion.spatial<Float>().dampingRatio, 0f)
        assertEquals(380f, AppMotion.spatial<Float>().stiffness, 0f)
        assertEquals(0.6f, AppMotion.fastSpatial<Float>().dampingRatio, 0f)
        assertEquals(800f, AppMotion.fastSpatial<Float>().stiffness, 0f)
        assertEquals(0.8f, AppMotion.slowSpatial<Float>().dampingRatio, 0f)
        assertEquals(200f, AppMotion.slowSpatial<Float>().stiffness, 0f)
        assertEquals(1.0f, AppMotion.effects<Float>().dampingRatio, 0f)
        assertEquals(1600f, AppMotion.effects<Float>().stiffness, 0f)
        assertEquals(1.0f, AppMotion.fastEffects<Float>().dampingRatio, 0f)
        assertEquals(3800f, AppMotion.fastEffects<Float>().stiffness, 0f)
        assertEquals(1.0f, AppMotion.slowEffects<Float>().dampingRatio, 0f)
        assertEquals(800f, AppMotion.slowEffects<Float>().stiffness, 0f)
    }

    /**
     * A spring built without a visibility threshold settles at 0.01 of whatever it animates, and
     * for pixels and dp that is two decades past the point where anything can still be seen -
     * about 0.3 s of invisible tail after every row fold, during which the node is still in the
     * tree. These four carry the same thresholds Compose's own `expandVertically`,
     * `slideInHorizontally` and `animateDpAsState` defaults use, so the animation ends when it
     * looks ended.
     */
    @Test
    fun typedSpringsEndWhenTheyLookEnded() {
        assertEquals(Dp.VisibilityThreshold, AppMotion.spatialDp().visibilityThreshold)
        assertEquals(IntSize.VisibilityThreshold, AppMotion.spatialSize().visibilityThreshold)
        assertEquals(IntOffset.VisibilityThreshold, AppMotion.spatialOffset().visibilityThreshold)
        assertEquals(IntSize.VisibilityThreshold, AppMotion.rowFoldIn().visibilityThreshold)
        assertEquals(IntSize.VisibilityThreshold, AppMotion.rowFoldOut().visibilityThreshold)
    }

    /** And they are the same springs, not new ones: a threshold is where it stops, not how it moves. */
    @Test
    fun typedSpringsCarryTheMaterialExpressiveValues() {
        assertEquals(0.8f, AppMotion.spatialDp().dampingRatio, 0f)
        assertEquals(380f, AppMotion.spatialDp().stiffness, 0f)
        assertEquals(0.8f, AppMotion.spatialSize().dampingRatio, 0f)
        assertEquals(380f, AppMotion.spatialSize().stiffness, 0f)
        assertEquals(0.8f, AppMotion.spatialOffset().dampingRatio, 0f)
        assertEquals(380f, AppMotion.spatialOffset().stiffness, 0f)
        assertEquals(0.8f, AppMotion.rowFoldIn().dampingRatio, 0f)
        assertEquals(380f, AppMotion.rowFoldIn().stiffness, 0f)
        // Critically damped, so a height aimed at zero cannot undershoot and be clamped there.
        assertEquals(1.0f, AppMotion.rowFoldOut().dampingRatio, 0f)
        assertEquals(800f, AppMotion.rowFoldOut().stiffness, 0f)
    }

    /**
     * What a person sees of a fold is not the spec's duration but how long the row keeps a height
     * worth looking at. A spring stiff enough to take a row 90% of the way down in four frames
     * reads as the row blinking out, however long it then spends settling the last pixel.
     *
     * `TaskListSection`'s exit did exactly that: `fastEffects`, stiffness 3800, 90% gone in 63 ms.
     * It is an *effects* spring, and this file's own rule is that effects springs carry colour and
     * alpha while spatial springs move and resize - a row's height is a size. Nothing caught it
     * because no test in this project had ever asked how long anything takes.
     *
     * The band is deliberately wide. Below it a fold is a blink; above it a ticked task holds the
     * list up while it leaves.
     */
    @Test
    fun aRowFoldsSlowlyEnoughToBeSeen() {
        val ms = timeTo90PercentGone(AppMotion.rowFoldOut())
        assertTrue("a row loses 90% of its height in $ms ms, which reads as blinking out", ms >= 120)
        assertTrue("a row takes $ms ms to fold away, which is a crawl", ms <= 250)
    }

    /**
     * And it must not go on after it looks over. An under-damped spring aimed at zero undershoots,
     * the height is clamped at zero, and the row sits invisible but still holding its place in the
     * list while the spring settles - so the gap closes well after the eye says the fold ended.
     * This is the unit-level twin of `TaskListSectionTest.theFoldCollapsesSmoothly`, which caught
     * exactly that on a real screen when the exit was given the spring the row opens with.
     */
    @Test
    fun theFoldOutDoesNotSitAtZero() {
        val fold = foldOf(AppMotion.rowFoldOut())
        val lastMs = fold.durationNanos / 1_000_000
        val dead = (0..lastMs step 16).count { fold.getValueFromNanos(it * 1_000_000).height <= 0 }
        assertTrue("the row is collapsed but still animating for $dead frames of $lastMs ms", dead <= 4)
    }

    /** One task row's height, folding to nothing. */
    private fun foldOf(spec: SpringSpec<IntSize>) =
        TargetBasedAnimation(spec, IntSize.VectorConverter, IntSize(1080, 170), IntSize(1080, 0))

    /** Milliseconds until only a tenth of the row's height is left, which is when the eye is done. */
    private fun timeTo90PercentGone(spec: SpringSpec<IntSize>): Long =
        foldOf(spec).let { fold -> (0..2000L).first { fold.getValueFromNanos(it * 1_000_000).height <= 17 } }

    /** Accessibility -> Remove animations sets the scale to 0; nothing else turns motion off. */
    @Test
    fun animationsAreOffOnlyWhenTheScaleIsZero() {
        assertFalse(animationsEnabled(0f))
        assertTrue(animationsEnabled(1f))
        assertTrue(animationsEnabled(0.5f))
    }
}
