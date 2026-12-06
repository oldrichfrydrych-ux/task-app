package cz.olda.tasks.ui.nav

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.ui.LocalSnackbarHostState
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso
import cz.olda.tasks.ui.AppShell
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppNavHostTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or every assertion in this class that advances the
     * clock by hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    /**
     * A test that pauses the clock to watch a transition must hand it back, or the teardown
     * that follows has no frames to run in and the next test opens on a dead hierarchy.
     */
    @After
    fun letTheClockRunAgain() {
        rule.mainClock.autoAdvance = true
    }

    /** The tab, not the Today screen header that carries the same word. */
    private fun todayTab() = rule.onNode(hasText("Today") and hasAnyAncestor(hasTestTag("bottom-bar")))

    @Test
    fun opensOnToday() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNodeWithTag("screen-Today").assertIsDisplayed()
    }

    @Test
    fun aTabTakesYouToItsScreen() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNode(hasText("Lists") and hasAnyAncestor(hasTestTag("bottom-bar"))).performClick()
        rule.onNodeWithTag("screen-Lists").assertIsDisplayed()
    }

    @Test
    fun tabsDoNotPileUpOnTheBackStack() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNode(hasText("Lists") and hasAnyAncestor(hasTestTag("bottom-bar"))).performClick()
        todayTab().performClick()
        rule.onNode(hasText("Lists") and hasAnyAncestor(hasTestTag("bottom-bar"))).performClick()
        Espresso.pressBack()
        rule.onNodeWithTag("screen-Today").assertIsDisplayed()
        todayTab().assertIsSelected()
    }

    /** Builds the graph alone, so the measurements are of the screens and not of the shell. */
    private fun graph(animate: Boolean = true, onReady: (NavHostController) -> Unit) {
        lateinit var navController: NavHostController
        rule.setContent {
            AppTheme {
                navController = rememberNavController()
                CompositionLocalProvider(
                    LocalSnackbarHostState provides remember { SnackbarHostState() },
                    LocalAnimationsEnabled provides animate,
                ) {
                    AppNavHost(navController)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        onReady(navController)
    }

    /** Forward navigation travels: the detail arrives from the trailing edge, it does not cut. */
    @Test
    fun aDetailSlidesInBeforeItLands() {
        rule.mainClock.autoAdvance = false
        graph { navController ->
            rule.runOnUiThread { navController.navigate(Routes.task(1)) }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val travelling = rule.onNodeWithTag("screen-TaskDetail").getUnclippedBoundsInRoot()
        assertTrue("the detail did not travel; left was ${travelling.left}", travelling.left > 1.dp)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val landed = rule.onNodeWithTag("screen-TaskDetail").getUnclippedBoundsInRoot()
        assertEquals("the detail never settled", 0.dp, landed.left)
    }

    /** Siblings travel; the cross-fade this replaces said nothing about which way. */
    @Test
    fun aTabToTheRightArrivesFromTheRight() {
        rule.mainClock.autoAdvance = false
        graph { nav -> rule.runOnUiThread { nav.navigate(Destination.Lists.route) } }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val arriving = rule.onNodeWithTag("screen-Lists").getUnclippedBoundsInRoot()
        assertTrue("Lists did not arrive from the right: left=${arriving.left}", arriving.left > 1.dp)
    }

    @Test
    fun aTabToTheLeftArrivesFromTheLeft() {
        lateinit var nav: NavHostController
        graph { nav = it }
        rule.runOnUiThread { nav.navigate(Destination.Lists.route) }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { nav.navigate(Destination.Today.route) }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val arriving = rule.onNodeWithTag("screen-Today").getUnclippedBoundsInRoot()
        assertTrue("Today did not arrive from the left: left=${arriving.left}", arriving.left < (-1).dp)
    }

    /**
     * A sibling is not a push. Opening a task is a step deeper and throws the new screen the
     * whole way in; moving along the bar is a shorter slide, or the app stops telling the two
     * apart at all.
     */
    @Test
    fun aTabTravelsLessFarThanOpeningADetail() {
        rule.mainClock.autoAdvance = false
        lateinit var nav: NavHostController
        graph { nav = it }
        rule.runOnUiThread { nav.navigate(Destination.Lists.route) }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val sideways = rule.onNodeWithTag("screen-Lists").getUnclippedBoundsInRoot().left

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { nav.navigate(Routes.task(1)) }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val deeper = rule.onNodeWithTag("screen-TaskDetail").getUnclippedBoundsInRoot().left

        assertTrue(
            "sideways travelled $sideways, deeper travelled $deeper - a tab must move less",
            sideways < deeper,
        )
    }

    /** Review Focus 1. */
    @Test
    fun tabsChangeWithoutTravelWhenAnimationsAreOff() {
        rule.mainClock.autoAdvance = false
        graph(animate = false) { nav -> rule.runOnUiThread { nav.navigate(Destination.Lists.route) } }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val bounds = rule.onNodeWithTag("screen-Lists").getUnclippedBoundsInRoot()
        assertEquals("the tab travelled although animations are off", 0.dp, bounds.left)
    }

    /** Review Focus 1: with animations off the destination is simply there. */
    @Test
    fun aDetailIsInPlaceAtOnceWithAnimationsOff() {
        rule.mainClock.autoAdvance = false
        graph(animate = false) { navController ->
            rule.runOnUiThread { navController.navigate(Routes.task(1)) }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val bounds = rule.onNodeWithTag("screen-TaskDetail").getUnclippedBoundsInRoot()
        assertEquals("the detail slid although animations are off", 0.dp, bounds.left)
    }

    /** The start destination used to follow the restored tab, which broke popping afterwards. */
    @Test
    fun tabsDoNotPileUpAfterRecreation() {
        val restore = StateRestorationTester(rule)
        restore.setContent { AppTheme { AppShell() } }
        rule.onNode(hasText("Lists") and hasAnyAncestor(hasTestTag("bottom-bar"))).performClick()
        restore.emulateSavedInstanceStateRestore()
        todayTab().performClick()
        rule.onNode(hasText("Inbox") and hasAnyAncestor(hasTestTag("bottom-bar"))).performClick()
        Espresso.pressBack()
        rule.onNodeWithTag("screen-Today").assertIsDisplayed()
        todayTab().assertIsSelected()
    }

    @Test
    fun backFromADetailReturnsToItsTab() {
        lateinit var navController: NavHostController
        rule.setContent {
            AppTheme {
                navController = rememberNavController()
                CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                    AppNavHost(navController)
                }
            }
        }
        rule.runOnUiThread {
            navController.navigate(Destination.Lists.route)
            navController.navigate(Routes.list(1))
        }
        rule.onNodeWithTag("screen-ListDetail").assertIsDisplayed()
        Espresso.pressBack()
        rule.onNodeWithTag("screen-Lists").assertIsDisplayed()
    }
}
