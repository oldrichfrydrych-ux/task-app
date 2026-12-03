package cz.olda.tasks.ui.sound

import cz.olda.tasks.data.DaySections
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which of the two completion sounds a tick gets.
 *
 * The rule Olda settled on 3 December: Overdue does not hold the day open, so a stale task from
 * last week can never silence Den splněn — and, following from that, clearing an overdue task is
 * not finishing the day and never plays it.
 */
class CompletionCueTest {

    @Test
    fun theLastOfTheDaysOwnTasksGivesDayDone() {
        val sections = sections(timed = 1)
        assertEquals(Cue.DayDone, completionCue(sections, taskIsOverdue = false))
    }

    @Test
    fun aDayStillHoldingOverdueWorkStillGivesDayDone() {
        val sections = sections(timed = 1, overdue = 3)
        assertEquals(Cue.DayDone, completionCue(sections, taskIsOverdue = false))
    }

    @Test
    fun tomorrowDoesNotHoldTheDayOpen() {
        val sections = sections(timed = 1, tomorrow = 2)
        assertEquals(Cue.DayDone, completionCue(sections, taskIsOverdue = false))
    }

    @Test
    fun hiddenRepeatsStillHoldTheDayOpen() {
        val sections = sections(timed = 1, hiddenRepeats = 1)
        assertEquals(Cue.Done, completionCue(sections, taskIsOverdue = false))
    }

    @Test
    fun tickingAnOverdueTaskNeverGivesDayDone() {
        val sections = sections(timed = 0, overdue = 1)
        assertEquals(Cue.Done, completionCue(sections, taskIsOverdue = true))
    }

    @Test
    fun anyOtherTaskGivesDone() {
        val sections = sections(timed = 2, anytime = 1)
        assertEquals(Cue.Done, completionCue(sections, taskIsOverdue = false))
    }

    private fun sections(
        timed: Int = 0,
        anytime: Int = 0,
        overdue: Int = 0,
        tomorrow: Int = 0,
        hiddenRepeats: Int = 0,
    ) = DaySections(
        overdue = rows(overdue),
        timed = rows(timed),
        anytime = rows(anytime),
        tomorrow = rows(tomorrow),
        hiddenRepeats = rows(hiddenRepeats),
    )

    private fun rows(count: Int) = (1..count).map { index ->
        TaskWithList(
            task = TaskEntity(
                id = index.toLong(),
                title = "task $index",
                titleNormalised = "task $index",
                notesNormalised = "",
                listId = 1,
            ),
            listName = "Inbox",
            listColorHex = "#E85A4F",
        )
    }
}
