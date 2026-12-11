package cz.olda.tasks.data.focus

/**
 * The one alarm a focus run needs: the bell at the end of a round or a break. An interface so the
 * repository can book it without knowing about `AlarmManager`, which stays in `platform/`.
 *
 * At most one bell is booked at a time; [book] replaces whatever was booked.
 */
interface BellBooking {
    fun book(atMillis: Long)
    fun cancel()
}
