package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity

/** A session with more than this much elapsed (not wall-clock) time is treated as forgotten. */
const val FORGOTTEN_AFTER_MILLIS = 8L * 60 * 60 * 1000

/**
 * What the focus ring draws: [fraction] of a lap (0f..1f), whether the plan has been passed
 * ([overPlan], which turns the ring to the overrun colour) and by how much ([overMillis]).
 */
data class RingState(val fraction: Float, val overPlan: Boolean, val overMillis: Long)

/**
 * Time worked in [session] at [now]: the whole sitting less the pauses already taken and any pause
 * still open. Pure arithmetic with no ticking; never below zero, so a clock that jumps backwards
 * shows nothing rather than a negative time.
 */
fun elapsedMillis(session: FocusSessionEntity, now: Long): Long {
    val openPause = session.pausedAt?.let { (now - it).coerceAtLeast(0) } ?: 0L
    return (now - session.startedAt - session.pausedMillis - openPause).coerceAtLeast(0)
}

/** Time left in a Pomodoro round, never negative; null for a stopwatch, which has no round. */
fun remainingMillis(session: FocusSessionEntity, now: Long): Long? {
    if (session.mode != FocusMode.POMODORO) return null
    val planned = session.plannedMillis ?: return null
    return (planned - elapsedMillis(session, now)).coerceAtLeast(0)
}

/**
 * The ring for [session]: the task's earlier time ([priorMillis]) plus this sitting, against
 * [plannedMillis]. The plan is a parameter because the two modes get it from different places (a
 * round's length, or the task's own duration). Null or non-positive means no plan: a bare track.
 */
fun ringFraction(
    session: FocusSessionEntity,
    priorMillis: Long,
    plannedMillis: Long?,
    now: Long,
): RingState {
    if (plannedMillis == null || plannedMillis <= 0) return RingState(0f, false, 0L)
    val total = priorMillis + elapsedMillis(session, now)
    val over = (total - plannedMillis).coerceAtLeast(0)
    return RingState(
        fraction = (total.toDouble() / plannedMillis).toFloat().coerceIn(0f, 1f),
        overPlan = over > 0,
        overMillis = over,
    )
}

/**
 * The `pausedMillis` a hand-corrected row keeps once its span is [startedAt] to [endedAt].
 *
 * **His pauses are not his to lose.** The editor asks for Started, Ended and Task and says nothing
 * about pauses, so clearing them turned a nudged end into free minutes: a forty-minute record
 * became forty-five, and typing only the end of a forgotten session converted two paused hours into
 * worked time. He types a span, never a worked time; the pauses he really took keep coming out of it.
 *
 * They go only when the typed span has no room left for them, which would leave the row worth
 * nothing or less - and that case is not silent either: the editor says so before he saves.
 */
fun pausesAfterCorrection(pausedMillis: Long, startedAt: Long, endedAt: Long): Long =
    if (endedAt - startedAt > pausedMillis) pausedMillis else 0

/** True past eight hours of elapsed time, so a session paused for a day is not forgotten. */
fun isForgotten(session: FocusSessionEntity, now: Long): Boolean =
    elapsedMillis(session, now) > FORGOTTEN_AFTER_MILLIS
