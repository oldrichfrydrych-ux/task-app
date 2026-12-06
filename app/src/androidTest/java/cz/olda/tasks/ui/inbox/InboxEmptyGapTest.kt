package cz.olda.tasks.ui.inbox

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.ui.components.CompletionTracker
import cz.olda.tasks.ui.components.Departure
import cz.olda.tasks.ui.components.LocalCompletionTracker
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * "Inbox je prázdný" keeps the clearance every other block below the header has.
 *
 * The scrolling Column this screen used to be put `spacedBy(16.dp)` between all of its children,
 * the empty text included, and 4.dp above the first of them. As lazy items each block carries its
 * own gap, and this one was given a flat 4.dp - right only in the case where the words are the
 * only thing there. Tick the last task and they are not: the row is held, folding, and the words
 * came in 12.dp too close to it, in the one moment Olda is looking at that part of the screen.
 */
class InboxEmptyGapTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or the assertion below that advances the clock by hand
     * passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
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
            dueDate = null,
        ),
        listName = "Inbox",
        listColorHex = "#3D6BE0",
    )

    private class Screen(val tasks: MutableState<List<TaskWithList>>, val tracker: CompletionTracker) {
        /** What the repository does on a tick: stamp the row, then stop emitting it. */
        fun complete(id: Long) {
            tracker.justActedOn = Departure(id, asDone = true)
            tasks.value = tasks.value.filterNot { it.task.id == id }
        }
    }

    private fun show(initial: List<TaskWithList>): Screen {
        val screen = Screen(mutableStateOf(initial), CompletionTracker())
        rule.setContent {
            CompositionLocalProvider(LocalCompletionTracker provides screen.tracker) {
                AppTheme(animationsEnabled = true) {
                    InboxContent(
                        tasks = screen.tasks.value,
                        onToggleDone = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        return screen
    }

    @Test fun theWordsKeepTheirClearanceWhileTheLastRowIsStillFolding() {
        val screen = show(listOf(task(1, "Jediny")))
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { screen.complete(1) }
        // Two frames, not one: the words are a lazy item that did not exist before the tick, and
        // a LazyColumn composes a newly added item on the measure pass after the one that adds
        // it. Still well inside the 120 ms hold, so the row is at full height either way.
        rule.mainClock.advanceTimeBy(16)
        rule.mainClock.advanceTimeBy(16)

        // Named one at a time, so a missing node says which one it was.
        rule.onNodeWithTag("task-1").assertExists()
        rule.onNodeWithTag("inbox-empty").assertExists()
        val rowBottom = rule.onNodeWithTag("task-1").getUnclippedBoundsInRoot().bottom
        val wordsTop = rule.onNodeWithTag("inbox-empty").getUnclippedBoundsInRoot().top

        assertEquals(
            "the words sit ${(wordsTop - rowBottom).value} dp under the folding row, not 16",
            16f, (wordsTop - rowBottom).value, 2f,
        )
    }

    @Test fun andStayWhereTheyAreWhenTheInboxIsSimplyEmpty() {
        show(emptyList())
        rule.waitForIdle()

        val headerBottom = rule.onNodeWithTag("inbox-header").getUnclippedBoundsInRoot().bottom
        val wordsTop = rule.onNodeWithTag("inbox-empty").getUnclippedBoundsInRoot().top

        // Nothing drew above them but the header, so they take the body's own 4.dp and no more.
        // Measured from the header's own bounds, which carry ScreenHeader's bottom padding as
        // well, that comes to 16.9 dp - the number is a baseline, not a spec value. What it pins
        // is that the words do not also take the 16.dp between-blocks gap here: that mistake
        // would read about 28.9.
        assertEquals(
            "the words sit ${(wordsTop - headerBottom).value} dp under the header, not 16.9",
            16.9f, (wordsTop - headerBottom).value, 2f,
        )
    }
}
