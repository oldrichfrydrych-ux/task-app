package cz.olda.tasks.ui.theme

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
        assertEquals(IntSize.VisibilityThreshold, AppMotion.fastEffectsSize().visibilityThreshold)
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
        assertEquals(1.0f, AppMotion.fastEffectsSize().dampingRatio, 0f)
        assertEquals(3800f, AppMotion.fastEffectsSize().stiffness, 0f)
    }

    /** Accessibility -> Remove animations sets the scale to 0; nothing else turns motion off. */
    @Test
    fun animationsAreOffOnlyWhenTheScaleIsZero() {
        assertFalse(animationsEnabled(0f))
        assertTrue(animationsEnabled(1f))
        assertTrue(animationsEnabled(0.5f))
    }
}
