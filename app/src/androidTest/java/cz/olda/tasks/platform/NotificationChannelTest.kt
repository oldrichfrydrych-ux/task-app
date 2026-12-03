package cz.olda.tasks.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** Every id this app has ever given the reminder channel, newest last. */
    private val legacyIds = listOf("reminders", "reminders_v2")

    @Before fun open() {
        context = ApplicationProvider.getApplicationContext()
        manager = context.getSystemService(NotificationManager::class.java)
        legacyIds.forEach { manager.deleteNotificationChannel(it) }
    }

    /**
     * Leaves the phone as the app would: the channel the app actually posts to is there. Without
     * this a failed run could leave his phone with no reminder channel until the app next starts.
     */
    @After fun close() {
        legacyIds.forEach { manager.deleteNotificationChannel(it) }
        Notifications.ensureChannel(context)
    }

    @Test fun theNewChannelCarriesTheReminderSound() {
        Notifications.ensureChannel(context)

        val channel = manager.getNotificationChannel(Notifications.CHANNEL_ID)
        assertNotNull("the channel was not created", channel)
        val sound = channel!!.sound
        assertNotNull("the channel has no sound of its own", sound)
        // Opened, not merely compared: what matters is that the URI Android stored still resolves
        // to a real file, which is the whole of what a channel's sound has to do.
        context.contentResolver.openInputStream(sound!!)!!.use { stream ->
            assertTrue("the channel's sound resolves to nothing", stream.available() > 0)
        }
    }

    /**
     * **The id must be the resource's name, not its number.** Android keeps the URI string on the
     * channel for as long as the channel lives, and `R.raw.*` numbers are handed out per build: a
     * file added to or removed from `res/raw` in a later release renumbers them, and the stored
     * number would then name a different resource or none at all. A channel's sound cannot be
     * changed afterwards, so that would mean the wrong tone - or silence - for ever, and a
     * `reminders_v3` to get out of it.
     */
    @Test fun theSoundIsNamedByResourceNameSoALaterBuildCannotRenumberIt() {
        Notifications.ensureChannel(context)

        val sound = manager.getNotificationChannel(Notifications.CHANNEL_ID)!!.sound!!
        assertEquals("snd_reminder", sound.lastPathSegment)
        assertEquals(listOf("raw", "snd_reminder"), sound.pathSegments)
    }

    /** Every dead channel, not just the first: each would sit in Android's settings doing nothing. */
    @Test fun everyOlderRemindersChannelIsGone() {
        for (id in legacyIds) {
            manager.createNotificationChannel(
                NotificationChannel(id, "Reminders", NotificationManager.IMPORTANCE_HIGH),
            )
            assertNotNull("the fixture did not create $id", manager.getNotificationChannel(id))
        }

        Notifications.ensureChannel(context)

        for (id in legacyIds) {
            assertNull("$id is still there", manager.getNotificationChannel(id))
        }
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
