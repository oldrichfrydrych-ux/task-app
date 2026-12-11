package cz.olda.tasks.data.focus

/**
 * The one alarm a focus run needs: the bell at the end of a round or a break, or the backstop that
 * ends a run nobody came back to. An interface so the repository can book it without knowing about
 * `AlarmManager`, which stays in `platform/`.
 *
 * At most one is booked at a time, whichever kind: both [book] and [bookLoosely] replace whatever
 * was booked, and [cancel] takes away either.
 */
interface BellBooking {
    /**
     * Books an alarm that must arrive **on the dot**. On Android that means `setAlarmClock`, whose
     * price is the alarm icon in his status bar for as long as it is booked; `FocusAlarms` explains
     * why nothing weaker rings on time.
     */
    fun book(atMillis: Long)

    /**
     * Books an alarm that may arrive late: minutes do not matter to it. Default, so an existing fake
     * needs no change and records it as any other booking.
     *
     * This is for the **backstop**, due eight hours out and only there to put his phone back. It
     * must not be an alarm clock: nothing about it is worth an icon in his status bar through a
     * whole stopwatch session or a long overrun, and a cleanup that lands a quarter of an hour late
     * lands just as well.
     */
    fun bookLoosely(atMillis: Long) = book(atMillis)

    fun cancel()
}

/**
 * What the run wants in that one slot: the moment, and whether it has to be punctual.
 *
 * The kind travels with the time because only the rules know which this is - see [nextBooking] -
 * while only `platform/` knows what punctual costs.
 */
data class Booking(val atMillis: Long, val punctual: Boolean)

/** Puts [booking] in the slot, punctually or loosely as it asks. */
fun BellBooking.place(booking: Booking) {
    if (booking.punctual) book(booking.atMillis) else bookLoosely(booking.atMillis)
}
