package cz.olda.tasks.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test

/**
 * Reminders in Settings: the warning that Android is swallowing them, and nothing else.
 *
 * This section briefly held a button that played the reminder tone, so it could be heard before
 * the channel carrying it was created - a channel's sound cannot be changed afterwards. The
 * channel exists now, so the tone is Android's to play and the button has gone;
 * `NotificationChannelTest` is what guards the sound from here.
 */
class RemindersSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(blocked: Boolean) {
        rule.setContent {
            AppTheme { RemindersSection(blocked = blocked, onOpenSystemSettings = {}) }
        }
    }

    /** It is the one thing in Settings that must not get quieter for having a section. */
    @Test fun theBlockedWarningShowsInTheSection() {
        show(blocked = true)
        rule.onNodeWithTag("settings-reminders-blocked").assertIsDisplayed()
    }

    @Test fun nothingWarnsWhileRemindersAreAllowed() {
        show(blocked = false)
        rule.onNodeWithTag("settings-reminders-blocked").assertDoesNotExist()
    }

    /**
     * Not even the heading. Once the Play button went, the section had nothing of its own left, so
     * in the ordinary case - reminders allowed - it was a title with a gap under it. A section
     * that has nothing to say does not announce itself.
     */
    @Test fun theSectionIsNotThereAtAllWhileRemindersAreAllowed() {
        show(blocked = false)
        rule.onNodeWithTag("settings-reminders").assertDoesNotExist()
    }

    @Test fun theSectionIsThereWhenItHasTheWarningToShow() {
        show(blocked = true)
        rule.onNodeWithTag("settings-reminders").assertExists()
    }
}
