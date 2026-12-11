package cz.olda.tasks.data.focus

import cz.olda.tasks.data.entity.FocusSessionEntity

/**
 * What an arriving bell means, and what a run wants booked next: the rules behind the **backstop**,
 * the one thing that ends a run Olda never came back to.
 *
 * Without it he starts a round, is called away, and the phone stays on priority-only Do Not Disturb
 * until he next opens the app - because nothing anywhere ends a session that is never acknowledged.
 *
 * The backstop needs no second alarm. The bell is one slot that a booking replaces (see
 * [BellBooking]), and after a round's bell has rung nothing is booked unless a break starts - and a
 * break starting means he came back. So the slot is free, the backstop takes it, and what an
 * arriving alarm *was* is read from the run's own state rather than carried by the alarm: that is
 * what [bellOutcome] answers. A stopwatch has no bell at all, so its slot is free from the first
 * second and the backstop is booked at the start; it still fits in one slot.
 *
 * Which is not to say the backstop covers everything. **A paused session is released by the pause
 * itself**, not by any threshold - [runHoldsTheQuiet] says why no alarm could ever have done it.
 *
 * **Nothing here closes a row.** Ending the run - the quiet released, the bell cancelled, the break
 * keys cleared - is not the same as closing the session, and the row is left open for the forgotten
 * panel to resolve. Stamping an end on it eight hours after a 25-minute round would invent focus
 * time he never spent, in a total he cannot check against anything.
 */
enum class BellOutcome {
    /** A stale booking: nothing is open, or the session was paused since. Say nothing, book nothing. */
    Nothing,

    /** A Pomodoro round reached its length: ring, and book the backstop behind it. */
    RoundEnded,

    /** A break reached its end: ring. With nothing open the quiet goes back on its own. */
    BreakEnded,

    /** Nobody came back: end the run and leave the row. */
    RunAbandoned,
}

/**
 * Why the bell's alarm fired, worked out from the run at [now] and nothing the alarm carried.
 *
 * Reading the state and not the intent is what lets one alarm slot serve both the round's bell and
 * the backstop behind it: an open session that has been running unanswered past the forgotten
 * threshold can only be the latter, since the round's own bell fires long before.
 */
fun bellOutcome(session: FocusSessionEntity?, breakEndsAt: Long?, now: Long): BellOutcome = when {
    session == null -> if (breakEndsAt != null) BellOutcome.BreakEnded else BellOutcome.Nothing
    session.pausedAt != null -> BellOutcome.Nothing
    runIsAbandoned(session, now) -> BellOutcome.RunAbandoned
    else -> BellOutcome.RoundEnded
}

/**
 * Whether [session] is a run nobody came back to: open, not paused, and [isForgotten] - the very
 * threshold at which the forgotten panel offers its three ways out.
 *
 * One notion of "he walked away" and not a short grace of its own, because this app makes the
 * overrun first-class: a round is not cut by its bell, it runs until he acknowledges it, and
 * `aSessionRunsPastItsPlannedLengthUntilAcknowledged` pins ninety minutes past the bell as worked
 * time. Letting distraction back in at minute thirty of real work is the thing the feature exists
 * to prevent. The wait costs little and is visible: the quiet is priority-only, so alarms, starred
 * callers and repeat callers still get through, and the ongoing notification keeps its Stop action
 * up the whole time.
 */
fun runIsAbandoned(session: FocusSessionEntity, now: Long): Boolean =
    session.pausedAt == null && isForgotten(session, now)

/**
 * Whether the run still owes his phone its silence: there is a session, it is **not paused**, and
 * nobody has walked away from it.
 *
 * **Pause gives the phone back.** Pause means he has stepped out, and holding the phone silent
 * while he is admittedly not focusing has nothing to be said for it; it is also what pause already
 * means everywhere else here, where paused time is not worked time. Resume takes the quiet again,
 * because `QuietMode.follow` runs on every change to the row.
 *
 * It has to be the pause itself and not a timer. A session paused and never resumed outlives **any**
 * threshold: [elapsedMillis] subtracts the open pause, so its elapsed time is frozen and
 * [isForgotten] can never trip, and no backstop would ever fire to rescue it. That was a hole, not a
 * scope limit - his phone would have stayed on priority-only for good.
 *
 * A break is not here: whether an open break holds the quiet is `QuietRestore.decide`'s call, and it
 * says yes, because a break is still focusing.
 */
fun runHoldsTheQuiet(session: FocusSessionEntity?, now: Long): Boolean =
    session != null && session.pausedAt == null && !runIsAbandoned(session, now)

/**
 * When the backstop for [session] is due: the moment its *elapsed* time passes the threshold, so a
 * session that spent two of its hours paused gets those two hours back before it is given up on.
 *
 * A millisecond past, because [isForgotten] is strictly greater - the alarm must land on a reading
 * that already counts as forgotten, and an alarm never fires early.
 */
fun backstopAt(session: FocusSessionEntity, now: Long): Long =
    now + (FORGOTTEN_AFTER_MILLIS - elapsedMillis(session, now)).coerceAtLeast(0) + 1

/**
 * The one alarm an open [session] wants at [now], or null for none: what is left of its Pomodoro
 * round, and otherwise the backstop.
 *
 * The single answer for every place that books for an open session - a start, a resume, the bell
 * itself, and the re-arm after a restart - so none of them can leave a run with nothing booked.
 *
 * **Otherwise covers a stopwatch as well as a rung round.** A stopwatch has no round and so no bell,
 * which used to mean it booked nothing at all - and a stopwatch left running then held his phone
 * quiet with nothing anywhere due to end it. The slot is free from its first second, so the backstop
 * takes it, eight hours out.
 *
 * Only the round's bell is [Booking.punctual]. The backstop may arrive late, which is what keeps
 * Android's alarm icon out of his status bar for the hours it is booked.
 *
 * A paused session wants nothing: its bell is cancelled and its elapsed time does not move. Nothing
 * is owed for it either - pause releases the quiet; see [runHoldsTheQuiet].
 */
fun nextBooking(session: FocusSessionEntity, now: Long): Booking? {
    if (session.pausedAt != null) return null
    val left = remainingMillis(session, now)
    if (left != null && left > 0) return Booking(now + left, punctual = true)
    return Booking(backstopAt(session, now), punctual = false)
}
