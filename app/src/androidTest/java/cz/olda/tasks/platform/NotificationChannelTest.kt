package cz.olda.tasks.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * The one-way door: a channel's sound cannot be changed once the channel exists, so reminders get
 * this app's tone by way of a second channel and the removal of the first.
 *
 * These tests touch the real notification manager, because a channel is not something the app
 * holds - it belongs to Android, which is the whole reason this is awkward.
 */
class NotificationChannelTest {

    private lateinit var context: Context
    private lateinit var manager: NotificationManager

    private val legacyId = "reminders"

    @Before fun open() {
        context = ApplicationProvider.getApplicationContext()
        manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(legacyId)
        manager.deleteNotificationChannel(Notifications.CHANNEL_ID)
    }

    @After fun close() {
        manager.deleteNotificationChannel(legacyId)
    }

    @Test fun theNewChannelCarriesTheReminderSound() {
        Notifications.ensureChannel(context)

        val channel = manager.getNotificationChannel(Notifications.CHANNEL_ID)
        assertNotNull("the channel was not created", channel)
        val sound = channel!!.sound
        assertNotNull("the channel has no sound of its own", sound)
        assertEquals(
            "the channel does not point at the app's own reminder file",
            R.raw.snd_reminder.toString(),
            sound!!.lastPathSegment,
        )
    }

    /** A dead channel left behind would sit in the phone's own settings doing nothing. */
    @Test fun theOldRemindersChannelIsGone() {
        manager.createNotificationChannel(
            NotificationChannel(legacyId, "Reminders", NotificationManager.IMPORTANCE_HIGH),
        )
        assertNotNull("the fixture did not create one to delete", manager.getNotificationChannel(legacyId))

        Notifications.ensureChannel(context)

        assertNull(manager.getNotificationChannel(legacyId))
    }

    /** Called on every start, so the second call must not disturb the first's channel. */
    @Test fun ensureChannelTwiceIsStillANoOp() {
        Notifications.ensureChannel(context)
        val first = manager.getNotificationChannel(Notifications.CHANNEL_ID)

        Notifications.ensureChannel(context)

        val second = manager.getNotificationChannel(Notifications.CHANNEL_ID)
        assertEquals(first.id, second.id)
        assertEquals(first.sound, second.sound)
        assertEquals(first.importance, second.importance)
    }
}
