package cz.olda.tasks.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import cz.olda.tasks.data.reminder.Ring

/**
 * The only file in the app that touches [AlarmManager].
 *
 * **One alarm at a time.** The app books the earliest ring and nothing else; when it fires, the
 * receiver posts it and books the one after. An alarm for every pending reminder would mean
 * hundreds of registered alarms to keep in step with every edit, where this leaves one thing to
 * get right — and because every booking uses the same request code, re-booking replaces what was
 * there rather than adding to it, so doing it twice is the same as doing it once.
 *
 * `setExactAndAllowWhileIdle` needs no permission check here: `USE_EXACT_ALARM` is in the manifest
 * and granted at install, which is the route Olda chose on 28 Nov precisely so there is no refusal
 * to handle.
 *
 * **It does not fire at the minute, and that is Olda's decision, not an oversight.** Measured on
 * his phone on 12 Dec 2026 (Android 16, two 25-minute bookings, each timed off `logcat -b system`'s
 * `AlarmManager: sending alarm` line): 1 min 48 s late one time, 2 min 02 s **early** the other -
 * early because ColorOS rewrote the alarm's `whenElapsed` backwards onto the instant another app's
 * alarm was due and sent the two together. `dumpsys alarm` gives the booking a window of three
 * quarters of the wait, capped at an hour, and says `exactAllowReason=policy_permission` while
 * doing it, so the granted permission is not what would buy the minute.
 *
 * The only call that books at window 0 is `setAlarmClock`, which [FocusAlarms] uses for the focus
 * bell; its price is an alarm-clock icon in the status bar for as long as the alarm is booked, and
 * for reminders that would be permanent rather than for the length of a round. Olda weighed that on
 * 28 Nov and chose the icon-free version, and when he was asked again on 12 Dec with the two
 * timings above in hand he chose the same thing: two minutes either side is the same order as the
 * 74 s he accepted then. It is a decision he has now made twice. See `docs/design.md`, "Reminders".
 * **So do not quietly promote this to `setAlarmClock` to make a test or a dump look tidier - it
 * changes what his status bar looks like every day, and it is his call to make.**
 */
class ReminderScheduler(private val context: Context) : AlarmBooking {

    private val alarms = context.getSystemService(AlarmManager::class.java)

    override fun book(ring: Ring) {
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ring.atMillis, pendingIntent(ring))
    }

    /** Cancels by matching the request code; the extras play no part in matching. */
    override fun cancel() {
        alarms.cancel(pendingIntent(Ring(0, emptyList())))
    }

    private fun pendingIntent(ring: Ring): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, ReminderReceiver::class.java)
            .putExtra(ReminderReceiver.EXTRA_AT_MILLIS, ring.atMillis)
            .putExtra(ReminderReceiver.EXTRA_TASK_IDS, ring.taskIds.toLongArray()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        /** One code for the whole app, so a new booking replaces the old one. */
        const val REQUEST_CODE = 1
    }
}
