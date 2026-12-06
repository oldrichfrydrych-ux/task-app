package cz.olda.tasks.ui.upcoming

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.UpcomingDay
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.ui.components.CompletionTracker
import cz.olda.tasks.ui.components.Departure
import cz.olda.tasks.ui.components.LocalCompletionTracker
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/**
 * The last task of a day on Upcoming folds, like every other row a gesture takes out.
 *
 * `docs/design.md` says a row that leaves because of a gesture folds, whichever gesture it was,
 * with the same 120 ms hold and spring a completion has always had. Upcoming's days are not a
 * thing the repository stores: they come out of `groupBy { dueDate }`, so a day exists only
 * because some task carries its date. Tick the only task of a day and the day goes with it, in
 * the same emission - and a day that is gone from the list is a day nothing calls
 * [cz.olda.tasks.ui.components.rememberFoldingRows] for, so the row has nothing to fold inside.
 * It and its heading simply blinked out together.
 *
 * Which is the one tick where the motion is most visible, and it was the one tick that skipped it.
 */
class UpcomingFoldTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or every assertion below that advances the clock by
     * hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    @After
    fun letTheClockRunAgain() {
        rule.mainClock.autoAdvance = true
    }

    private val date = LocalDate.of(2026, 11, 24)
    private val other = LocalDate.of(2026, 11, 25)
    private fun heading(day: LocalDate) = "upcoming-day-$day"

    private fun task(id: Long, title: String, day: LocalDate) = TaskWithList(
        task = TaskEntity(
            id = id,
            title = title,
            titleNormalised = title.lowercase(),
            notesNormalised = "",
            listId = 1,
            dueDate = day.toEpochDay(),
        ),
        listName = "Inbox",
        listColorHex = "#3D6BE0",
    )

    private class Screen(val days: MutableState<List<UpcomingDay>>, val tracker: CompletionTracker) {
        /**
         * What the repository really does on a tick: stamp the row, stop emitting it - and drop
         * the whole day when that row was the last thing giving the day its existence. The
         * `mapNotNull` is `groupBy`'s behaviour written out, not a simplification of it.
         */
        fun complete(id: Long) {
            tracker.justActedOn = Departure(id, asDone = true)
            days.value = days.value.mapNotNull { day ->
                val left = day.tasks.filterNot { it.task.id == id }
                if (left.isEmpty() && day.hiddenRepeats.isEmpty()) null else day.copy(tasks = left)
            }
        }
    }

    private fun show(initial: List<UpcomingDay>): Screen {
        val screen = Screen(mutableStateOf(initial), CompletionTracker())
        rule.setContent {
            CompositionLocalProvider(LocalCompletionTracker provides screen.tracker) {
                AppTheme(animationsEnabled = true) {
                    UpcomingContent(
                        days = screen.days.value,
                        onToggleDone = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        return screen
    }

    @Test fun theLastTaskOfADayFoldsInsteadOfGoingWithItsDay() {
        val screen = show(listOf(UpcomingDay(date, listOf(task(1, "Jediny", date)))))
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { screen.complete(1) }
        rule.mainClock.advanceTimeBy(16)

        // Its day has gone from the data and the row has not: it is held, struck through, while
        // it collapses - exactly as a row with a neighbour has always been.
        rule.onNodeWithText("Jediny").assertIsDisplayed()
    }

    @Test fun theDaysHeadingStaysOverTheRowThatIsStillFolding() {
        val screen = show(listOf(UpcomingDay(date, listOf(task(1, "Jediny", date)))))
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { screen.complete(1) }
        rule.mainClock.advanceTimeBy(16)

        // A heading that leaves before its row would drop the row up the screen mid-fold.
        rule.onAllNodesWithTag(heading(date)).assertCountEquals(1)
    }

    @Test fun andBothGoOnceTheFoldIsOver() {
        val screen = show(listOf(UpcomingDay(date, listOf(task(1, "Jediny", date)))))
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { screen.complete(1) }
        rule.mainClock.advanceTimeBy(1500)

        rule.onAllNodesWithTag("task-1").assertCountEquals(0)
        // No empty day left behind: the heading goes once there is nothing under it.
        rule.onAllNodesWithTag(heading(date)).assertCountEquals(0)
    }

    @Test fun aDayThatKeepsATaskIsUntouched() {
        val screen = show(
            listOf(
                UpcomingDay(date, listOf(task(1, "Jediny", date))),
                UpcomingDay(other, listOf(task(2, "Zustava", other))),
            ),
        )
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { screen.complete(1) }
        rule.mainClock.advanceTimeBy(1500)

        rule.onNodeWithText("Zustava").assertIsDisplayed()
        rule.onAllNodesWithTag(heading(other)).assertCountEquals(1)
    }
}
