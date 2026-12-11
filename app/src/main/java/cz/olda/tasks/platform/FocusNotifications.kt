package cz.olda.tasks.platform

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.elapsedMillis
import cz.olda.tasks.data.focus.remainingMillis
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.widget.tabIntent

/**
 * The two things the focus timer puts in the shade: the ongoing notification that stands for a
 * running session, and the bell.
 *
 * Android-only, so here and not in `data/`; see [Notifications] for the reasoning, and for why the
 * channel ids carry a suffix. The same rule holds: **a channel's settings are immutable once it
 * exists**, so a different tone later means a new id and the old one appended to
 * [RETIRED_CHANNEL_IDS]. The bell channel is plain on purpose for now - the app's own sounds are
 * pointed at it by a later task, and that is the one-way door.
 */
object FocusNotifications {

    const val ONGOING_CHANNEL_ID = "focus_v1"
    const val BELL_CHANNEL_ID = "focus_bell_v1"

    /** Every id the focus channels had before the ones above. None yet; append, never replace. */
    private val RETIRED_CHANNEL_IDS = emptyList<String>()

    // Both ids are NEGATIVE on purpose: Notifications.post uses a reminder's task id as its
    // notification id, task ids start at 1 and only grow, so a positive id here would one day
    // replace some task's reminder (or be replaced by it). The negative range can never be a task.

    /** The ongoing notification, and the one the service is foreground on. */
    const val ONGOING_ID = -7101

    /** The bell. Its own id, so ringing never replaces the ongoing one. */
    const val BELL_ID = -7102

    /** Creating a channel twice is a no-op in Android, so this can run on every start. */
    fun ensureChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(ONGOING_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.focus_channel_name))
                .setDescription(context.getString(R.string.focus_channel_description))
                .build(),
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(BELL_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.focus_bell_channel_name))
                .setDescription(context.getString(R.string.focus_bell_channel_description))
                .build(),
        )
        RETIRED_CHANNEL_IDS.forEach { manager.deleteNotificationChannel(it) }
    }

    /**
     * What the service shows before it has read the session, so it is foreground within the
     * seconds Android allows however slow the database is.
     */
    fun buildStarting(context: Context): Notification = base(context)
        .setContentTitle(context.getString(R.string.focus_title))
        .build()

    /**
     * The running session: a clock Android draws itself (no ticking from here), and Pause - or
     * Resume once paused - and End. A Pomodoro counts down to its bell and counts up past it, which
     * is why the service rebuilds this when the bell rings.
     */
    fun buildOngoing(context: Context, session: FocusSessionEntity, now: Long): Notification {
        val paused = session.pausedAt != null
        val left = remainingMillis(session, now)
        val pomodoro = session.mode == FocusMode.POMODORO
        val builder = base(context)
            .setContentTitle(context.getString(R.string.focus_title))
            .setContentText(
                context.getString(
                    when {
                        paused -> R.string.focus_notification_paused
                        pomodoro && left != null && left <= 0 -> R.string.focus_round_done
                        pomodoro -> R.string.focus_notification_pomodoro
                        else -> R.string.focus_notification_stopwatch
                    },
                ),
            )
        if (!paused) {
            val untilBell = left?.takeIf { pomodoro && it > 0 }
            builder
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(untilBell != null)
                .setWhen(if (untilBell != null) now + untilBell else now - elapsedMillis(session, now))
        } else {
            builder.setShowWhen(false)
        }
        if (paused) {
            builder.addAction(0, context.getString(R.string.focus_resume), serviceAction(context, FocusService.ACTION_RESUME))
        } else {
            builder.addAction(0, context.getString(R.string.focus_pause), serviceAction(context, FocusService.ACTION_PAUSE))
        }
        return builder
            .addAction(0, context.getString(R.string.focus_end), serviceAction(context, FocusService.ACTION_STOP))
            .build()
    }

    /** The bell: a round or a break has ended. It is a prompt; it closes nothing. */
    internal fun buildBell(context: Context, kind: FocusBell.Kind): Notification {
        val round = kind == FocusBell.Kind.ROUND
        return NotificationCompat.Builder(context, BELL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(if (round) R.string.focus_round_done else R.string.focus_break_over))
            .setContentText(context.getString(if (round) R.string.focus_bell_round_text else R.string.focus_bell_break_text))
            .setContentIntent(openFocusTab(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    /** Without the permission Android drops the post; it does not throw. */
    @SuppressLint("MissingPermission")
    fun post(context: Context, id: Int, notification: Notification) =
        NotificationManagerCompat.from(context).notify(id, notification)

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    private fun base(context: Context): NotificationCompat.Builder =
        NotificationCompat.Builder(context, ONGOING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openFocusTab(context))

    /**
     * A button for the service. The action is in the intent's **data** as well as its action:
     * `PendingIntent`s are matched without extras, and distinct data keeps Pause, Resume and End
     * from sharing one.
     */
    internal fun serviceIntent(context: Context, action: String): Intent =
        Intent(context, FocusService::class.java)
            .setAction(action)
            .setData(Uri.parse("tasks://focus/$action"))

    private fun serviceAction(context: Context, action: String) = PendingIntent.getService(
        context,
        0,
        serviceIntent(context, action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** A tap opens the app on the Focus tab; where acknowledging the round is one tap away. */
    private fun openFocusTab(context: Context) = PendingIntent.getActivity(
        context,
        FOCUS_TAB_REQUEST_CODE,
        tabIntent(context, Destination.Focus),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private const val FOCUS_TAB_REQUEST_CODE = 71
}
