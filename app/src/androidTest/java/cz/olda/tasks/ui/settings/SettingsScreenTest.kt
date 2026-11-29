package cz.olda.tasks.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The one row Settings gains this phase: a line saying reminders are off, when they are.
 *
 * The screen is given the state rather than reading the system, so the test needs no way to turn
 * Android's own notification switch off — which, on Olda's phone, nothing programmatic can do.
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun screen(asked: Boolean, enabled: Boolean) {
        compose.setContent {
            AppTheme {
                SettingsContent(state = SettingsState(asked = asked, notificationsEnabled = enabled), onOpenSystemSettings = {})
            }
        }
    }

    private fun google(state: SettingsState) {
        compose.setContent { AppTheme { SettingsContent(state = state, onOpenSystemSettings = {}) } }
    }

    @Test
    fun theBlockedRowIsHiddenWhenNotificationsWork() {
        screen(asked = true, enabled = true)

        compose.onNodeWithTag("settings-reminders-blocked").assertDoesNotExist()
    }

    /** A fresh install must not explain a refusal it has not asked about yet. */
    @Test
    fun theBlockedRowIsHiddenBeforeTheQuestionHasBeenAsked() {
        screen(asked = false, enabled = false)

        compose.onNodeWithTag("settings-reminders-blocked").assertDoesNotExist()
    }

    @Test
    fun theBlockedRowShowsOnceAskedAndStillBlocked() {
        screen(asked = true, enabled = false)

        compose.onNodeWithTag("settings-reminders-blocked").assertIsDisplayed()
    }

    @Test
    fun theColourSectionIsStillThere() {
        screen(asked = true, enabled = true)

        compose.onNodeWithTag("screen-Settings").assertIsDisplayed()
        // Phase 1's colour picker, by the hex field it has always had.
        compose.onNodeWithTag("hex-field").assertIsDisplayed()
    }

    // Phase 4's Google section.

    @Test
    fun signedOutTheSectionOffersSignIn() {
        google(SettingsState())

        compose.onNodeWithTag("settings-google-sign-in").assertIsDisplayed()
        compose.onNodeWithTag("settings-google-sign-out").assertDoesNotExist()
        compose.onNodeWithTag("settings-google-account").assertDoesNotExist()
    }

    @Test
    fun signedInItNamesTheAccountAndOffersSignOut() {
        google(SettingsState(googleAccount = "oldrich@example.com"))

        compose.onNodeWithTag("settings-google-account").assertIsDisplayed()
        compose.onNodeWithTag("settings-google-sign-out").assertIsDisplayed()
        compose.onNodeWithTag("settings-google-sign-in").assertDoesNotExist()
    }

    /** Signed in without an address: Play services does not always say which account it was. */
    @Test
    fun signedInWithNoAddressStillSaysSoAndOffersSignOut() {
        google(SettingsState(consented = true))

        compose.onNodeWithTag("settings-google-account").assertIsDisplayed()
        compose.onNodeWithTag("settings-google-sign-out").assertIsDisplayed()
    }

    @Test
    fun itSaysWhenTheLastSyncWas() {
        google(SettingsState(consented = true, lastSyncedAt = 1_764_400_000_000))

        compose.onNodeWithTag("settings-google-last-run").assertIsDisplayed()
    }

    @Test
    fun itCountsHisTasksAndLists() {
        google(SettingsState(consented = true, taskCount = 31, listCount = 4))

        compose.onNodeWithTag("settings-google-counts").assertIsDisplayed()
    }

    @Test
    fun aFailedRunShowsALine() {
        google(SettingsState(consented = true, lastSyncError = "HTTP 503: Google is having a moment"))

        compose.onNodeWithTag("settings-google-error").assertIsDisplayed()
    }

    /** A run that failed and has since succeeded must stop explaining itself. */
    @Test
    fun aSuccessfulRunShowsNoErrorLine() {
        google(SettingsState(consented = true))

        compose.onNodeWithTag("settings-google-error").assertDoesNotExist()
    }

    /** Task 1's throwaway button, gone now that there is a real Google section. */
    @Test
    fun theTemporaryProveItButtonIsGone() {
        google(SettingsState())

        compose.onNodeWithTag("settings-check-google").assertDoesNotExist()
        compose.onNodeWithTag("settings-google-proof").assertDoesNotExist()
    }
}
