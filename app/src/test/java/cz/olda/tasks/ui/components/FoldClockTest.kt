package cz.olda.tasks.ui.components

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.unit.IntSize
import cz.olda.tasks.ui.theme.AppMotion
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clock that holds a row past its own data, now that the row cannot keep it.
 *
 * In a lazy list the folding row is an item like any other, and an item that scrolls off screen is
 * disposed. Whatever counts the hold and then drops the row has to live above the items, in the
 * list's own composition - and because the row may not be there to say "I have folded", the holder
 * also needs a ceiling: a time after which the row is dropped regardless.
 *
 * The ceiling is a safety net, not a timer for the animation. If it fired first it would snatch the
 * row away mid-fold, which is exactly the visible change this whole conversion is not allowed to
 * make.
 */
class FoldClockTest {

    @Test fun theCeilingOutlastsTheFoldItself() {
        val fold = TargetBasedAnimation(
            AppMotion.rowFoldOut(), IntSize.VectorConverter, IntSize(1080, 170), IntSize(1080, 0),
        )
        val foldMs = fold.durationNanos / 1_000_000
        assertTrue(
            "the fold takes $foldMs ms but the ceiling drops the row after $FoldCeilingMillis",
            FoldCeilingMillis > foldMs,
        )
    }

    /**
     * And it outlasts the fold of a *tall* row, with room to spare.
     *
     * 170 px is one line at the usual font scale. A two-line Czech title at the largest font scale
     * is nearer 500, and a taller row folds for longer. Matching the two is not enough: the ceiling
     * counts in real time while the animation advances on frame time, so a janky stretch would let
     * the ceiling snatch the row away mid-fold - which is the complaint the fold was added to fix,
     * and the one thing this conversion is not allowed to cause. Half again is the margin.
     */
    @Test fun theCeilingOutlastsTheFoldOfATallRowWithRoomToSpare() {
        val fold = TargetBasedAnimation(
            AppMotion.rowFoldOut(), IntSize.VectorConverter, IntSize(1080, 500), IntSize(1080, 0),
        )
        val foldMs = fold.durationNanos / 1_000_000
        assertTrue(
            "a tall row folds for $foldMs ms and the ceiling drops it after $FoldCeilingMillis",
            FoldCeilingMillis >= foldMs * 3 / 2,
        )
    }

    /**
     * And the hold is not part of the ceiling's job: the row is held, struck through, for
     * [HoldMillis] before the fold starts, so the two are counted one after the other.
     */
    @Test fun theHoldComesBeforeTheCeiling() {
        assertTrue("the hold is $HoldMillis ms, which is not a hold", HoldMillis in 60..200)
    }
}
