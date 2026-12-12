package cz.olda.tasks.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import cz.olda.tasks.AppContainer
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.focus.BellBooking
import kotlinx.coroutines.runBlocking
import cz.olda.tasks.ui.nav.Routes
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppShellTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or every assertion in this class that advances the
     * clock by hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    @org.junit.After
    fun letTheClockRunAgain() {
        rule.mainClock.autoAdvance = true
    }

    /** The tab, not the Today screen header that carries the same word. */
    private fun todayTab() = rule.onNode(tabNamed("Today"))

    @Test
    fun showsFiveTabs() {
        rule.setContent { AppTheme { AppShell() } }
        todayTab().assertIsDisplayed()
        listOf("Upcoming", "Inbox", "Lists", "Focus").forEach {
            rule.onNode(tabNamed(it)).assertIsDisplayed()
        }
    }

    @Test
    fun todayIsSelectedAtStart() {
        rule.setContent { AppTheme { AppShell() } }
        todayTab().assertIsSelected()
    }

    @Test
    fun tappingInboxShowsInbox() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNode(tabNamed("Inbox")).performClick()
        rule.onNodeWithTag("screen-Inbox").assertIsDisplayed()
    }

    @Test
    fun addButtonOpensFocusedQuickAdd() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNodeWithContentDescription("Add task").performClick()
        rule.onNodeWithTag("quick-add-field").assertIsFocused()
    }

    @Test
    fun backClosesQuickAdd() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNodeWithContentDescription("Add task").performClick()
        rule.onNodeWithTag("quick-add-field").assertIsFocused()
        // The focused field brings up the soft keyboard, and on Android the first Back only
        // hides the keyboard - so on this phone it takes two. As many as it takes and no
        // more, though: where the soft keyboard is not shown at all, the first Back is the
        // one the sheet sees, and a second would be aimed past it at the app itself.
        repeat(2) {
            if (rule.onAllNodesWithTag("quick-add-field").fetchSemanticsNodes().isNotEmpty()) {
                Espresso.pressBack()
                rule.waitForIdle()
            }
        }
        rule.onNodeWithTag("quick-add-field").assertDoesNotExist()
        // The app itself stays open, with the shell where it was.
        todayTab().assertIsSelected()
    }

    @Test
    fun selectedTabSurvivesRecreation() {
        val restore = StateRestorationTester(rule)
        restore.setContent { AppTheme { AppShell() } }
        rule.onNode(tabNamed("Inbox")).performClick()
        restore.emulateSavedInstanceStateRestore()
        rule.onNode(tabNamed("Inbox")).assertIsSelected()
    }

    /** Typing a task and losing it to a process restart would be worse than no sheet. */
    @Test
    fun quickAddKeepsWhatYouTyped() {
        val restore = StateRestorationTester(rule)
        restore.setContent { AppTheme { AppShell() } }
        rule.onNodeWithContentDescription("Add task").performClick()
        rule.onNodeWithTag("quick-add-field").performTextInput("zitra zavolat na urad")
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag("quick-add-field").assertTextContains("zitra zavolat na urad")
    }

    /**
     * Detail screens belong to no tab, and the saved name used to change only when a tab was
     * tapped, so a detail opened after Back highlighted whichever tab was tapped last.
     */
    @Test
    fun aDetailKeepsTheTabItWasOpenedFrom() {
        lateinit var navController: NavHostController
        rule.setContent {
            navController = rememberNavController()
            AppTheme { AppShell(navController = navController) }
        }
        rule.onNode(tabNamed("Lists")).performClick()
        Espresso.pressBack()
        rule.onNodeWithTag("screen-Today").assertIsDisplayed()
        rule.runOnUiThread { navController.navigate(Routes.task(1)) }
        rule.onNodeWithTag("screen-TaskDetail").assertIsDisplayed()
        todayTab().assertIsSelected()
    }

    /** One pill travels to the tapped tab instead of each tab drawing its own background. */
    @Test
    fun theSelectedPillMovesToTheTappedTab() {
        rule.setContent { AppTheme { AppShell() } }
        val before = rule.onNodeWithTag("bottom-bar-pill").getUnclippedBoundsInRoot().left
        rule.onNode(tabNamed("Lists")).performClick()
        rule.waitForIdle()
        val after = rule.onNodeWithTag("bottom-bar-pill").getUnclippedBoundsInRoot().left
        assertTrue("pill did not move: $before -> $after", after > before)
    }

    /**
     * Review Focus 1. Someone who turned animations off still has to see which tab is
     * selected, so the pill must land rather than never travel.
     */
    @Test
    fun thePillStillLandsOnTheTabWithAnimationsOff() {
        rule.setContent { AppTheme(animationsEnabled = false) { AppShell() } }
        val inbox = tabNamed("Inbox")
        rule.onNode(inbox).performClick()
        rule.onNode(inbox).assertIsSelected()
        val pill = rule.onNodeWithTag("bottom-bar-pill").getUnclippedBoundsInRoot()
        val tab = rule.onNode(inbox).getUnclippedBoundsInRoot()
        assertTrue(
            "pill at ${pill.left}..${pill.right} is not over the Inbox tab at ${tab.left}..${tab.right}",
            pill.left <= tab.left && pill.right >= tab.right,
        )
    }

    @Test
    fun theBarSlimsOnTheWayDownAndReturnsOnTheWayUp() {
        rule.setContent { AppTheme { AppShell() } }
        val tall = rule.onNodeWithTag("bottom-bar").getUnclippedBoundsInRoot().height
        rule.onNodeWithTag("screen-Today").performTouchInput { swipeUp() }
        rule.waitForIdle()
        val slim = rule.onNodeWithTag("bottom-bar").getUnclippedBoundsInRoot().height
        assertTrue("bar did not slim: $tall -> $slim", slim < tall)
        rule.onNodeWithTag("screen-Today").performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertEquals(tall, rule.onNodeWithTag("bottom-bar").getUnclippedBoundsInRoot().height)
    }

    /**
     * The design reserves the bar's tall height precisely so the scrolling content never
     * relayouts while it shrinks - 31 non-lazy rows reflowing every frame, with a feedback
     * path back into the scroll deltas driving the animation, is how this janks.
     */
    @Test
    fun theContentDoesNotMoveWhenTheBarSlims() {
        rule.setContent { AppTheme { AppShell() } }
        val slot = rule.onNodeWithTag("bottom-bar-slot").getUnclippedBoundsInRoot()
        rule.onNodeWithTag("screen-Today").performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertEquals(slot, rule.onNodeWithTag("bottom-bar-slot").getUnclippedBoundsInRoot())
    }

    /** Capture must never get harder, whatever the bar is doing. */
    @Test
    fun theAddButtonSurvivesTheSlimming() {
        rule.setContent { AppTheme { AppShell() } }
        rule.onNodeWithTag("screen-Today").performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Add task").assertIsDisplayed().performClick()
        rule.onNodeWithTag("quick-add-field").assertIsFocused()
    }

    private fun pills() = rule.onAllNodesWithTag("task-flight").fetchSemanticsNodes()

    /**
     * Drives the shell with the flight held still. Catching a real save in flight is not
     * possible here - the write runs in real time, the pill on the test clock, and the pill
     * has always landed before an assertion can see it - so the shell's own rules are
     * driven through [FlightController] and only the one line that calls it from the sheet
     * is left to the eye.
     */
    private fun shell(
        navController: NavHostController? = null,
    ): FlightController {
        val flights = FlightController()
        rule.setContent {
            val nav = navController ?: rememberNavController()
            AppTheme { AppShell(navController = nav, flights = flights) }
        }
        // Let the bar lay out first: the pill needs the add button's and the tabs' measured
        // bounds, and those only arrive once a layout pass has run.
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        return flights
    }

    private fun stepAFewFrames() {
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
    }

    /** An undated task goes to Inbox, and the pill is how you find that out. */
    @Test
    fun aSavedTaskSendsAPillToItsTab() {
        val flights = shell()
        rule.runOnUiThread { flights.start("Zavolat na urad", Destination.Inbox) }
        stepAFewFrames()
        rule.onNodeWithTag("task-flight").assertIsDisplayed()
    }

    /**
     * Review Focus 2: never two pills at once, and the second one is a new flight rather
     * than the first one's leftovers. Both carry the same distance, so if the second pill
     * really started over it is where the first one was at the same age; if it inherited
     * the first one's animation it is much further along - and it would also pulse the
     * first one's tab on landing, which nothing here can see.
     */
    @Test
    fun aSecondSaveReplacesTheFirstPill() {
        val flights = shell()
        rule.runOnUiThread { flights.start("Prvni", Destination.Inbox) }
        rule.mainClock.advanceTimeBy(150)
        val firstX = pillCentreX()

        rule.runOnUiThread { flights.start("Druhy", Destination.Inbox) }
        rule.mainClock.advanceTimeBy(150)
        assertEquals("two pills were in flight at once", 1, pills().size)
        rule.onNodeWithTag("task-flight").assertTextContains("Druhy")
        val secondX = pillCentreX()
        assertTrue(
            "the second pill carried on from the first instead of starting over: " +
                "x=$secondX, the first pill was at $firstX at the same age",
            kotlin.math.abs(secondX - firstX) < 40f,
        )
    }

    /** Where the pill is, measured as it is drawn - the flight moves by layout offset. */
    private fun pillCentreX(): Float {
        val b = rule.onNodeWithTag("task-flight").getUnclippedBoundsInRoot()
        return with(rule.density) { (b.left.toPx() + b.right.toPx()) / 2f }
    }

    /**
     * Review Focus 3: capture always wins over decoration.
     *
     * Only the cancelling half. That the field also comes up focused is asserted by
     * `addButtonOpensFocusedQuickAdd`, but not with a pill in the air: this fixture holds
     * the clock, and focus arrives on a real frame. Letting the clock run here would land
     * the pill before the tap. That combination is Olda's to see in Task 6.
     */
    @Test
    fun tappingAddCancelsTheFlight() {
        val flights = shell()
        rule.runOnUiThread { flights.start("Prvni", Destination.Inbox) }
        stepAFewFrames()
        assertEquals(1, pills().size)

        rule.onNodeWithContentDescription("Add task").performClick()
        stepAFewFrames()
        assertEquals("the pill survived a tap on add", 0, pills().size)
    }

    /**
     * Review Focus 4: the add button is on every screen, not just the four tabs, and a
     * detail belongs to no tab - the pill still flies and the selected tab does not move.
     */
    @Test
    fun aPillFliesFromAScreenThatIsNotATab() {
        lateinit var navController: NavHostController
        val flights = FlightController()
        rule.setContent {
            navController = rememberNavController()
            AppTheme { AppShell(navController = navController, flights = flights) }
        }
        rule.waitForIdle()
        rule.runOnUiThread { navController.navigate(Routes.task(1)) }
        rule.onNodeWithTag("screen-TaskDetail").assertIsDisplayed()

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { flights.start("Z detailu", Destination.Inbox) }
        stepAFewFrames()
        rule.onNodeWithTag("task-flight").assertIsDisplayed()
        todayTab().assertIsSelected()
    }

    /**
     * The app draws edge to edge, so the floating bar has to keep itself out of the
     * phone's gesture bar - otherwise the add button sits under it.
     */
    @Test
    fun bottomBarStaysClearOfTheSystemBar() {
        var systemBar = 0.dp
        rule.setContent {
            val density = LocalDensity.current
            systemBar = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            AppTheme { AppShell() }
        }
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val bar = rule.onNodeWithTag("bottom-bar").getUnclippedBoundsInRoot()
        assertTrue(
            "the system bar is $systemBar tall, but the floating bar is drawn down to " +
                "${root.height - bar.bottom} above the bottom edge",
            bar.bottom <= root.height - systemBar,
        )
    }

    private val noBell = object : BellBooking {
        override fun book(atMillis: Long) = Unit
        override fun cancel() = Unit
    }

    /**
     * The Focus button on a task opens the Focus tab ready to start on that task, the task **sits
     * through a glance at another tab**, and **Back is what gives it up** - after which the tab,
     * visited plainly, names nothing.
     *
     * The middle step used to assert the opposite, because the host cleared the task in an
     * `onDispose` that a tab switch runs even though the Focus entry and its ViewModel both survive
     * one: look away and look back, and the start face had quietly forgotten what he asked for.
     * Reviewed as a defect at the end of Phase 5 and fixed in `AppNavHost`. What the old name
     * promised - a plain visit opens on nothing - is now pinned by the last step instead, on the
     * gesture that really means "I am done with this": Back pops the entry, and the ViewModel
     * holding the task goes with it, so the next visit from the bar starts empty.
     *
     * Runs against a container of its own so the task is not written to Olda's real `tasks.db`.
     */
    @Test
    fun theFocusButtonOnATaskOpensFocusOnThatTaskAndBackIsWhatGivesItUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as TasksApplication
        val dbName = "app-shell-focus-test.db"
        context.deleteDatabase(dbName)
        val container = AppContainer(context, dbName, noBell)
        app.useContainerForTest(container)
        try {
            val title = "Write the annual report"
            val id = runBlocking {
                container.taskRepository.add(title, container.listRepository.inboxId(), null, null, 4)
            }
            lateinit var navController: NavHostController
            rule.setContent {
                navController = rememberNavController()
                AppTheme { AppShell(navController = navController) }
            }
            rule.runOnUiThread { navController.navigate(Routes.task(id)) }
            rule.onNodeWithTag("screen-TaskDetail").assertIsDisplayed()

            rule.onNodeWithTag("task-focus-button").performScrollTo().performClick()
            rule.waitUntil(timeoutMillis = 10_000) {
                rule.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(title).assertIsDisplayed()

            // Not Today: the tab keeps the stack it had, and Today's was the task detail the button
            // was tapped on.
            rule.onNode(tabNamed("Inbox")).performClick()
            rule.waitUntil(timeoutMillis = 10_000) {
                rule.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isEmpty()
            }
            rule.onNode(tabNamed("Focus")).performClick()
            rule.waitUntil(timeoutMillis = 10_000) {
                rule.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty()
            }
            // A tab switch saves the entry it leaves, ViewModel and all, so coming back finds the
            // task exactly where he left it looking at it.
            rule.onNodeWithText(title).assertIsDisplayed()

            // Back does not save it. The entry is destroyed, the ViewModel with it, and the tab
            // opens on nothing the next time it is asked for.
            Espresso.pressBack()
            rule.waitUntil(timeoutMillis = 10_000) {
                rule.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isEmpty()
            }
            rule.onNode(tabNamed("Focus")).performClick()
            rule.waitUntil(timeoutMillis = 10_000) {
                rule.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(title).assertDoesNotExist()
        } finally {
            app.useContainerForTest(null)
            container.database.close()
            context.deleteDatabase(dbName)
        }
    }
}
