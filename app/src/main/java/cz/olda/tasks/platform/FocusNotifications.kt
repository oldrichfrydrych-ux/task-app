package cz.olda.tasks.platform

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.elapsedMillis
import cz.olda.tasks.data.focus.remainingMillis
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.sound.SoundLevel
import cz.olda.tasks.widget.tabIntent

/**
 * The two things the focus timer puts in the shade: the ongoing notification that stands for a
 * running session, and the bell.
 *
 * Android-only, so here and not in `data/`; see [Notifications] for the reasoning, and for why the
 * channel ids carry a suffix. The same rule holds: **a channel's settings are immutable once it
 * exists**, so a different tone later means a new id and the old one appended to
 * [RETIRED_CHANNEL_IDS]. The bell's channels carry the app's own tones, which was that one-way door: the old
 * `focus_bell_v1` was plain, so it is retired and the bell now rings on [FOCUS_END_CHANNEL_ID] or
 * [BREAK_END_CHANNEL_ID], or on [SILENT_CHANNEL_ID] when Settings -> Sounds is Off. A different tone
 * later means `_v2` of that channel, never an edit.
 */
object FocusNotifications {

    const val ONGOING_CHANNEL_ID = "focus_v1"
    /** The bell for a round that ended: the long one, and it has to sound with the screen off. */
    const val FOCUS_END_CHANNEL_ID = "focus_end_v1"

    /** The bell for a break that ended. */
    const val BREAK_END_CHANNEL_ID = "break_end_v1"

    /** The bell when Settings -> Sounds is Off: it still shows, and says nothing. */
    const val SILENT_CHANNEL_ID = "focus_silent_v1"

    /** Every id the focus channels had before the ones above; append, never replace.
     * `focus_bell_v1` was the bell before it had a sound, and left in place it would be a dead
     * soundless channel in his notification settings for ever. */
    private val RETIRED_CHANNEL_IDS = listOf("focus_bell_v1")

    /** [RETIRED_CHANNEL_IDS], for the test that says the retired id is never posted to. */
    internal val retiredChannelIds: List<String> get() = RETIRED_CHANNEL_IDS

    // Both ids are NEGATIVE on purpose: Notifications.post uses a reminder's task id as its
    // notification id, task ids start at 1 and only grow, so a positive id here would one day
    // replace some task's reminder (or be replaced by it). The negative range can never be a task.

    /** The ongoing notification, and the one the service is foreground on. */
    const val ONGOING_ID = -7101

    /** The bell. Its own id, so ringing never replaces the ongoing one. */
    const val BELL_ID = -7102

