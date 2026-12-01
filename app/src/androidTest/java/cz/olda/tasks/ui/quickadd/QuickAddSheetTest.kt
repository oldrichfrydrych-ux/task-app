package cz.olda.tasks.ui.quickadd

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import androidx.test.espresso.Espresso
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate

class QuickAddSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var tasks: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var tags: TagRepository
    private var work = 0L
    private var inbox = 0L
    private var dismissed = false
    private lateinit var viewModel: QuickAddViewModel
    private var open by mutableStateOf(true)

    /** The sheet test asserts against real "today", so it keeps the system clock. */
    private val clock: Clock = Clock.systemDefaultZone()

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        tasks = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        tags = TagRepository(db.tagDao())
        work = lists.createList("Work", "#E85A4F")
        inbox = lists.inboxId()
    }

    @After fun close() {
        rule.mainClock.autoAdvance = true
        db.close()
    }

    // A test for "the content is full size at once with animations off" was written here and
    // deleted. A scale IS visible to the test tree - node bounds are reported through the
    // layer's matrix, unlike an alpha - so it looked writable. What defeats it is the
    // fixture: the sheet cannot be reached before awaitLoaded(), and awaitLoaded() runs the
    // clock until the composition is idle, so the entrance has finished before any assertion
    // can see it. Making the entrance animate unconditionally did not make the test fail.

    /** Shows the sheet and waits for the lists to load, so later assertions see real data. */
    private fun show() {
        viewModel = QuickAddViewModel(tasks, lists, tags, clock)
        rule.setContent {
            AppTheme {
                if (open) QuickAddSheet(onDismiss = { dismissed = true; open = false }, viewModel = viewModel)
            }
        }
        awaitLoaded()
    }

    /**
     * Waits for the lists to arrive, so later assertions see real data.
     *
     * Asks the view model rather than the screen. This watched the list chip for the word
     * "Inbox" until the chips learned to show provenance, which worked while an unmentioned
     * list still displayed the name of the list it fell back to. An unsaid list chip now reads
     * "+ List" both before and after the lists load, so the screen no longer tells loaded from
     * loading.
     */
    private fun awaitLoaded() = rule.waitUntil(timeoutMillis = 30_000) {
        viewModel.state.value.lists.isNotEmpty()
    }

    /** Waits for the list chip to read [list] - for when a list really has been chosen. */
    private fun awaitListChip(list: String) = rule.waitUntil(timeoutMillis = 30_000) {
        rule.onAllNodes(hasTestTag("chip-list") and hasText(list, substring = true))
            .fetchSemanticsNodes().isNotEmpty()
    }

    private fun allTasks() = runBlocking {
        lists.observeLists().first().flatMap { tasks.observeInList(it.id).first() }.map { it.task }
    }

    private fun waitForTag(tag: String) = rule.waitUntil(timeoutMillis = 30_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitGone(tag: String) = rule.waitUntil(timeoutMillis = 30_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()
    }

    /** A day of the month that is not today, so the pick is a real change. */
    private fun dayToPick(): Int = if (LocalDate.now().dayOfMonth == 20) 10 else 20

    /** The day cell reads like "Friday, 20 November 2026"; match the day as a whole number, not the year. */
    private fun dayCell(day: Int) = SemanticsMatcher("day cell $day") { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.split(Regex("[^0-9]+")).contains(day.toString()) } == true
    } and hasClickAction()

    /** Picks [dayToPick] in the month the picker opens on, and returns that date. */
    private fun pickADay(): LocalDate {
        val day = dayToPick()
        rule.onNodeWithTag("chip-date").performClick()
        waitForTag("quick-add-date-save")
        rule.onNode(dayCell(day)).performClick()
        rule.onNodeWithTag("quick-add-date-save").performClick()
        waitGone("quick-add-date-save")
        return LocalDate.now().withDayOfMonth(day)
    }

    /** performTextInput sets the field directly, so it does not go through his own keyboard. */
    private fun type(text: String) = rule.onNodeWithTag("quick-add-field").performTextInput(text)

    private fun fieldText() =
        rule.onNodeWithTag("quick-add-field").fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun assertChipsAtDefaults() {
        rule.onNodeWithTag("chip-date").assertTextContains("+ Date")
        rule.onNodeWithTag("chip-list").assertTextContains("+ List")
        rule.onNodeWithTag("chip-priority").assertTextContains("+ Priority")
    }

    private fun pickWorkAndPriorityOne() {
        rule.onNodeWithTag("chip-list").performClick()
        waitForTag("quick-add-list-option-$work")
        rule.onNodeWithTag("quick-add-list-option-$work").performClick()
        waitGone("quick-add-list-option-$work")
        rule.onNodeWithTag("chip-priority").performClick()
        waitForTag("quick-add-priority-option-1")
        rule.onNodeWithTag("quick-add-priority-option-1").performClick()
        waitGone("quick-add-priority-option-1")
    }

    /** [list] is a list chip text to wait for, when the draft comes back with a list chosen. */
    private fun reopen(list: String? = null) {
        // The closed sheet must be gone first, or the load check and the field read see the old one.
        waitGone("quick-add-field")
        rule.runOnUiThread { open = true }
        awaitLoaded()
        if (list != null) awaitListChip(list)
    }

    /**
     * The field has focus as soon as the sheet is there, which is what brings the keyboard up
     * with the sheet instead of after it.
     *
     * A **guard**, not a proof: see the note above about why the entrance itself cannot be
     * observed from here. It is written down because Task 5 moves this field into its own
     * composable, and a focus request dropped in that move would be invisible otherwise.
     */
    @Test fun theFieldHasFocusAsSoonAsTheSheetIsThere() {
        show()
        rule.onNodeWithTag("quick-add-field").assertIsFocused()
    }

    /**
     * The sheet is measured around the keyboard before the keyboard is there. Given a height
     * remembered from a previous opening, the field sits that far clear of the bottom from the
     * first frame, so Material settles the sheet at the height it will keep and the keyboard has
     * nothing left to push.
     *
     * This is the one part of "settles once" a machine can see: the height, not the animation.
     * The note above says why the entrance itself cannot be observed from here.
     *
     * The figure reserved is seven tenths of the screen, which no keyboard is — his is a little
     * over four tenths. That matters: the soft keyboard *does* come up during these tests, so a
     * realistic figure is satisfied by `imePadding()` alone and the test passes whether or not the
     * sheet reserves anything. It did exactly that at 200.dp, and again at 400.dp.
     */
    @Test fun theSheetReservesTheKeyboardsHeightBeforeItIsThere() {
        viewModel = QuickAddViewModel(tasks, lists, tags, clock)
        val screenHeight = with(rule.density) {
            ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.heightPixels.toDp()
        }
        val reserved = screenHeight * 0.7f
        val keyboard = KeyboardReserve().apply { sawKeyboard(reserved) }
        rule.setContent {
            AppTheme { QuickAddSheet(onDismiss = {}, keyboard = keyboard, viewModel = viewModel) }
        }
        awaitLoaded()
        // The sheet is in its own window, so there are two roots; the sheet's is the one with
        // height, and its bottom is the bottom of the screen.
        val screenBottom = rule.onAllNodes(isRoot()).fetchSemanticsNodes().maxOf { it.boundsInRoot.bottom }
        val fieldBottom = rule.onNodeWithTag("quick-add-field").fetchSemanticsNode().boundsInRoot.bottom
        val clearance = with(rule.density) { (screenBottom - fieldBottom).toDp() }
        assertTrue(
            "the field sits $clearance clear of the bottom, which does not reserve the remembered $reserved",
            clearance >= reserved,
        )
    }

    /** Nothing has been said yet, so every chip is dashed rather than claiming a value. */
    @Test fun chipsStartDashedBecauseNothingHasBeenSaid() {
        show()
        rule.onNodeWithTag("chip-date").assertTextContains("+ Date")
        rule.onNodeWithTag("chip-list").assertTextContains("+ List")
        rule.onNodeWithTag("chip-priority").assertTextContains("+ Priority")
    }

    @Test fun pickingADateShowsItOnTheChip() {
        show()
        val day = pickADay()
        // The chip names the day, not the dashed invitation.
        rule.onNodeWithTag("chip-date").assertTextContains(
            day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
            substring = true,
        )
        rule.onAllNodes(hasTestTag("chip-date") and hasText("+ Date")).assertCountEquals(0)
    }

    @Test fun pickingAListShowsItsNameOnTheChip() {
        show()
        rule.onNodeWithTag("chip-list").performClick()
        waitForTag("quick-add-list-option-$work")
        rule.onNodeWithTag("quick-add-list-option-$work").performClick()
        waitGone("quick-add-list-option-$work")
        rule.onNodeWithTag("chip-list").assertTextContains("Work")
    }

    @Test fun pickingAPriorityShowsItOnTheChip() {
        show()
        rule.onNodeWithTag("chip-priority").performClick()
        waitForTag("quick-add-priority-option-1")
        rule.onNodeWithTag("quick-add-priority-option-1").performClick()
        waitGone("quick-add-priority-option-1")
        rule.onNodeWithTag("chip-priority").assertTextContains("High", substring = true)
    }

    @Test fun savingWritesTheTaskWithItsChips() {
        show()
        rule.onNodeWithTag("quick-add-field").performTextInput("  Pay rent  ")
        rule.onNodeWithTag("chip-list").performClick()
        waitForTag("quick-add-list-option-$work")
        rule.onNodeWithTag("quick-add-list-option-$work").performClick()
        waitGone("quick-add-list-option-$work")
        val day = pickADay()
        rule.onNodeWithTag("chip-priority").performClick()
        waitForTag("quick-add-priority-option-2")
        rule.onNodeWithTag("quick-add-priority-option-2").performClick()
        waitGone("quick-add-priority-option-2")

        rule.onNodeWithTag("quick-add-save").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { allTasks().isNotEmpty() }

        val saved = allTasks().single()
        assertEquals("Pay rent", saved.title)
        assertEquals(work, saved.listId)
        assertEquals(day.toEpochDay(), saved.dueDate)
        assertNull(saved.dueMinute)
        assertEquals(2, saved.priority)
    }

    @Test fun savingWithoutTouchingTheChipsUsesTheDefaults() {
        show()
        rule.onNodeWithTag("quick-add-field").performTextInput("Call dentist")
        rule.onNodeWithTag("quick-add-save").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { allTasks().isNotEmpty() }

        val saved = allTasks().single()
        assertEquals(inbox, saved.listId)
        assertNull(saved.dueDate)
        assertEquals(4, saved.priority)
    }

    @Test fun blankTitleCannotBeSaved() {
        show()
        rule.onNodeWithTag("quick-add-save").assertIsNotEnabled()
        rule.onNodeWithTag("quick-add-field").performTextInput("   ")
        rule.onNodeWithTag("quick-add-save").assertIsNotEnabled()
        // Press Done on the blank field and let the save settle, so "no task" is a result, not a default.
        rule.onNodeWithTag("quick-add-field").performImeAction()
        rule.waitForIdle()
        assertTrue(allTasks().isEmpty())
        assertFalse(dismissed)
        // Control: the button does come on once there is a title.
        rule.onNodeWithTag("quick-add-field").performTextInput("x")
        rule.onNodeWithTag("quick-add-save").assertIsEnabled()
    }

    @Test fun savingClosesTheSheet() {
        show()
        assertFalse(dismissed)
        rule.onNodeWithTag("quick-add-field").performTextInput("Water the plants")
        rule.onNodeWithTag("quick-add-save").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { dismissed }
        assertEquals(1, allTasks().size)
    }

    @Test fun twoSavesAtOnceWriteOneTask() {
        val vm = QuickAddViewModel(tasks, lists, tags, clock)
        vm.setInput("Once only")
        val results = runBlocking { listOf(async { vm.save() }, async { vm.save() }).awaitAll() }
        assertEquals("exactly one save should have written", 1, results.count { it != null })
        assertEquals(1, allTasks().size)
    }

    /** The shell has to know what was written to show where it went. */
    @Test fun saveReportsTheTaskItWrote() {
        val vm = QuickAddViewModel(tasks, lists, tags, clock)
        vm.setInput("  Zavolat na urad  ")
        vm.setList(work)
        val day = LocalDate.now().plusDays(2)
        vm.setDate(day)
        val saved = runBlocking { vm.save() }
        assertEquals(SavedTask("Zavolat na urad", day, toInbox = false), saved)
    }

    @Test fun saveReportsInboxWhenThatIsWhereItWent() {
        val vm = QuickAddViewModel(tasks, lists, tags, clock)
        vm.setInput("Bez data")
        val saved = runBlocking { vm.save() }
        assertEquals(SavedTask("Bez data", null, toInbox = true), saved)
    }

    @Test fun saveReportsNothingWhenItWroteNothing() {
        val vm = QuickAddViewModel(tasks, lists, tags, clock)
        assertNull(runBlocking { vm.save() })
    }

    @Test fun theDraftIsReadFromSavedState() {
        val day = LocalDate.now().plusDays(3)
        val vm = QuickAddViewModel(
            tasks,
            lists,
            tags,
            clock,
            SavedStateHandle(
                mapOf(
                    QuickAddViewModel.INPUT to "Restored",
                    QuickAddViewModel.DATE to day.toEpochDay(),
                    QuickAddViewModel.LIST to work,
                    QuickAddViewModel.PRIORITY to 2,
                ),
            ),
        )
        assertEquals("Restored", vm.draftInput)
        val state = runBlocking { vm.state.first { it.lists.isNotEmpty() } }
        assertEquals("Restored", state.title)
        assertEquals(day, state.dueDate)
        assertEquals(work, state.listId)
        assertEquals(2, state.priority)
        assertTrue(state.canSave)
    }

    @Test fun aSavedTaskDoesNotComeBackInTheNextQuickAdd() {
        show()
        rule.onNodeWithTag("quick-add-field").performTextInput("Pay rent")
        pickWorkAndPriorityOne()
        pickADay()
        rule.onNodeWithTag("quick-add-save").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { dismissed }
        // Control: the draft really was filled in, and really was saved.
        assertEquals("Pay rent", allTasks().single().title)

        reopen()
        assertEquals("", fieldText())
        assertChipsAtDefaults()
    }

    @Test fun aDismissedDraftComesBackInTheNextQuickAdd() {
        show()
        rule.onNodeWithTag("quick-add-field").performTextInput("Never mind")
        pickWorkAndPriorityOne()
        rule.onNodeWithTag("chip-list").assertTextContains("Work")
        // The first Back hides the keyboard, the second closes the sheet.
        Espresso.pressBack()
        Espresso.pressBack()
        rule.waitUntil(timeoutMillis = 30_000) { dismissed }
        assertTrue(allTasks().isEmpty())

        reopen(list = "Work")
        assertEquals("Never mind", fieldText())
        rule.onNodeWithTag("chip-list").assertTextContains("Work")
        rule.onNodeWithTag("chip-priority").assert(!hasText("None", substring = true))
    }

    // ---- Phase 2: the chips the parser fills in ----

    /** Typing a time shows it; "ve 3" is three in the afternoon. */
    @Test fun theTimeChipShowsAParsedTime() {
        show()
        type("zitra ve 3 zavolat")
        rule.onNodeWithTag("chip-time").assertTextContains("15:00")
    }

    @Test fun theTimeChipOpensThePickerAndPinsWhatYouChoose() {
        show()
        type("zitra ve 3 zavolat")
        rule.onNodeWithTag("chip-time").performClick()
        waitForTag("quick-add-time-save")
        rule.onNodeWithTag("quick-add-time-save").performClick()
        waitGone("quick-add-time-save")
        // Typing on does not undo the pick: the chip keeps the time the picker confirmed.
        type(" Petrovi")
        rule.onNodeWithTag("chip-time").assertTextContains("15:00")
    }

    /**
     * Since Phase 3 the chip is always there, because it is how a repeat is **set**. Phase 2's
     * version of this test asserted the opposite, when there was no picker behind it.
     */
    @Test fun theRepeatChipIsAlwaysThereSoARepeatCanBeSet() {
        show()
        type("zavolat")
        waitForTag("chip-repeat")
        rule.onNodeWithTag("chip-repeat").assertTextContains("+ Repeat")
    }

    /** His own spelling, not the stored rule: the chip echoes what he typed. */
    @Test fun theRepeatChipEchoesWhatWasTyped() {
        show()
        type("kazdy den cvicit")
        waitForTag("chip-repeat")
        rule.onNodeWithTag("chip-repeat").assertTextContains("kazdy den", substring = true)
    }

    @Test fun tappingTheRepeatChipOpensThePicker() {
        show()
        type("cvicit")
        waitForTag("chip-repeat")

        rule.onNodeWithTag("chip-repeat").performClick()

        waitForTag("repeat-picker")
    }

    @Test fun pickingARepeatInTheSheetSavesItWithTheTask() {
        show()
        type("cvicit")
        waitForTag("chip-repeat")
        rule.onNodeWithTag("chip-repeat").performClick()
        waitForTag("repeat-picker")

        rule.onNodeWithTag("repeat-option-FREQ=DAILY").performClick()
        rule.onNodeWithTag("quick-add-save").performClick()

        rule.waitUntil(timeoutMillis = 30_000) { allTasks().isNotEmpty() }
        assertEquals("FREQ=DAILY", allTasks().single().recurrence)
    }

    /**
     * The wart from Phase 2, named in a test: clearing the repeat used to take the chip with it,
     * leaving nothing on screen to bring it back.
     */
    @Test fun clearingTheRepeatLeavesTheChipThereToTapAgain() {
        show()
        type("kazdy den cvicit")
        waitForTag("chip-repeat")
        rule.onNodeWithTag("chip-repeat").performClick()
        waitForTag("repeat-picker")
        rule.onNodeWithTag("repeat-option-none").performClick()

        waitForTag("chip-repeat")
        rule.onNodeWithTag("chip-repeat").performClick()

        waitForTag("repeat-picker")
    }

    /** Always there, for the same reason the repeat chip is: it is how a length is set. */
    @Test fun theLengthChipIsThereBeforeAnyLengthIsTyped() {
        show()
        type("zavolat")
        waitForTag("chip-length")
        rule.onNodeWithTag("chip-length").assertTextContains("+ Length")
    }

    @Test fun typingALengthShowsItOnTheChip() {
        show()
        type("psat na hodinu a pul")
        waitForTag("chip-length")
        rule.waitUntil(timeoutMillis = 30_000) {
            rule.onAllNodes(hasTestTag("chip-length") and hasText("1 h 30", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun tappingTheChipOpensThePicker() {
        show()
        type("psat")
        waitForTag("chip-length")

        rule.onNodeWithTag("chip-length").performClick()

        waitForTag("length-picker")
    }

    @Test fun pickingALengthShowsItOnTheChip() {
        show()
        type("psat")
        waitForTag("chip-length")
        rule.onNodeWithTag("chip-length").performClick()
        waitForTag("length-picker")

        rule.onNodeWithTag("length-45").performClick()

        rule.waitUntil(timeoutMillis = 30_000) {
            rule.onAllNodes(hasTestTag("chip-length") and hasText("45 min", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The wart the repeat chip already taught us: clearing must not take the chip with it. */
    @Test fun clearingTheLengthLeavesTheChipThereToSetItAgain() {
        show()
        type("psat na 45 minut")
        waitForTag("chip-length")
        rule.onNodeWithTag("chip-length").performClick()
        waitForTag("length-picker")
        rule.onNodeWithTag("length-none").performClick()

        waitForTag("chip-length")
        rule.onNodeWithTag("chip-length").performClick()

        waitForTag("length-picker")
    }

    @Test fun aSavedTaskCarriesItsLength() {
        show()
        type("psat na 45 minut")
        waitForTag("chip-length")

        rule.onNodeWithTag("quick-add-save").performClick()

        rule.waitUntil(timeoutMillis = 30_000) { allTasks().isNotEmpty() }
        assertEquals(45, allTasks().single().durationMinutes)
    }

    /** A pinned length belongs to the line it was set on, not to the next one. */
    @Test fun theLengthDoesNotComeBackInTheNextQuickAdd() {
        show()
        type("psat")
        waitForTag("chip-length")
        rule.onNodeWithTag("chip-length").performClick()
        waitForTag("length-picker")
        rule.onNodeWithTag("length-45").performClick()
        rule.onNodeWithTag("quick-add-save").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { dismissed }
        // Control: the length really was pinned and really was saved.
        assertEquals(45, allTasks().single().durationMinutes)

        reopen()
        type("zavolat")

        rule.waitUntil(timeoutMillis = 30_000) {
            rule.onAllNodes(hasTestTag("chip-length") and hasText("+ Length", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("quick-add-save").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { allTasks().size == 2 }
        assertNull(allTasks().single { it.title == "zavolat" }.durationMinutes)
    }

    @Test fun aTagChipAppearsPerTag() {
        show()
        type("zavolat @telefon @rychle")
        waitForTag("chip-tag-telefon")
        waitForTag("chip-tag-rychle")
        rule.onNodeWithTag("chip-tag-telefon").assertTextContains("@telefon")
    }

    /**
     * Which chips are filled and which are dashed, which is the whole point of the row: a
     * value Olda said and a value that is merely a default must not look alike.
     *
     * The look itself is invisible to a test, so each chip carries its provenance as a node of
     * its own - `chip-date-said` or `chip-date-unsaid`. Asserting on those is asserting on the
     * decision rather than on the paint.
     */
    @Test fun aSentenceThatSaysNothingLeavesEveryChipDashed() {
        show()
        type("zavolat na urad")
        listOf("date", "time", "list", "priority", "repeat", "length").forEach {
            rule.onNodeWithTag("chip-$it-unsaid", useUnmergedTree = true).assertExists()
        }
    }

    @Test fun whatTheParserFoundIsFilled() {
        show()
        type("zitra ve 3 zavolat #Work")
        waitForTag("chip-date-said")
        listOf("date", "time", "list").forEach {
            rule.onNodeWithTag("chip-$it-said", useUnmergedTree = true).assertExists()
        }
        // Nothing in that line mentioned a priority, so it stays an invitation.
        rule.onNodeWithTag("chip-priority-unsaid", useUnmergedTree = true).assertExists()
    }

    /**
     * The order is fixed and does not follow which values are filled. A row that reshuffled as
     * the parser caught up would move a chip out from under his thumb mid-tap.
     */
    @Test fun theChipsKeepTheirOrderWhileHeTypes() {
        show()
        val before = chipTagsInOrder()
        assertEquals(6, before.size)
        type("zitra ve 3 zavolat #Work")
        waitForTag("chip-date-said")
        assertEquals(before, chipTagsInOrder())
    }

    /**
     * The chips in the order they are laid out, by their base tags only: the `-said` and
     * `-unsaid` nodes are deliberately left out, because those change as he types and this is
     * a test about order rather than about provenance.
     */
    private fun chipTagsInOrder(): List<String> = rule
        .onAllNodes(
            SemanticsMatcher("is a chip") { node ->
                val tag = node.config.getOrNull(SemanticsProperties.TestTag)
                tag != null && tag.startsWith("chip-") &&
                    !tag.endsWith("-said") && !tag.endsWith("-unsaid")
            },
            useUnmergedTree = true,
        )
        .fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    /**
     * Review Focus 3: a note survives a dismissal exactly as the title does.
     *
     * The draft rule is one rule for the whole sheet - dismissing keeps what was typed and
     * only a successful save clears it - so a note that lived outside saved state would need
     * a second rule of its own.
     */
    @Test fun aDismissedNoteComesBack() {
        show()
        rule.onNodeWithTag("quick-add-note").performTextInput("the number is on the fridge")
        rule.onNodeWithTag("quick-add-close").performClick()
        reopen()
        rule.onNodeWithTag("quick-add-note").assertTextContains("the number is on the fridge")
    }

    /**
     * Review Focus 1: closing is not cancelling. Zavrit is the same door as the scrim and the
     * swipe - it puts the sheet away and keeps the draft - and it writes nothing.
     */
    @Test fun closingKeepsTheDraftAndSavesNothing() {
        show()
        type("Call the office")
        rule.onNodeWithTag("quick-add-close").performClick()
        rule.waitUntil(timeoutMillis = 30_000) { dismissed }
        assertTrue("closing wrote a task", allTasks().isEmpty())
        assertEquals("Call the office", viewModel.draftInput)
    }

    /** The note is not a command line: a hash in it is a word, not a list. */
    @Test fun theNoteIsNotParsed() {
        show()
        type("Call the office")
        rule.onNodeWithTag("quick-add-note").performTextInput("#Work has a new number")
        rule.onNodeWithTag("chip-list-unsaid", useUnmergedTree = true).assertExists()
    }

    /**
     * The one-handed path: type a title, press Done on the keyboard, and it is saved without
     * reaching for a button. Worth its own test because Task 5 moved this field into its own
     * composable, and a keyboard action dropped in that move would be invisible otherwise.
     */
    @Test fun doneOnTheTitleStillSaves() {
        show()
        type("Call the office")
        rule.onNodeWithTag("quick-add-field").performImeAction()
        rule.waitUntil(timeoutMillis = 30_000) { allTasks().isNotEmpty() }
        assertEquals("Call the office", allTasks().single().title)
    }

    /**
     * Review Focus 4: a short screen must not push Save off the bottom. Large font, or
     * landscape with the keyboard up, leaves less room than the card, the chips and the
     * buttons together need. The content scrolls; the buttons do not.
     *
     * Driven against [QuickAddSheetContent] rather than the sheet, because a bottom sheet
     * takes its height from the window and a test cannot make the window short. That is what
     * the content being a composable of its own is for.
     */
    /**
     * Less room than the card, the chips and the buttons need together - about 220dp of
     * content. The plan suggested 260dp, but at that height everything already fitted and the
     * test passed its button assertions against the unfixed layout, failing only on the
     * missing scroll. A figure that does not actually crowd the buttons does not test pinning.
     */
    private val ShortScreen = 140.dp

    @Test fun theSaveButtonSurvivesAShortScreen() {
        val state = QuickAddState(
            input = "Call the office",
            title = "Call the office",
            dueDate = null,
            dueMinute = null,
            listId = inbox,
            priority = 4,
            recurrence = null,
            recurrenceText = null,
            durationMinutes = null,
            tagNames = emptyList(),
            lists = emptyList(),
            canSave = true,
        )
        rule.setContent {
            AppTheme {
                Box(Modifier.requiredHeight(ShortScreen)) {
                    QuickAddSheetContent(
                        state = state,
                        text = "Call the office",
                        note = "",
                        onText = {},
                        onNote = {},
                        onSave = {},
                        onClose = {},
                        onPickDate = {},
                        onPickTime = {},
                        onPickList = {},
                        onPickPriority = {},
                        onPickRepeat = {},
                        onPickLength = {},
                    )
                }
            }
        }
        // The buttons are the last thing laid out and the first thing guaranteed.
        rule.onNodeWithTag("quick-add-save").assertIsDisplayed()
        rule.onNodeWithTag("quick-add-close").assertIsDisplayed()
        // And nothing is unreachable: the line can still be scrolled to and typed in.
        rule.onNodeWithTag("quick-add-field").performScrollTo().assertIsDisplayed()
    }

    /**
     * Picking "No length" is him saying something, so the chip is filled - and a filled chip
     * with nothing written on it is a solid blob of ink. Before the chips learned provenance
     * that chip read "No length"; it still must.
     *
     * `clearingTheLengthLeavesTheChipThereToSetItAgain` walks this exact path and stayed green
     * through the blank chip, because it asserts the chip EXISTS and still opens its picker.
     * When a change is about what a control says, the test has to assert the words.
     */
    @Test fun clearingTheLengthStillSaysSo() {
        show()
        type("psat na 45 minut")
        waitForTag("chip-length")
        rule.onNodeWithTag("chip-length").performClick()
        waitForTag("length-picker")
        rule.onNodeWithTag("length-none").performClick()
        // Said, because he chose it - and therefore filled, and therefore it needs words.
        waitForTag("chip-length-said")
        rule.onNodeWithTag("chip-length").assertTextContains("No length", substring = true)
    }

    /**
     * The same shape of bug one field over: "Does not repeat" is said, so the chip is filled,
     * and a filled chip must not be lettered "+ Repeat" - painted as "he said this" and
     * written as "he has said nothing" at the same time.
     */
    @Test fun clearingTheRepeatStillNamesIt() {
        show()
        type("kazdy den cvicit")
        waitForTag("chip-repeat")
        rule.onNodeWithTag("chip-repeat").performClick()
        waitForTag("repeat-picker")
        rule.onNodeWithTag("repeat-option-none").performClick()
        waitForTag("chip-repeat-said")
        rule.onNodeWithTag("chip-repeat").assertTextContains("Does not repeat", substring = true)
    }
}
