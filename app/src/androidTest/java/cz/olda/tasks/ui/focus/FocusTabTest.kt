package cz.olda.tasks.ui.focus

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.ui.AppShell
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.tabNamed
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.today.TodayContent
import cz.olda.tasks.ui.today.TodayState
import cz.olda.tasks.data.DaySections
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The fifth tab, the width it leaves each tab, and the chip on Today that says a session is running.
 *
 * The shell tests run on the real app container like every other `AppShell()` test here, and only
 * read: nothing in this class starts a session in the database.
 */
class FocusTabTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = 1_800_000_000_000L

    private fun inBar() = hasAnyAncestor(hasTestTag("bottom-bar"))

    private fun tabs() = rule.onAllNodes(inBar() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun theBottomBarHasFiveTabsAndTheFifthIsFocus() {
        rule.setContent { AppTheme { AppShell() } }
        assertEquals(5, Destination.entries.size)
        assertEquals("Focus", Destination.entries.last().name)
        assertEquals(5, tabs().fetchSemanticsNodes().size)
        rule.onNode(tabNamed("Focus")).assertIsDisplayed().performClick()
        rule.onNode(tabNamed("Focus")).assertIsSelected()
        // Whichever face the real database is in, the screen is the focus screen and not Today.
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithTag("screen-Focus").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onAllNodesWithTag("screen-Today").assertCountEquals(0)
    }

    /**
     * The width worry the design flags, measured on the real bar rather than reckoned: five tabs
     * and the add button share one pill, and a tab narrower than 44 dp is not a tab a thumb can
     * hit. The labels are checked as well, because a label that does not fit is clipped silently.
     */
    @Test
    fun everyTabIsStillAtLeastFortyFourDpWideOnThisPhone() {
        rule.setContent { AppTheme { AppShell() } }
        val nodes = tabs().fetchSemanticsNodes()
        assertEquals(5, nodes.size)
        val widths = (0 until nodes.size).map { tabs()[it].getUnclippedBoundsInRoot().width }
        android.util.Log.i("FocusTab", "MEASURED tab widths: $widths")
        widths.forEachIndexed { i, w -> assertTrue("tab $i is only $w wide", w >= 44.dp) }

        // What the bar decided about its words: all of them under the icons, or none of them.
        val drawn = Destination.entries.map { destination ->
            rule.onAllNodes(hasText(destination.name) and inBar(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        android.util.Log.i("FocusTab", "labels drawn per tab: $drawn")
        assertTrue("some tabs have a word and some have not: $drawn", drawn.all { it } || drawn.none { it })
        // Drawn or not, every tab has its name for a screen reader and for this test.
        Destination.entries.forEach { rule.onNode(tabNamed(it.name)).assertExists() }
        if (drawn.all { it }) {
            Destination.entries.forEach { destination ->
                val results = mutableListOf<TextLayoutResult>()
                rule.onNode(hasText(destination.name) and inBar(), useUnmergedTree = true)
                    .fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
                    ?.action?.invoke(results)
                val result = results.single()
                // Not `didOverflowWidth`: a centred label is laid out at the full width it was offered
                // and shrunk to its text after, which that property reports as overflow on a label
                // that fits. A cut-off label is one the line breaker had to break.
                val whole = result.multiParagraph.getLineEnd(0, visibleEnd = false) == result.layoutInput.text.length
                assertTrue(
                    "the label ${destination.name} is cut off: ${result.size.width}px of " +
                        "${result.layoutInput.constraints.maxWidth}px, lines=${result.lineCount}",
                    whole && result.lineCount == 1,
                )
            }
        }
    }

    private fun session(plannedMillis: Long? = null, pausedAt: Long? = null) = FocusSessionEntity(
        id = 1, taskId = 7, startedAt = now - 725_000L, endedAt = null, pausedAt = pausedAt,
        mode = FocusMode.STOPWATCH, plannedMillis = plannedMillis,
    )

    private fun uiOf(session: FocusSessionEntity?, title: String? = "Call Pavel") = FocusUi(
        state = FocusState(session = session, breakEndsAt = null, roundsDone = 0, forgotten = false),
        taskId = session?.taskId, taskTitle = title, listName = "Work", listColorHex = null,
        priorMillis = 0, plannedMillis = null, roundsPerSet = 4, breakMillis = 300_000,
    )

    private fun today(chip: @androidx.compose.runtime.Composable () -> Unit) {
        val day = LocalDate.of(2026, 12, 11)
        rule.setContent {
            AppTheme {
                TodayContent(
                    state = TodayState(
                        shownDay = day, isToday = true,
                        sections = DaySections(emptyList(), emptyList(), emptyList(), emptyList()),
                        dots = emptyMap(), weekStart = day.minusDays(4),
                    ),
                    onToggleDone = {}, onOpenTask = {}, onPickDay = {}, onBackToToday = {},
                    focusChip = chip,
                )
            }
        }
    }

    @Test
    fun theChipOnTodayShowsTheRunningSessionAndOpensTheScreen() {
        var opened = 0
        today { RunningChipFor(uiOf(session()), now, onClick = { opened++ }) }
        rule.onNodeWithTag("focus-chip").assertIsDisplayed()
        rule.onNodeWithText("12:05").assertIsDisplayed()
        rule.onNodeWithText("Call Pavel").assertIsDisplayed()
        assertTrue("the chip is under 44 dp tall", rule.onNodeWithTag("focus-chip").getUnclippedBoundsInRoot().height >= 44.dp)
        rule.onNodeWithTag("focus-chip").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun noChipIsDrawnWithNothingRunning() {
        today { RunningChipFor(uiOf(null), now, onClick = {}) }
        rule.onNodeWithTag("today-header").assertIsDisplayed()
        rule.onAllNodesWithTag("focus-chip").assertCountEquals(0)
    }
}
