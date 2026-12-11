package cz.olda.tasks.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.widget.tabIntent

/**
 * The focus bell, as an exact alarm: the end of a round, or of a break.
 *
 * One request code, so a new booking replaces the old one - which is also what [BellBooking]
 * promises: at most one bell at a time. What rings is [FocusBellReceiver]. An alarm and not the
 * service's own timer, because the service can be gone by then (the system stops it, the phone
 * restarts) and the bell must not depend on it.
 *
 * **`setAlarmClock`, not `setExactAndAllowWhileIdle` as [ReminderScheduler] uses.** Measured on
 * Olda's phone on 11 Dec 2026 (`dumpsys alarm`, Android 16): `setExactAndAllowWhileIdle` and
 * `setExact` from this app, `USE_EXACT_ALARM` granted and `canScheduleExactAlarms()` true, are
 * both booked as *windowed* alarms - a 25-minute booking got a window of 18 min 45 s and had not
 * rung two minutes after its time - while `setAlarmClock` is booked with window 0. A bell that
 * can ring a quarter of an hour late is not a bell. The price: Android treats it as an alarm
 * clock, so the status bar shows its alarm icon and the "next alarm" line shows it while a round
 * is running.
 */
class FocusAlarms(private val context: Context) : BellBooking {

    private val alarms = context.getSystemService(AlarmManager::class.java)

    override fun book(atMillis: Long) {
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(atMillis, showFocusTab()), ring())
    }

    /**
     * The backstop, booked **without** the alarm-clock treatment: the same slot and the same token,
     * so it still replaces and is still cancelled by [cancel], but no status-bar icon and no "next
     * alarm" line for the eight hours it waits.
     *
     * `setAndAllowWhileIdle` and not `set`, because Doze defers a plain `set` indefinitely and this
     * has to arrive eventually; and not the exact variants, because those are what Android dresses
     * up as an alarm clock. Inexact is right on its own terms - the backstop only puts his phone
     * back, and a cleanup that lands a quarter of an hour late lands just as well.
     */
    override fun bookLoosely(atMillis: Long) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, ring())
    }

    /**
     * Cancels the alarm and the token it was booked with. `AlarmManager.cancel` alone leaves the
     * `PendingIntent` alive, which is harmless to ringing but leaves "is a bell booked" with no
     * honest answer; this way a booked bell is exactly a live token.
     */
    override fun cancel() {
        val token = ring()
        alarms.cancel(token)
        token.cancel()
    }

    private fun ring(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, FocusBellReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** What tapping the alarm icon opens: the Focus tab. */
    private fun showFocusTab(): PendingIntent = PendingIntent.getActivity(
        context,
        SHOW_REQUEST_CODE,
        tabIntent(context, Destination.Focus),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    internal companion object {
        /** Distinct from [ReminderScheduler]'s, so the two never replace each other. */
        const val REQUEST_CODE = 2
        private const val SHOW_REQUEST_CODE = 72
    }
}
