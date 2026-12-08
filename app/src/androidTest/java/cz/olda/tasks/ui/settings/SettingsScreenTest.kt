package cz.olda.tasks.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.components.SwipeAction
import cz.olda.tasks.ui.components.SwipeMapping
import cz.olda.tasks.ui.components.SwipeSide
import cz.olda.tasks.ui.components.withPick
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.PriorityColors
import cz.olda.tasks.ui.theme.toHex
import org.junit.Assert.assertEquals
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

    /**
     * The colour section used to be one picker wired to a local variable: pick a colour, leave the
     * screen, it was gone. `docs/design.md` says each priority's colour can be changed here, so
     * there is a row per priority and picking one reports it.
     */
    @Test
    fun thereIsARowPerPriority() {
        google(SettingsState())

        compose.onNodeWithTag("screen-Settings").assertIsDisplayed()
        // Scrolled to first: the sections above these - Google, backup, appearance, sounds - are
        // more than a screenful, so a row can be present and still below the fold. What this test
        // is about is that there are three of them and no fourth.
        (1..3).forEach {
            compose.onNodeWithTag("priority-colour-row-$it").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("priority-colour-row-4").assertDoesNotExist()
    }

    @Test
    fun eachRowShowsTheColourItHasNow() {
        google(SettingsState())

        // assertExists and not assertIsDisplayed: the Google section sits above these, so on a
        // short screen they begin below the fold, and where they sit is not what this is about.
        // A swatch is only drawn when its colour parses, so its presence is the behaviour — and
        // `TaskRowTest` is where the colour itself is checked, pixel by pixel.
        // useUnmergedTree: the row is clickable, so it merges its children's semantics and the
        // swatch is not a node of its own in the merged tree.
        (1..3).forEach {
            compose.onNodeWithTag("priority-swatch-$it", useUnmergedTree = true).assertExists()
        }
    }

    /** One picker at a time, or the screen would be three stacked pickers long. */
    @Test
    fun aPickerOpensOnlyForTheRowThatWasTapped() {
        google(SettingsState())
        compose.onNodeWithTag("priority-picker-1").assertDoesNotExist()

        compose.onNodeWithTag("priority-colour-row-1").performScrollTo().performClick()

        compose.onNodeWithTag("priority-picker-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("priority-picker-2").assertDoesNotExist()
    }

    @Test
    fun tappingTheSameRowAgainClosesIt() {
        google(SettingsState())

        // Scrolled to before each tap: a tap on a node that is off screen is a silent no-op, not
        // an error, so without this the test would pass by never having opened anything.
        compose.onNodeWithTag("priority-colour-row-2").performScrollTo().performClick()
        compose.onNodeWithTag("priority-picker-2").assertIsDisplayed()
        compose.onNodeWithTag("priority-colour-row-2").performScrollTo().performClick()

        compose.onNodeWithTag("priority-picker-2").assertDoesNotExist()
    }

    /**
     * The last colour row sits at the bottom of a screenful, so its picker opens below the fold:
     * the tap looked like it had done nothing at all. The picker brings itself into view instead.
     *
     * The swatches, not the picker: a picker whose top edge has crept onto the screen counts as
     * displayed while every colour in it is still out of reach.
     */
    @Test
    fun tappingARowBringsItsSwatchesIntoView() {
        google(SettingsState())

        compose.onNodeWithTag("priority-colour-row-3").performScrollTo().performClick()

        compose.onNodeWithTag("swatch-${ListPalette.first().light.toHex()}").assertIsDisplayed()
    }

    @Test
    fun pickingAColourReportsThePriorityAndTheHex() {
        var picked: Pair<Int, String>? = null
        compose.setContent {
            AppTheme {
                SettingsContent(
                    state = SettingsState(),
                    onOpenSystemSettings = {},
                    onPickPriorityColour = { priority, hex -> picked = priority to hex },
                )
            }
        }

        // Three scrolls' worth of screen sit above these rows, so row 3 has to be brought into
        // view before it can be tapped: `performScrollTo` scrolls the page, because the page is
        // the row's closest scrollable ancestor.
        compose.onNodeWithTag("priority-colour-row-3").performScrollTo().performClick()
        // Tapping the last row opens its picker just below the bottom of the screen, so the page
        // has to come down again. Scrolled to by the *picker*, not by the swatch: a swatch's
        // closest scrollable ancestor is the picker's own sideways-scrolling row of presets, and
        // `performScrollTo` only ever scrolls the closest one. Asked of Blue — the first preset,
        // already at the left-hand end — that scroll has nothing to do and the page stays put,
        // which is how this test spent a day tapping a point outside the window and reading the
        // silence as "expected 3 but was null".
        compose.onNodeWithTag("priority-picker-3").performScrollTo()
        // assertIsDisplayed, so that a tap aimed off the screen says so instead of being read as
        // a callback that declined to fire.
        compose.onNodeWithTag("swatch-${ListPalette.first().light.toHex()}")
            .assertIsDisplayed()
            .performClick()

        assertEquals(3, picked?.first)
        assertEquals(ListPalette.first().light.toHex(), picked?.second)
    }

    @Test
    fun theSectionShowsTheColoursItIsGiven() {
        google(SettingsState(priorityColors = PriorityColors.Default.with(1, "#123456")))

        compose.onNodeWithTag("priority-colour-row-1").performScrollTo().performClick()

        // Phase 1's picker shows the colour it was handed in its hex field.
        compose.onNodeWithTag("hex-field").performScrollTo().assertIsDisplayed()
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

    // The backup section.

    @Test
    fun thereIsABackUpRowAndARestoreRow() {
        google(SettingsState())

        compose.onNodeWithTag("settings-back-up").assertExists()
        compose.onNodeWithTag("settings-restore").assertExists()
    }

    /** Replacing everything on the phone is not something to do on one tap. */
    @Test
    fun theRestoreRowAsksBeforeReplacingAnything() {
        var asked = false
        compose.setContent {
            AppTheme {
                SettingsContent(
                    state = SettingsState(),
                    onOpenSystemSettings = {},
                    onRestore = { asked = true },
                )
            }
        }

        compose.onNodeWithTag("settings-restore").performClick()

        assertEquals("a tap must not start a restore on its own", false, asked)
        compose.onNodeWithTag("restore-confirm").assertExists()
    }

    @Test
    fun confirmingTheRestoreReportsTheChoice() {
        var asked = false
        compose.setContent {
            AppTheme {
                SettingsContent(
                    state = SettingsState(),
                    onOpenSystemSettings = {},
                    onRestore = { asked = true },
                )
            }
        }

        compose.onNodeWithTag("settings-restore").performClick()
        compose.onNodeWithTag("restore-confirm").performClick()

        assertEquals(true, asked)
    }

    @Test
    fun dismissingTheConfirmationChangesNothing() {
        var asked = false
        compose.setContent {
            AppTheme {
                SettingsContent(
                    state = SettingsState(),
                    onOpenSystemSettings = {},
                    onRestore = { asked = true },
                )
            }
        }

        compose.onNodeWithTag("settings-restore").performClick()
        compose.onNodeWithTag("restore-dismiss").performClick()

        assertEquals(false, asked)
        compose.onNodeWithTag("restore-confirm").assertDoesNotExist()
    }

    @Test
    fun whatTheLastBackupSaidIsShown() {
        google(SettingsState(backupMessage = "Backed up, 102 kB"))

        compose.onNodeWithTag("settings-backup-message").assertExists()
    }

    @Test
    fun nothingIsShownBeforeAnyBackupHasBeenTaken() {
        google(SettingsState())

        compose.onNodeWithTag("settings-backup-message").assertDoesNotExist()
    }

    /** Task 1's throwaway button, gone now that there is a real Google section. */
    @Test
    fun theTemporaryProveItButtonIsGone() {
        google(SettingsState())

        compose.onNodeWithTag("settings-check-google").assertDoesNotExist()
        compose.onNodeWithTag("settings-google-proof").assertDoesNotExist()
    }

    /** Both sides, each saying what it holds now, so he never has to flick a row to find out. */
    @Test
    fun theGestureRowsShowTheCurrentMapping() {
        google(SettingsState(swipeMapping = SwipeMapping(right = SwipeAction.Delete, left = SwipeAction.None)))

        compose.onNodeWithTag("gesture-row-Right").performScrollTo()
            .assertTextContains("Delete", substring = true, ignoreCase = true)
        compose.onNodeWithTag("gesture-row-Left").performScrollTo()
            .assertTextContains("Nothing", substring = true, ignoreCase = true)
    }

    @Test
    fun pickingAnActionReportsTheSideAndTheAction() {
        var picked: Pair<SwipeSide, SwipeAction>? = null
        compose.setContent {
            AppTheme {
                SettingsContent(
                    state = SettingsState(),
                    onOpenSystemSettings = {},
                    onPickSwipeAction = { side, action -> picked = side to action },
                )
            }
        }

        compose.onNodeWithTag("gesture-row-Right").performScrollTo().performClick()
        compose.onNodeWithTag("gesture-pick-Right-delete").performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(SwipeSide.Right to SwipeAction.Delete, picked)
    }

    /** One picker at a time, the way the colour rows do it. */
    @Test
    fun aGesturePickerOpensOnlyForTheRowThatWasTapped() {
        google(SettingsState())

        compose.onNodeWithTag("gesture-row-Right").performScrollTo().performClick()

        compose.onNodeWithTag("gesture-picker-Right").assertExists()
        compose.onNodeWithTag("gesture-picker-Left").assertDoesNotExist()
    }

    /**
     * Picking the action the other side already holds swaps them. The screen is stateless, so what
     * it has to get right is reporting the pick; the swap itself is `withPick`'s, and shown here
     * through the state it is handed back.
     */
    @Test
    fun theRowsShowASwapOnceItHasBeenWritten() {
        google(
            SettingsState(
                swipeMapping = SwipeMapping.Default.withPick(SwipeSide.Right, SwipeAction.Reschedule),
            ),
        )

        compose.onNodeWithTag("gesture-row-Right").performScrollTo()
            .assertTextContains("Reschedule", substring = true, ignoreCase = true)
        compose.onNodeWithTag("gesture-row-Left").performScrollTo()
            .assertTextContains("Done", substring = true, ignoreCase = true)
    }

    /**
     * The way into Statistics. A labelled row, because a screen nobody can find is a screen that
     * does not exist — which is what happened to Settings itself for a month.
     */
    @Test
    fun aLabelledRowOpensStatistics() {
        var opened = 0
        compose.setContent {
            AppTheme {
                SettingsContent(
                    state = SettingsState(),
                    onOpenSystemSettings = {},
                    onOpenStats = { opened++ },
                )
            }
        }

        compose.onNodeWithTag("open-stats").performScrollTo()
            .assertTextContains("Statistics", substring = true)
        compose.onNodeWithTag("open-stats").performClick()

        assertEquals(1, opened)
    }
}
