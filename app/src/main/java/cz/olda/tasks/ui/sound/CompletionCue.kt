package cz.olda.tasks.ui.sound

import cz.olda.tasks.data.DaySections

/**
 * Which completion sound a tick gets: the longer Den splněn for the last of the day's own tasks,
 * the short Hotovo for everything else.
 *
 * **Overdue does not hold the day open** (Olda's call, 3 December): a task left from last week
 * would otherwise be able to silence Den splněn for ever. Only `timed`, `anytime` and the repeats
 * hidden out of them are the day's own; Tomorrow is one line standing for another day.
 *
 * It follows that **clearing an overdue task never plays it** — if Overdue is not part of the day,
 * finishing one is not finishing the day, and when the day's own tasks are already gone the day was
 * over before that tick.
 *
 * **Only today's day can be finished.** The week strip shows any day of the week, and on a day
 * that is not today `TaskRepository.observeDay` returns an empty Overdue section — so a task that
 * really is overdue arrives here looking like an ordinary one and [taskIsOverdue] cannot catch it.
 * [dayIsToday] is what does. It also settles the other direction, which nothing had decided:
 * clearing the last of next Friday's tasks is not the end of a day either.
 *
 * [sections] is read **before** the write, so the task being ticked is still counted.
 */
fun completionCue(sections: DaySections, taskIsOverdue: Boolean, dayIsToday: Boolean = true): Cue {
    if (taskIsOverdue || !dayIsToday) return Cue.Done
    val daysOwn = sections.timed.size + sections.anytime.size + sections.hiddenRepeats.size
    return if (daysOwn <= 1) Cue.DayDone else Cue.Done
}