    /** Creating a channel twice is a no-op in Android, so this can run on every start. */
    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(ONGOING_CHANNEL_ID, context.getString(R.string.focus_channel_name), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.focus_channel_description) },
        )
        manager.createNotificationChannel(
            soundingChannel(
                context,
                FOCUS_END_CHANNEL_ID,
                R.string.focus_end_channel_name,
                R.string.focus_end_channel_description,
                sound = "snd_focus_end",
                // Long, as the design's Konec fokusu says.
                vibration = longArrayOf(0, 800),
            ),
        )
        manager.createNotificationChannel(
            soundingChannel(
                context,
                BREAK_END_CHANNEL_ID,
                R.string.break_end_channel_name,
                R.string.break_end_channel_description,
                sound = "snd_break_end",
                // Double, as the design's Konec přestávky says.
                vibration = longArrayOf(0, 200, 150, 200),
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(SILENT_CHANNEL_ID, context.getString(R.string.focus_silent_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    description = context.getString(R.string.focus_silent_channel_description)
                    setSound(null, null)
                    enableVibration(false)
                },
        )
        RETIRED_CHANNEL_IDS.forEach { manager.deleteNotificationChannel(it) }
    }

    /**
     * A channel that rings the app's own tone. It also **asks** to bypass Do Not Disturb, but that
     * request is not what gets the bell through the quiet mode, and must not be relied on: Android
     * drops the flag on a channel created while the app lacks Do Not Disturb access (his to grant),
     * and a channel's settings can never be changed afterwards. What lets the bell through
     * priority-only Do Not Disturb is its ALARM category, see [buildBell].
     *
     * **The usage is USAGE_NOTIFICATION on purpose, and must not become USAGE_ALARM.** Paired with the
     * alarm category it passes priority-only Do Not Disturb (measured), while notification usage
     * still obeys the phone's ringer: a silenced phone stays silent (measured, no playback). That
     * pairing is what satisfies both of the owner's approved designs at once - the sounds design
     * ("silent means silent") and the focus design (the end of a round must sound, screen off).
     * Alarm usage would ring through a silenced phone and break the first.
     *
     * The sound is named, not numbered: see `Notifications.reminderSound` for why a stored
     * resource id is a trap.
     */
    private fun soundingChannel(
        context: Context,
        id: String,
        name: Int,
        description: Int,
        sound: String,
        vibration: LongArray,
    ) = NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_HIGH).apply {
        this.description = context.getString(description)
        setSound(
            Uri.parse("android.resource://${context.packageName}/raw/$sound"),
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        enableVibration(true)
        vibrationPattern = vibration
        setBypassDnd(true)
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
     *
     * [taskTitle] is the **title line**, because the spec names the task as one of the four things
     * this notification holds and a static "Focus" told him nothing about which task he was timing.
     * Null - no task, or one that is gone - falls back to "Focus"; the channel is called Focus
     * either way, so nothing is lost by naming the task instead.
     */
    fun buildOngoing(context: Context, session: FocusSessionEntity, now: Long, taskTitle: String? = null): Notification {
        val paused = session.pausedAt != null
        val left = remainingMillis(session, now)
        val pomodoro = session.mode == FocusMode.POMODORO
        val builder = base(context)
            .setContentTitle(taskTitle?.takeIf { it.isNotBlank() } ?: context.getString(R.string.focus_title))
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

    /**
     * The bell: a round or a break has ended. It is a prompt; it closes nothing.
     *
     * **The category is ALARM on purpose, and it is the line that lets the bell ring while the quiet
     * mode is on.** Measured on his phone under priority-only Do Not Disturb: the same notification
     * as CATEGORY_REMINDER was `intercepted ... new:!allowReminders` (his policy has
     * allowReminders=false), as CATEGORY_ALARM it was `not_intercepted ... new:allowedAlarm`.
     * `setBypassDnd(true)` on the channel does not cover this: Android drops it on a channel created
     * while the app lacks Do Not Disturb access, which is his to grant. The bell is the design's
     * "exact alarm", booked with `setAlarmClock`. Do not change this back to REMINDER because it
     * looks like the natural category; the bell goes silent exactly when he is focusing.
     */
    internal fun buildBell(context: Context, kind: FocusBell.Kind, level: SoundLevel): Notification {
        val round = kind == FocusBell.Kind.ROUND
        return NotificationCompat.Builder(context, bellChannelId(kind, level))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(if (round) R.string.focus_round_done else R.string.focus_break_over))
            .setContentText(context.getString(if (round) R.string.focus_bell_round_text else R.string.focus_bell_break_text))
            .setContentIntent(openFocusTab(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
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

/**
 * The channel a bell is posted to, and so whether it is heard: the silent one when Settings ->
 * Sounds is Off, otherwise the one for what ended. A pure function, so a JVM test can pin it.
 */
internal fun bellChannelId(kind: FocusBell.Kind, level: SoundLevel): String = when {
    level == SoundLevel.Off -> FocusNotifications.SILENT_CHANNEL_ID
    kind == FocusBell.Kind.ROUND -> FocusNotifications.FOCUS_END_CHANNEL_ID
    else -> FocusNotifications.BREAK_END_CHANNEL_ID
}
