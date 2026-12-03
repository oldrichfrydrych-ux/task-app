package cz.olda.tasks.platform

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cz.olda.tasks.MainActivity
import cz.olda.tasks.R

/**
 * The reminder notification: one per task, so Done and Snooze always mean one specific thing.
 *
 * Android-only, and so outside `data/`, which Phase 8 lifts to Windows. Everything in
 * `cz.olda.tasks.platform` is what that phase replaces, and nothing outside it is.
 *
 * Several reminders in the same morning are posted into one group, because every task dated with
 * no time rings at 08:00 and a day with six of them should not be six separate buzzes: Android
 * collapses a group under its summary and lets Olda expand it.
 *
 * Building a notification and posting it are separate here on purpose; [ReminderNotifier] says why.
 */
object Notifications {

    /**
     * **The suffix is not a version number, it is a count of one-way doors.**
     *
     * A notification channel's sound cannot be changed once the channel exists — Android treats it
     * as the user's to set from there on — so giving reminders the app's own tone meant a new
     * channel and the deletion of the old one. Deleting is not forgetting: Android keeps a deleted
     * channel's settings and restores them if the same id comes back, **so a sound that went out
     * wrong on an id is wrong on that id for ever.** `reminders_v2` went out carrying a numeric
     * resource id, which a later build can renumber; `_v3` is what it took to correct that, and
     * nothing was lost only because v2 was hours old.
     *
     * Anyone wanting a different tone must do the same again: a new id, the old one appended to
     * [RETIRED_CHANNEL_IDS], and the knowledge that it discards whatever Olda has set on the old
     * channel by hand and cancels any reminder sitting in the shade.
     */
    const val CHANNEL_ID = "reminders_v3"

    /**
     * Every id this app has given the reminder channel before [CHANNEL_ID]. Deleted on every
     * start so none of them sits in Android's settings dead. Append, never replace: a phone can
     * be upgrading from any of them.
     */
    private val RETIRED_CHANNEL_IDS = listOf("reminders", "reminders_v2")

    /** Room's ids start at 1, so 0 is free for the group summary and can never be a task. */
    const val SUMMARY_ID = 0

    const val GROUP_KEY = "cz.olda.tasks.reminders"

    /** Which task a tapped notification should open; read by [MainActivity]. */
    const val EXTRA_TASK_ID = "cz.olda.tasks.taskId"

    /**
     * Creates the channel if it is not there. Creating one twice is a no-op in Android, so this can
     * be called on every start and nothing has to remember whether it has run.
     */
    fun ensureChannel(context: Context) {
        val channel = NotificationChannelCompat
            .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(context.getString(R.string.reminder_channel_name))
            .setDescription(context.getString(R.string.reminder_channel_description))
            // The app's own tone, with notification attributes so it rides the notification
            // volume and routes like the notification it is - not like interface feedback.
            .setSound(
                reminderSound(context),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(channel)
        // Harmless once they are gone, which is why this can run on every start beside the create.
        RETIRED_CHANNEL_IDS.forEach { manager.deleteNotificationChannel(it) }
    }

    /**
     * The reminder WAV as a URI Android can play, **named rather than numbered**.
     *
     * `R.raw.snd_reminder` is a number aapt hands out per build, and Android keeps whatever string
     * it is given on the channel for as long as the channel lives. Add or remove a file in
     * `res/raw` in a later release and a stored number would name a different resource, or none —
     * and since a channel's sound cannot be changed afterwards, that would be the wrong tone, or
     * silence, for ever. The name is resolved when the sound is played, so it cannot drift.
     */
    private fun reminderSound(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/raw/snd_reminder")

    /**
     * One task's reminder: its title, the name of its list, and nothing else — it is a reminder,
     * not a second copy of the task row. Tapping it opens that task's detail screen.
     */
    fun buildReminder(context: Context, taskId: Long, title: String, listName: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(listName)
            .setContentIntent(tapPendingIntent(context, taskId))
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(
                0,
                context.getString(R.string.reminder_done),
                actionPendingIntent(context, taskId, ReminderActionReceiver.ACTION_DONE),
            )
            .addAction(
                0,
                context.getString(R.string.reminder_snooze),
                actionPendingIntent(context, taskId, ReminderActionReceiver.ACTION_SNOOZE),
            )
            .build()

    /**
     * The row Android shows when several reminders are collapsed together. It carries no actions —
     * Done and Snooze belong to one task and this stands for several — but it does open the app,
     * because when the group is collapsed this is the only row there is to tap.
     */
    fun buildSummary(context: Context, count: Int): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.resources.getQuantityString(R.plurals.reminder_summary, count, count))
            .setContentIntent(openAppPendingIntent(context))
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

    /** The notification's id is the task's own, so a second post replaces the first. */
    @SuppressLint("MissingPermission") // Without the permission Android drops the post; it does not throw.
    fun post(context: Context, notificationId: Long, notification: Notification) =
        NotificationManagerCompat.from(context).notify(notificationId.toInt(), notification)

    /**
     * Takes a reminder away, and the group summary with it when that was the last one under it.
     * Otherwise "3 tasks today" is left sitting in the shade over nothing, which is precisely the
     * "a notification keeps coming back after it has been dealt with" failure this phase set out
     * to avoid.
     */
    fun cancelReminder(context: Context, taskId: Long) {
        val manager = NotificationManagerCompat.from(context)
        manager.cancel(taskId.toInt())
        if (summaryIsOrphaned(liveReminderIds(context), taskId.toInt())) manager.cancel(SUMMARY_ID)
    }

    /**
     * Whether the summary has nothing left to stand for. [justCancelled] is excluded rather than
     * trusted to have gone already: cancelling is asynchronous, so the notification being removed
     * can still be in the system's list when this is asked.
     */
    internal fun summaryIsOrphaned(live: Set<Int>, justCancelled: Int): Boolean =
        (live - justCancelled).isEmpty()

    /** The reminders in the shade right now, the summary itself excluded. */
    private fun liveReminderIds(context: Context): Set<Int> =
        context.getSystemService(NotificationManager::class.java)
            ?.activeNotifications
            ?.filter { it.id != SUMMARY_ID && it.notification.group == GROUP_KEY }
            ?.map { it.id }
            ?.toSet()
            .orEmpty()

    /**
     * The intent behind a tap. The task id is in the intent's **data** as well as its extras,
     * because `PendingIntent`s are matched without looking at extras: without distinct data, two
     * reminders would share one and both would open whichever task was posted last.
     */
    internal fun tapIntent(context: Context, taskId: Long): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("tasks://reminder/$taskId"))
            .putExtra(EXTRA_TASK_ID, taskId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /**
     * Done and Snooze for one task. The task id is in the data here too, and so is the action, so
     * the two buttons of one reminder — and the same button of two reminders — cannot share a
     * `PendingIntent` and act on the wrong task.
     */
    internal fun actionIntent(context: Context, taskId: Long, action: String): Intent =
        Intent(context, ReminderActionReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("tasks://reminder/$taskId/$action"))
            .putExtra(ReminderActionReceiver.EXTRA_TASK_ID, taskId)

    private fun actionPendingIntent(context: Context, taskId: Long, action: String) =
        PendingIntent.getBroadcast(
            context,
            0,
            actionIntent(context, taskId, action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** The app, on no task in particular: what the group summary opens. */
    private fun openAppPendingIntent(context: Context) = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("tasks://reminders"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun tapPendingIntent(context: Context, taskId: Long) = PendingIntent.getActivity(
        context,
        0,
        tapIntent(context, taskId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
