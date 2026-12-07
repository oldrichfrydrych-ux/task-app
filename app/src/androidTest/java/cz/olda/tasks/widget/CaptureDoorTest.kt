package cz.olda.tasks.widget

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The doors into the quick-add sheet, driven the way a widget, a share or a tile drives them: by
 * handing `MainActivity` an intent and seeing what the sheet does.
 *
 * `createEmptyComposeRule` rather than `createAndroidComposeRule`, because the activity has to be
 * started *with an intent* rather than by the rule - which is the whole thing under test here.
 */
@RunWith(AndroidJUnit4::class)
class CaptureDoorTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun closeTheApp() {
        scenario?.close()
    }

    private fun open(intent: Intent) {
        scenario = ActivityScenario.launch(intent)
        rule.waitUntilTheSheetIs(open = true)
    }

    /** The close button, not Back: on this phone Back is eaten by the soft keyboard first. */
    private fun closeTheSheet() {
        rule.onNodeWithTag("quick-add-close").performClick()
        rule.waitUntilTheSheetIs(open = false)
    }

    @Test
    fun theQuickAddIntentOpensTheSheetWithTheFieldFocused() {
        open(quickAddIntent(context))

        rule.onNodeWithTag("quick-add-field").assertIsDisplayed().assertIsFocused()
    }

    @Test
    fun aSeededTitleAndNoteArriveInTheSheet() {
        open(quickAddIntent(context, title = "Zavolat na úřad", note = "https://example.com/x"))

        rule.onNodeWithTag("quick-add-field").assertTextContains("Zavolat na úřad")
        rule.onNodeWithTag("quick-add-note").assertTextContains("https://example.com/x")
    }

    /**
     * The draft survives a dismissal on purpose, so a door must not be the thing that destroys it.
     * The incoming title goes under the note instead, where he can see it and move it.
     */
    @Test
    fun aDoorNeverOverwritesWhatIsAlreadyTyped() {
        open(quickAddIntent(context))
        rule.onNodeWithTag("quick-add-field").performTextInput("Koupit mléko")
        closeTheSheet()

        // singleTop, so this reaches the running activity's onNewIntent and the draft is still
        // the one typed above - a second ActivityScenario would get a fresh ViewModel.
        context.startActivity(quickAddIntent(context, title = "Nový"))
        rule.waitUntilTheSheetIs(open = true)

        rule.onNodeWithTag("quick-add-field").assertTextContains("Koupit mléko")
        rule.onNodeWithTag("quick-add-note").assertTextContains("Nový", substring = true)
    }

    @Test
    fun theExtraIsConsumedSoARecreateDoesNotReopenTheSheet() {
        open(quickAddIntent(context))
        closeTheSheet()

        scenario!!.recreate()
        rule.waitForIdle()

        assertTrue(
            "a redelivered intent must not open the sheet again",
            rule.onAllNodesWithTag("quick-add-field").fetchSemanticsNodes().isEmpty(),
        )
    }

    /** A tab name this build does not know is null, never an exception. */
    @Test
    fun anUnknownTabNameLandsOnTodayRatherThanThrowing() {
        scenario = ActivityScenario.launch(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_TAB, "Nonsense"),
        )
        rule.waitForIdle()

        rule.onNodeWithTag("screen-Today").assertIsDisplayed()
    }

    /** The intent Chrome and Gmail actually send: a page title as the subject, the selection as the text. */
    private fun shareIntent(subject: String?, text: String?): Intent =
        Intent(Intent.ACTION_SEND)
            .setClass(context, MainActivity::class.java)
            .setType("text/plain")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply {
                if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            }

    /** Task 2's rule, through the real share sheet's intent: the text wins the title. */
    @Test
    fun aSharedSentenceArrivesAsTheTitle() {
        open(shareIntent(subject = "Jak jsem přestal", text = "Dva roky bez cukru"))

        rule.onNodeWithTag("quick-add-field").assertTextContains("Dva roky bez cukru")
        rule.onNodeWithTag("quick-add-note").assertTextContains("Jak jsem přestal")
    }

    /**
     * An app can share plain text that holds nothing: the sheet still opens, with an empty line
     * waiting, rather than a task called "null" or no response at all to a tap he just made.
     */
    @Test
    fun aShareWithNothingUsableOpensAnEmptySheet() {
        open(shareIntent(subject = null, text = "   "))

        val typed = rule.onNodeWithTag("quick-add-field").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        assertEquals("", typed)
    }

    /**
     * The share path's own consumption. An empty share opens the sheet, so a share whose text has
     * been taken off must be told apart from one that never had any - or every rotation after a
     * share would put the sheet back up.
     */
    @Test
    fun aConsumedShareDoesNotReopenTheSheetOnARecreate() {
        open(shareIntent(subject = "Jak jsem přestal", text = "Dva roky bez cukru"))
        closeTheSheet()

        scenario!!.recreate()
        rule.waitForIdle()

        assertTrue(
            "a redelivered share must not open the sheet again",
            rule.onAllNodesWithTag("quick-add-field").fetchSemanticsNodes().isEmpty(),
        )
    }
}

/**
 * Waits for the sheet to arrive or leave.
 *
 * The sheet's own rise is Material's animation, and the activity has to start first, so every
 * case here needs a condition rather than an idle check - `waitForIdle` returns while the window
 * is still being handed over.
 */
private fun androidx.compose.ui.test.junit4.ComposeTestRule.waitUntilTheSheetIs(open: Boolean) {
    waitUntil(5_000) {
        onAllNodesWithTag("quick-add-field").fetchSemanticsNodes().isNotEmpty() == open
    }
}
