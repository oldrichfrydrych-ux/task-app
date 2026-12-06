package cz.olda.tasks.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The gesture itself: how far the thumb has to go, what the pill says on the way, and what the
 * row does when it is let go.
 *
 * Everything here drives one wrapper around a plain box, not a task row - the wrapper is what
 * `TaskListSection` and `OverdueBanner` both reach for, and it has to be right once rather than
 * twice.
 */
@RunWith(AndroidJUnit4::class)
class SwipeActionBoxTest {

    @get:Rule
    val compose = createComposeRule()

    /**
     * Animations must actually be running: this class times a spring-back by hand, and with the
     * phone-wide scale at zero the row is home in its first frame - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    private val fired = mutableListOf<SwipeAction>()

    /** One row's worth of box, 300 dp wide, so a quarter of it is a number the test can aim at. */
    private fun box(mapping: SwipeMapping = SwipeMapping.Default) {
        compose.setContent {
            AppTheme {
                CompositionLocalProvider(LocalSwipeMapping provides mapping) {
                    SwipeActionBox(
                        onAction = { fired += it },
                        modifier = Modifier.width(300.dp).testTag("box"),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .testTag("content"),
                        ) { Text("Zavolat na úřad") }
                    }
                }
            }
        }
    }

    @Test
    fun aSwipeRightPastTheThresholdFiresTheRightHandAction() {
        box()

        compose.onNodeWithTag("content").performTouchInput { swipeRight() }
        compose.waitForIdle()

        assertEquals(listOf(SwipeAction.Done), fired)
    }

    @Test
    fun aSwipeLeftPastTheThresholdFiresTheLeftHandAction() {
        box()

        compose.onNodeWithTag("content").performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(listOf(SwipeAction.Reschedule), fired)
    }

    /**
     * *Přeplánovat* is not a dismissal: the task may well still belong where it is, so the row
     * comes back under the thumb rather than leaving the list.
     */
    @Test
    fun aRescheduleSwipeSpringsTheRowBack() {
        box()

        compose.onNodeWithTag("content").performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(0f, compose.onNodeWithTag("content").getBoundsInRoot().left.value, 0.5f)
    }

    /** A lazy nudge is not a decision. Slow, so no flick carries it over on velocity alone. */
    @Test
    fun aSwipeThatStopsShortFiresNothingAndLeavesTheRowInPlace() {
        box()

        compose.onNodeWithTag("content").performTouchInput {
            down(Offset(1f, centerY))
            repeat(8) {
                advanceEventTime(40)
                moveBy(Offset(width * 0.01f, 0f))
            }
            up()
        }
        compose.waitForIdle()

        assertEquals("a nudge fires nothing", emptyList<SwipeAction>(), fired)
        compose.onNodeWithTag("content").assertIsDisplayed()
        assertEquals(0f, compose.onNodeWithTag("content").getBoundsInRoot().left.value, 0.5f)
    }

    /** A side set to *Nic* keeps no gesture it cannot honour: the row does not move at all. */
    @Test
    fun aSideSetToNoneFiresNothing() {
        box(SwipeMapping(right = SwipeAction.None, left = SwipeAction.Delete))

        compose.onNodeWithTag("content").performTouchInput { swipeRight() }
        compose.waitForIdle()

        assertEquals(emptyList<SwipeAction>(), fired)
        assertEquals(0f, compose.onNodeWithTag("content").getBoundsInRoot().left.value, 0.5f)
    }

    /** What is about to happen is written in the gap, while the thumb is still down. */
    @Test
    fun thePillNamesTheActionThatWouldFire() {
        box()

        compose.onNodeWithTag("content").performTouchInput {
            down(Offset(1f, centerY))
            advanceEventTime(40)
            moveBy(Offset(width * 0.4f, 0f))
        }

        compose.onNodeWithTag("swipe-pill").assertTextContains("done", substring = true, ignoreCase = true)
    }

    /** The other side names its own action, not the right-hand one. */
    @Test
    fun theLeftPillNamesTheLeftHandAction() {
        box()

        compose.onNodeWithTag("content").performTouchInput {
            down(Offset(width - 1f, centerY))
            advanceEventTime(40)
            moveBy(Offset(-width * 0.4f, 0f))
        }

        compose.onNodeWithTag("swipe-pill").assertTextContains("resched", substring = true, ignoreCase = true)
    }

    /** The list underneath keeps its own gesture: a wrapper per row must not swallow scrolling. */
    @Test
    fun aVerticalDragStillScrollsTheListUnderneath() {
        compose.setContent {
            AppTheme {
                CompositionLocalProvider(LocalSwipeMapping provides SwipeMapping.Default) {
                    LazyColumn(Modifier.height(200.dp).width(300.dp).testTag("list")) {
                        items(count = 20) { index ->
                            SwipeActionBox(onAction = { fired += it }) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(60.dp)
                                        .testTag("row-$index"),
                                ) { Text("row $index") }
                            }
                        }
                    }
                }
            }
        }
        val firstBefore = compose.onNodeWithTag("row-0").getBoundsInRoot().top.value

        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()

        assertEquals("scrolling is not an action", emptyList<SwipeAction>(), fired)
        val firstAfter = runCatching {
            compose.onNodeWithTag("row-0").getBoundsInRoot().top.value
        }.getOrDefault(Float.NEGATIVE_INFINITY)
        assertTrue("the list has to have moved", firstAfter < firstBefore - 10f)
    }

    /**
     * [Review Focus 5] The pill lives behind the row and must never measure it: at the largest
     * font scale the words inside it get bigger, and the row stays the height its content asked
     * for.
     */
    @Test
    fun thePillDoesNotGrowTheRowAtTheLargestFontScale() {
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f),
            ) {
                AppTheme {
                    CompositionLocalProvider(LocalSwipeMapping provides SwipeMapping.Default) {
                        SwipeActionBox(
                            onAction = {},
                            modifier = Modifier.width(300.dp).testTag("box"),
                        ) {
                            Box(Modifier.fillMaxWidth().height(64.dp).testTag("content"))
                        }
                    }
                }
            }
        }
        // The thumb goes down and stays down: the pill is only composed while a swipe is under
        // way, so a test that lets go measures an empty background and would pass whatever the
        // pill did. The scale is fixed rather than changed mid-drag, because a new Density
        // recomputes the anchors and settles the swipe. PŘEPLÁNOVAT is the longest of the four
        // words and it is the one on the left swipe.
        compose.onNodeWithTag("content").performTouchInput {
            down(Offset(width - 1f, centerY))
            advanceEventTime(40)
            moveBy(Offset(-width * 0.4f, 0f))
        }
        val pill = compose.onNodeWithTag("swipe-pill")
        pill.assertTextContains("resched", substring = true, ignoreCase = true)

        val height = compose.onNodeWithTag("box").getBoundsInRoot().height.value
        assertEquals("the pill must not push the row taller", 64f, height, 0.5f)

        val layouts = mutableListOf<TextLayoutResult>()
        pill.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        // Not `didOverflowWidth`: that is true of any text narrower than the width it was
        // offered, because it compares the laid-out size with the offer. What says "not clipped"
        // is that the ink of the one line fits inside the width the pill was given.
        val layout = layouts.single()
        val ink = layout.getLineRight(0) - layout.getLineLeft(0)
        val offered = layout.layoutInput.constraints.maxWidth
        assertTrue(
            "the word must not be clipped mid-way: $ink px of ink in $offered px",
            ink <= offered,
        )
    }

    /**
     * A second flick the same way, while the row is still on its way home, is a second decision.
     *
     * The latch that stops one flick firing the action eight times was cleared only once the row
     * had come to rest - about 200 ms after a vetoed *Přeplánovat* or *Zítra* lets go. Inside that
     * window a flick did nothing whatever: no pill, no action, no movement. One action per
     * *gesture* is the rule, and a gesture begins when the thumb lands, not when the last
     * animation has finished.
     */
    @Test
    fun aSecondFlickWhileTheRowIsStillSpringingBackFiresAgain() {
        box()
        compose.mainClock.autoAdvance = false

        compose.onNodeWithTag("content").performTouchInput { swipeLeft() }
        // A frame in: the action has fired and the row is on its way back, not back yet.
        compose.mainClock.advanceTimeBy(16)
        compose.onNodeWithTag("content").performTouchInput { swipeLeft() }

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf(SwipeAction.Reschedule, SwipeAction.Reschedule), fired)
    }
}
