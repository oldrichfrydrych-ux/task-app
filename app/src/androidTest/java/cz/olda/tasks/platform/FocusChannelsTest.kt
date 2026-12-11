package cz.olda.tasks.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.sound.SoundLevel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the focus channels are once Android has them: which tone each carries, that the silent one carries nothing, and that the old bell
 * channel is gone.
 *
 * Read back from the system's own record of the channel, because a channel's settings are fixed
 * when it is first created - what the code says it wants and what the phone holds can differ.
 */
@RunWith(AndroidJUnit4::class)
class FocusChannelsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    // Deliberately no assertion that the two sounding channels can bypass Do Not Disturb. The code asks
    // (`setBypassDnd(true)`), but Android keeps the flag only on a channel created while the app
    // holds Do Not Disturb access, which is his to grant, so what the phone holds is not what the code
    // asked for and a test of either would lie. What carries the bell through his priority-only Do Not
    // Disturb is the alarm category, pinned below; the reasoning is on `soundingChannel` and `buildBell`.

    @Before
    fun setUp() {
        FocusNotifications.ensureChannels(context)
    }

    @Test
    fun theFocusEndChannelRingsItsOwnToneByName() {
        val channel = channel("focus_end_v1")
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals("android.resource://${context.packageName}/raw/snd_focus_end", channel.sound.toString())
        assertEquals(AudioAttributes.USAGE_NOTIFICATION, channel.audioAttributes.usage)
        assertTrue(channel.shouldVibrate())
        assertArrayEquals(longArrayOf(0, 800), channel.vibrationPattern)
    }

    @Test
    fun theBreakEndChannelRingsItsOwnToneWithADoubleVibration() {
        val channel = channel("break_end_v1")
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals("android.resource://${context.packageName}/raw/snd_break_end", channel.sound.toString())
        assertEquals(AudioAttributes.USAGE_NOTIFICATION, channel.audioAttributes.usage)
        assertArrayEquals(longArrayOf(0, 200, 150, 200), channel.vibrationPattern)
    }

    @Test
    fun theSilentChannelCarriesNeitherSoundNorVibrationNorABypass() {
        val channel = channel("focus_silent_v1")
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        assertFalse(channel.canBypassDnd())
    }

    @Test
    fun theOldBellChannelIsDeletedEvenWhenItWasThere() {
        manager.createNotificationChannel(
            NotificationChannel("focus_bell_v1", "old", NotificationManager.IMPORTANCE_HIGH),
        )
        assertNotNull(manager.getNotificationChannel("focus_bell_v1"))
        FocusNotifications.ensureChannels(context)
        assertNull("a dead soundless channel would stay in his settings", manager.getNotificationChannel("focus_bell_v1"))
    }

    @Test
    fun theBellIsBuiltForTheChannelItsKindAndTheSoundsSettingNameAndTheTonesAreRealFiles() {
        assertEquals("focus_end_v1", FocusNotifications.buildBell(context, FocusBell.Kind.ROUND, SoundLevel.Important).channelId)
        assertEquals("break_end_v1", FocusNotifications.buildBell(context, FocusBell.Kind.BREAK, SoundLevel.All).channelId)
        assertEquals("focus_silent_v1", FocusNotifications.buildBell(context, FocusBell.Kind.ROUND, SoundLevel.Off).channelId)
        for (name in listOf("snd_focus_end", "snd_break_end", "snd_focus_start")) {
            assertTrue("$name must be in res/raw", context.resources.getIdentifier(name, "raw", context.packageName) != 0)
        }
    }

    /** What lets the bell through his own priority-only Do Not Disturb: see `buildBell`. */
    @Test
    fun everyBellIsAnAlarmCategoryNotificationSoItGetsThroughPriorityOnlyDoNotDisturb() {
        for (kind in FocusBell.Kind.entries) for (level in SoundLevel.entries) {
            assertEquals(
                "$kind $level",
                android.app.Notification.CATEGORY_ALARM,
                FocusNotifications.buildBell(context, kind, level).category,
            )
        }
    }

    private fun channel(id: String): NotificationChannel =
        manager.getNotificationChannel(id).also { assertNotNull("$id should exist", it) }
}
