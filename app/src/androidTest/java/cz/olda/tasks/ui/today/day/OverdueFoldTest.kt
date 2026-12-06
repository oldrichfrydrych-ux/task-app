package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.components.CompletionTracker
import cz.olda.tasks.ui.components.Departure
import cz.olda.tasks.ui.components.LocalCompletionTracker
import cz.olda.tasks.ui.components.rememberFoldingRows
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test

/**
 * The Day view's overdue strip folds a row he acted on, exactly as every other list does.
 *
 * The spec puts the row gestures on this strip and then says a row that leaves because of a
 * gesture folds, "with the same 120 ms hold and spring a completion has always had". The strip
 * had neither: it drew its rows straight, so a ticked task was simply absent from the next list
 * Room emitted and the gap shut in one frame. On a Today screen whose tasks are mostly overdue -
 * Olda's - that strip is where nearly every tick lands, so it was the fold he actually saw.
 */
class OverdueFoldTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or every assertion in this class that advances the
     * clock by hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    @After
    fun letTheClockRunAgain() {
        rule.mainClock.autoAdvance = true
    }

    private fun task(id: Long, title: String) = TaskWithList(
        task = TaskEntity(
            id = id,
            title = title,
            titleNormalised = title.lowercase(),
            notesNormalised = "",
            listId = 1,
            dueDate = 20000,
        ),
        listName = "Inbox",
        listColorHex = "#3D6BE0",
    )

    private class Strip(val items: MutableState<List<TaskWithList>>, val tracker: CompletionTracker) {
        /** What the repository does on a tick: stamp the row, then stop emitting it. */
        fun complete(id: Long) {
            tracker.justActedOn = Departure(id, asDone = true)
            items.value = items.value.filterNot { it.task.id == id }
        }
    }

    private fun show(initial: List<TaskWithList>): Strip {
        val strip = Strip(mutableStateOf(initial), CompletionTracker())
        rule.setContent {
            CompositionLocalProvider(LocalCompletionTracker provides strip.tracker) {
                AppTheme(animationsEnabled = true) {
                    // The strip is a contribution to Today's own list now, so the harness has to
                    // bring the list and the fold state it is given. The two tests below are
                    // unchanged: what the strip does on a tick is the same question as before.
                    val rows = rememberFoldingRows(strip.items.value)
                    LazyColumn {
                        overdueRows(
                            rows = rows,
                            onOpenTask = {},
                            onToggleDone = {},
                        )
                    }
                }
            }
        }
        return strip
    }

    @Test
    fun aTickedOverdueRowFoldsInsteadOfVanishing() {
        val strip = show(listOf(task(1, "Prvni"), task(2, "Druhy")))
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { strip.complete(1) }
        rule.mainClock.advanceTimeBy(16)

        // Its data has gone and the row has not: it is held, struck through, while it collapses.
        rule.onNodeWithText("Prvni").assertIsDisplayed()
    }

    @Test
    fun andItDoesEventuallyGo() {
        val strip = show(listOf(task(1, "Prvni"), task(2, "Druhy")))
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { strip.complete(1) }
        rule.mainClock.advanceTimeBy(1500)

        rule.onAllNodesWithTag("task-1").assertCountEquals(0)
        rule.onNodeWithText("Druhy").assertIsDisplayed()
    }
}
