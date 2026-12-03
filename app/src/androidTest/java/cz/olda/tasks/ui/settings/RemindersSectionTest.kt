package cz.olda.tasks.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.sound.SoundCue
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The button that exists so a tone can be heard before a notification channel is deleted.
 *
 * A channel's sound cannot be changed once the channel exists, so giving reminders this app's own
 * tone means a new channel and deleting the old one - which throws away anything set on it by
 * hand, and cannot be undone. This button is how the tone gets approved first.
 */
class RemindersSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private val played = mutableListOf<Cue>()
    private val recorder = object : SoundCue {
        override fun play(cue: Cue) {
            played += cue
        }
    }

    private fun show(blocked: Boolean = false) {
        rule.setContent {
            AppTheme {
                CompositionLocalProvider(LocalSoundCue provides recorder) {
                    RemindersSection(blocked = blocked, onOpenSystemSettings = {})
                }
            }
        }
    }

    @Test fun playAsksThePlayerForTheReminderCue() {
        show()
        rule.onNodeWithTag("reminder-play").performClick()
        rule.runOnIdle { assertEquals(listOf(Cue.Reminder), played.toList()) }
    }

    /** It is the one thing in Settings that must not get quieter for having a section. */
    @Test fun theBlockedWarningStillShowsInTheNewSection() {
        show(blocked = true)
        rule.onNodeWithTag("settings-reminders-blocked").assertIsDisplayed()
    }

    @Test fun nothingWarnsWhileRemindersAreAllowed() {
        show(blocked = false)
        rule.onNodeWithTag("settings-reminders-blocked").assertDoesNotExist()
    }
}
