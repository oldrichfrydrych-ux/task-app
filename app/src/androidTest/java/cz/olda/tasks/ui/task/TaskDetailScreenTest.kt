package cz.olda.tasks.ui.task

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TagRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.PriorityColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

class TaskDetailScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var tags: TagRepository
    private var work = 0L
    private var wentBack = false
    private var openedTask: Long? = null

    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(LocalDate.of(2026, 11, 23).atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        tags = TagRepository(db.tagDao())
        work = lists.createList("Work", "#E85A4F")
    }

    /**
     * The ViewModel debounces title and notes writes, so a save can still be pending when the
     * test body ends. Closing the database under it throws "connection pool has been closed"
     * from a coroutine nobody is waiting on, which kills the Activity and takes every later
     * test in this class with it. Cancel the scope first.
     */
    @After fun close() {
        shown?.viewModelScope?.cancel()
        db.close()
    }

    private var shown: TaskDetailViewModel? = null

    // A test for "the fields are present the frame they arrive" was written here and deleted:
    // show() waits for the screen to load before a test can stop the clock, so by then the
    // fade has finished and the assertion holds whether or not the fields are gated behind
    // it. Gating them deliberately did not make it fail. The fade is a graphicsLayer alpha,
    // invisible to the semantics tree, and the fields themselves are covered by the eleven
    // tests below.

    /** Shows the screen and waits for the task to load, so later assertions see real data. */
    private fun show(taskId: Long) {
        val viewModel = TaskDetailViewModel(taskId, repo, lists, tags).also { shown = it }
        rule.setContent {
            AppTheme {
                val hostState = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides hostState) {
                    Scaffold(snackbarHost = { SnackbarHost(hostState) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TaskDetailScreen(viewModel = viewModel, onBack = { wentBack = true }, onOpenTask = { openedTask = it })
                        }
                    }
                }
            }
        }
        awaitShown("task-title-field")
    }

    private fun awaitShown(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun task(id: Long) = runBlocking { repo.observeTask(id).first() }

    @Test fun showsEveryFieldOfTheTask() {
        val day = LocalDate.of(2026, 12, 24)
        val id = runBlocking { repo.add("Buy gifts", work, day, 14 * 60 + 30, 2) }
        runBlocking { repo.update(repo.observeTask(id).first()!!.copy(notes = "Ask about sizes")) }
        show(id)
        rule.onNodeWithTag("task-title-field").assertTextContains("Buy gifts")
        rule.onNodeWithTag("task-notes-field").assertTextContains("Ask about sizes")
        rule.onNodeWithTag("task-list-picker").assertTextContains("Work")
        rule.onNodeWithTag("task-date").assertTextContains("2026", substring = true)
        rule.onNodeWithTag("task-time").assertTextContains("30", substring = true)
        rule.onNodeWithTag("task-priority-2").assertIsSelected()
        rule.onNodeWithTag("task-priority-4").assertIsDisplayed()
        rule.onNodeWithTag("task-done").assertIsOff()
    }

    @Test fun editingTheTitleSaves() {
        val id = runBlocking { repo.add("Old title", work, null, null, 4) }
        show(id)
        rule.onNodeWithTag("task-title-field").performTextReplacement("New title")
        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.title == "New title" }
        assertEquals("new title", task(id)!!.titleNormalised)
    }

    @Test fun addingASubtaskShowsItUnderTheTask() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        show(id)
        rule.onNodeWithTag("subtask-field").performTextInput("Child step")
        rule.onNodeWithTag("subtask-add").performClick()
        var sub: Long? = null
        rule.waitUntil(timeoutMillis = 10_000) {
            sub = runBlocking { repo.observeSubtasks(id).first() }.singleOrNull()?.id
            sub != null
        }
        awaitShown("subtask-$sub")
        rule.onNodeWithTag("subtask-title-$sub").assertTextEquals("Child step")
        assertEquals(id, task(sub!!)!!.parentTaskId)
        assertEquals(work, task(sub!!)!!.listId)
    }

    @Test fun tappingAnUndatedSubtaskOpensItsDetail() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        val sub = runBlocking { repo.add("Child", work, null, null, 4, parentTaskId = id) }
        show(id)
        awaitShown("subtask-title-$sub")
        // Control: nothing opens until the subtask is tapped.
        assertNull(openedTask)
        rule.onNodeWithTag("subtask-title-$sub").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 10_000) { openedTask == sub }
        assertEquals(sub, openedTask)
        // Ticking the checkbox is still its own tap and does not open anything else.
        openedTask = null
        rule.onNodeWithTag("subtask-done-$sub").performClick()
        rule.waitUntil(timeoutMillis = 10_000) { task(sub)?.done == true }
        // The database changed first; let the screen show it before the test ends and closes the database under it.
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("subtask-done-$sub") and isOn()).fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(openedTask)
    }

    @Test fun deleteSitsBelowTheFieldsNotInTheHeader() {
        val id = runBlocking { repo.add("Keep me", work, null, null, 4) }
        show(id)
        rule.onNodeWithTag("task-header").assertTextEquals("Task")
        val delete = rule.onNodeWithTag("task-delete").getUnclippedBoundsInRoot()
        val title = rule.onNodeWithTag("task-title-field").getUnclippedBoundsInRoot()
        val back = rule.onNodeWithTag("task-back").getUnclippedBoundsInRoot()
        assertTrue("delete must come after the title field", delete.top > title.bottom)
        assertTrue("delete must not share the back arrow's row", delete.top > back.bottom)
    }

    @Test fun completingTheParentChecksItsSubtasks() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        val sub = runBlocking { repo.add("Child", work, null, null, 4, parentTaskId = id) }
        show(id)
        awaitShown("subtask-done-$sub")
        rule.onNodeWithTag("subtask-done-$sub").assertIsOff()
        rule.onNodeWithTag("task-done").performClick()
        rule.waitUntil(timeoutMillis = 10_000) { task(sub)?.done == true }
        // The database changed first; give the screen a moment to show it.
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("task-done") and isOn()).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodes(hasTestTag("subtask-done-$sub") and isOn()).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("task-done").assertIsOn()
        rule.onNodeWithTag("subtask-done-$sub").assertIsOn()
    }

    @Test fun aParentOffersToAddASubtask() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        show(id)
        // The screen scrolls, and since Phase 3 the Repeat row is on every task, so the subtask
        // section sits below the fold on a short phone.
        rule.onNodeWithTag("subtask-field").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("subtask-add").performScrollTo().assertIsDisplayed()
    }

    @Test fun aSubtaskCannotTakeASubtask() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        val sub = runBlocking { repo.add("Child", work, null, null, 4, parentTaskId = id) }
        show(sub)
        // show() waited for the subtask itself to load, so these absences are real; the
        // parent test above is the control that the controls exist at all.
        rule.onNodeWithTag("task-title-field").assertTextContains("Child")
        rule.onAllNodes(hasTestTag("subtask-field")).assertCountEquals(0)
        rule.onAllNodes(hasTestTag("subtask-add")).assertCountEquals(0)
    }

    @Test fun movingAParentMovesItsSubtasksToo() {
        val other = runBlocking { lists.createList("Home", "#3D6BE0") }
        val heading = runBlocking { lists.createHeading(other, "Chores") }
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        val sub = runBlocking { repo.add("Child", work, null, null, 4, parentTaskId = id) }
        val deleted = runBlocking { repo.add("Gone child", work, null, null, 4, parentTaskId = id) }
        runBlocking { repo.softDelete(deleted) }
        show(id)
        rule.onNodeWithTag("task-list-picker").performClick()
        rule.onNodeWithTag("task-list-option-$other").performClick()
        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.listId == other }
        awaitShown("task-heading-picker")
        rule.onNodeWithTag("task-heading-picker").performClick()
        rule.onNodeWithTag("task-heading-option-$heading").performClick()
        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.headingId == heading }
        // Read the subtask itself: the parent moving proves nothing about it.
        rule.waitUntil(timeoutMillis = 10_000) { task(sub)?.headingId == heading }
        assertEquals(other, task(sub)!!.listId)
        assertEquals(heading, task(sub)!!.headingId)
        // A soft-deleted subtask stays where it was.
        val oldList = db.openHelper.readableDatabase.query("SELECT listId FROM tasks WHERE id = $deleted").use { it.moveToFirst(); it.getLong(0) }
        assertEquals(work, oldList)
    }

    @Test fun aSubtaskHasNoListOrHeadingPicker() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        val sub = runBlocking { repo.add("Child", work, null, null, 4, parentTaskId = id) }
        runBlocking { lists.createHeading(work, "Any heading") }
        show(sub)
        rule.onNodeWithTag("task-title-field").assertTextContains("Child")
        rule.onAllNodes(hasTestTag("task-list-picker")).assertCountEquals(0)
        rule.onAllNodes(hasTestTag("task-heading-picker")).assertCountEquals(0)
    }

    @Test fun aParentHasListAndHeadingPickers() {
        val id = runBlocking { repo.add("Parent", work, null, null, 4) }
        runBlocking { lists.createHeading(work, "Any heading") }
        show(id)
        rule.onNodeWithTag("task-list-picker").assertIsDisplayed()
        awaitShown("task-heading-picker")
        rule.onNodeWithTag("task-heading-picker").assertIsDisplayed()
    }

    @Test fun deletingTheTaskGoesBack() {
        val id = runBlocking { repo.add("Doomed", work, null, null, 4) }
        val sub = runBlocking { repo.add("Doomed child", work, null, null, 4, parentTaskId = id) }
        show(id)
        // Delete sits last on a screen that scrolls, and the repeat and tag rows made it taller.
        rule.onNodeWithTag("task-delete").performScrollTo().performClick()
        awaitShown("delete-confirm")
        rule.onNodeWithTag("delete-confirm").performClick()
        rule.waitUntil(timeoutMillis = 10_000) { wentBack }
        // Let the screen see the deletion too, so no query is still running when the database closes.
        awaitShown("task-not-found")
        assertNull(task(id))
        assertNull(task(sub))
        assertTrue(wentBack)
    }

    // ---- Phase 2: tags, and getting rid of a repeat ----

    @Test fun aTasksTagsAreShown() {
        val id = runBlocking {
            repo.add("Call the office", work, null, null, 4).also { tags.attach(it, listOf("telefon")) }
        }
        show(id)
        awaitShown("task-tag-telefon")
        rule.onNodeWithTag("task-tag-telefon").assertTextContains("@telefon", substring = true)
    }

    @Test fun aTagCanBeAddedAndRemoved() {
        val id = runBlocking { repo.add("Call the office", work, null, null, 4) }
        show(id)
        // **A real tap, not the chip's own handler.** The Length row pushed the tag chips below
        // the fold on a short phone, and firing `OnClick` directly was the way round it — but that
        // stopped proving a tap reaches them at all. `performScrollTo()` on a chip cannot help,
        // because a chip's nearest scrollable parent is the tags Row, which scrolls sideways;
        // scrolling to the delete button first moves the vertical Column, which is what Olda's
        // finger moves, and brings the chips into view with it.
        rule.onNodeWithTag("task-delete").performScrollTo()
        rule.onNodeWithTag("task-tag-add").performClick()
        awaitShown("task-tag-field")
        rule.onNodeWithTag("task-tag-field").performTextInput("telefon")
        rule.onNodeWithTag("task-tag-save").performClick()
        awaitShown("task-tag-telefon")

        rule.onNodeWithTag("task-delete").performScrollTo()
        rule.onNodeWithTag("task-tag-telefon").performClick()
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("task-tag-telefon")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(emptyList<String>(), runBlocking { tags.observeTagsOf(id).first().map { it.name } })
    }

    /**
     * Phase 3 turned this row into the place a repeat is **set**, so it is always here — a row that
     * appeared only for a task that already repeated left nowhere to start. Phase 2's version of
     * this test asserted the opposite.
     */
    @Test fun theRepeatRowSaysDoesNotRepeatForAPlainTask() {
        val plain = runBlocking { repo.add("Call the office", work, null, null, 4) }
        show(plain)
        awaitShown("task-repeat")
        rule.onNodeWithTag("task-repeat").assertTextContains("Does not repeat", substring = true)
        rule.onAllNodes(hasTestTag("task-repeat-clear")).assertCountEquals(0)
    }

    @Test fun tappingTheRepeatRowOpensThePicker() {
        val plain = runBlocking { repo.add("Call the office", work, null, null, 4) }
        show(plain)
        awaitShown("task-repeat")

        rule.onNodeWithTag("task-repeat").performClick()

        awaitShown("repeat-picker")
    }

    @Test fun pickingARepeatWritesItToTheTask() {
        val id = runBlocking { repo.add("Stand-up", work, null, null, 4) }
        show(id)
        awaitShown("task-repeat")
        rule.onNodeWithTag("task-repeat").performClick()
        awaitShown("repeat-picker")

        rule.onNodeWithTag("repeat-option-FREQ=DAILY").performClick()

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.recurrence == "FREQ=DAILY" }
        assertEquals("FREQ=DAILY", task(id)!!.recurrence)
    }

    @Test fun aRepeatCanBeChangedToAnother() {
        val id = runBlocking { repo.add("Stand-up", work, null, null, 4, recurrence = "FREQ=DAILY") }
        show(id)
        awaitShown("task-repeat")
        rule.onNodeWithTag("task-repeat").performClick()
        awaitShown("repeat-picker")

        rule.onNodeWithTag("repeat-option-FREQ=MONTHLY").performClick()

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.recurrence == "FREQ=MONTHLY" }
        assertEquals("FREQ=MONTHLY", task(id)!!.recurrence)
    }

    @Test fun aRepeatIsSaidInEnglishFromItsRule() {
        val id = runBlocking {
            repo.add("Stand-up", work, null, null, 4, recurrence = "FREQ=WEEKLY;BYDAY=MO")
        }
        show(id)
        awaitShown("task-repeat")
        rule.onNodeWithTag("task-repeat").assertTextContains("Monday", substring = true)
    }

    /**
     * Without this, a "kazdy den" typed by mistake could only be undone by deleting the task.
     * Since Phase 3 the chip itself opens the picker, so clearing is the × beside it — still one
     * tap, which is what the design asks for.
     */
    @Test fun theRepeatCanBeCleared() {
        val id = runBlocking { repo.add("Exercise", work, null, null, 4, recurrence = "FREQ=DAILY") }
        show(id)
        awaitShown("task-repeat-clear")
        rule.onNodeWithTag("task-repeat-clear").performClick()
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("task-repeat-clear")).fetchSemanticsNodes().isEmpty()
        }
        assertNull(task(id)!!.recurrence)
    }

    /**
     * Like the Repeat row above it, the Length row is always here: this is where a length is set as
     * well as read, so a row that only appeared for a task that already had one would leave Olda no
     * way to start.
     */
    @Test fun theLengthRowShowsNoneWhenThereIsNoLength() {
        val plain = runBlocking { repo.add("Call the office", work, null, null, 4) }
        show(plain)
        awaitShown("task-length")
        rule.onNodeWithTag("task-length").assertTextContains("No length", substring = true)
        rule.onAllNodes(hasTestTag("task-length-clear")).assertCountEquals(0)
    }

    @Test fun theLengthRowShowsTheLengthWhenThereIsOne() {
        val id = runBlocking { repo.add("Write the report", work, null, null, 4, durationMinutes = 90) }
        show(id)
        awaitShown("task-length")
        rule.onNodeWithTag("task-length").assertTextContains("1 h 30", substring = true)
    }

    @Test fun tappingTheLengthRowOpensThePicker() {
        val plain = runBlocking { repo.add("Call the office", work, null, null, 4) }
        show(plain)
        awaitShown("task-length")

        rule.onNodeWithTag("task-length").performClick()

        awaitShown("length-picker")
    }

    /**
     * The three tests above would all pass with a row whose picker wrote nothing, so this one
     * follows the length all the way to the database.
     */
    @Test fun pickingALengthWritesItToTheTask() {
        val id = runBlocking { repo.add("Write the report", work, null, null, 4) }
        show(id)
        awaitShown("task-length")
        rule.onNodeWithTag("task-length").performClick()
        awaitShown("length-picker")

        rule.onNodeWithTag("length-45").performClick()

        rule.waitUntil(timeoutMillis = 10_000) { task(id)?.durationMinutes == 45 }
        assertEquals(45, task(id)!!.durationMinutes)
    }

    @Test fun theLengthCanBeCleared() {
        val id = runBlocking { repo.add("Write the report", work, null, null, 4, durationMinutes = 45) }
        show(id)
        awaitShown("task-length-clear")

        rule.onNodeWithTag("task-length-clear").performClick()

        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("task-length-clear")).fetchSemanticsNodes().isEmpty()
        }
        assertNull(task(id)!!.durationMinutes)
    }

    /** The title field here is literal: nothing on this screen is parsed. */
    @Test fun theTitleFieldIsNotParsed() {
        val id = runBlocking { repo.add("x", work, null, null, 4) }
        show(id)
        rule.onNodeWithTag("task-title-field").performTextClearance()
        rule.onNodeWithTag("task-title-field").performTextInput("zitra ve 3 zavolat #prace")
        rule.waitUntil(timeoutMillis = 10_000) { task(id)!!.title == "zitra ve 3 zavolat #prace" }
        val stored = task(id)!!
        assertNull(stored.dueDate)
        assertNull(stored.dueMinute)
        assertEquals(work, stored.listId)
    }

    // ---- The redesign, 1 December 2026: colour, and cards instead of a stack of stock controls ----

    /**
     * Shows the screen in the light half of Paper with animations off.
     *
     * Separate from [show] so the twenty-five tests above keep the exact composition they were
     * written against. Colour is the reason: a card still arriving is drawn at an alpha below 1,
     * so a pixel sampled from it is a blend of the card and whatever is behind it, and the answer
     * would depend on how fast the phone got round to it. With `animationsEnabled = false` every
     * arrival returns its finished value on the first frame - which is also the path Android's
     * "Remove animations" takes, so these tests cover that as well.
     */
    private fun showInLight(taskId: Long, colours: PriorityColors = PriorityColors.Default) {
        val viewModel = TaskDetailViewModel(taskId, repo, lists, tags).also { shown = it }
        rule.setContent {
            AppTheme(darkTheme = false, animationsEnabled = false, priorityColors = colours) {
                val hostState = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides hostState) {
                    Scaffold(snackbarHost = { SnackbarHost(hostState) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            TaskDetailScreen(
                                viewModel = viewModel,
                                onBack = { wentBack = true },
                                onOpenTask = { openedTask = it },
                            )
                        }
                    }
                }
            }
        }
        awaitShown("task-title-field")
    }

    /** The colour at the far left of the head card, which is where the priority stripe is drawn. */
    private fun stripeColour(priority: Int, colours: PriorityColors = PriorityColors.Default): Color {
        val id = runBlocking { repo.add("Striped", work, null, null, priority) }
        showInLight(id, colours)
        val pixels = rule.onNodeWithTag("task-head-card").captureToImage().toPixelMap()
        // Four pixels in, at the card's vertical middle: inside a 5dp stripe at any density, and
        // far enough from the card's 18dp corners that nothing is rounded away there.
        return pixels[4, pixels.height / 2]
    }

    /**
     * Half of what Olda asked for by name: "priorities to be color coded". Every task row in the
     * app already drew a priority as a coloured bar; this page, the only place a priority is
     * **set**, drew four identical grey chips.
     */
    @Test fun thePriorityStripeIsThePrioritysColour() {
        assertEquals(ListPalette.first { it.name == "Red" }.light, stripeColour(1))
    }

    /** And Red only because that is the preset: the spec lets each one be changed in Settings. */
    @Test fun theStripeFollowsAColourThatWasChanged() {
        assertEquals(Color(0xFF123456), stripeColour(1, PriorityColors.Default.with(1, "#123456")))
    }

    /**
     * p4 is the spec's "no colour", and the stripe is still drawn - in the card's own white, so it
     * is invisible without the card changing width. A stripe that was there for p1 and gone for p4
     * would shift the whole card sideways the moment a pill is tapped.
     */
    @Test fun priorityFourLeavesTheStripeTheColourOfTheCard() {
        assertEquals(Color.White, stripeColour(4))
    }

    /**
     * All four at once, because the point of the pills is that the colours are readable together
     * rather than one at a time. The dot is its own node for exactly this: a colour is the one
     * thing about this page that cannot be checked any other way.
     */
    @Test fun allFourPrioritiesWearTheirOwnColour() {
        val id = runBlocking { repo.add("Pills", work, null, null, 4) }
        showInLight(id)
        rule.onNodeWithTag("task-priority-4").performScrollTo()
        // `useUnmergedTree` because the pill is selectable, and a selectable node merges its
        // descendants: in the tree a lookup normally searches, the dot inside it does not exist.
        // Without it this reads "Failed to capture a node to bitmap", which sounds like the
        // capture failing rather than the node never being found.
        fun dot(priority: Int): Color {
            val pixels = rule.onNodeWithTag("task-priority-dot-$priority", useUnmergedTree = true)
                .captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
        assertEquals("p1", ListPalette.first { it.name == "Red" }.light, dot(1))
        assertEquals("p2", ListPalette.first { it.name == "Orange" }.light, dot(2))
        assertEquals("p3", ListPalette.first { it.name == "Blue" }.light, dot(3))
        // p4 has no colour of its own, so it wears the page's quiet ink - #6B6157, the spec's
        // "Secondary text" - which is what a task row does with a p4 as well.
        assertEquals("p4", Color(0xFF6B6157), dot(4))
    }

    /**
     * The task's ring, in its list's colour, where a stock `Checkbox` used to be - so a task read
     * on this page is drawn the way the same task is drawn on Today.
     *
     * The hole in the middle is the second assertion, and the reason `TaskRing` grew a `holeColor`:
     * it is filled rather than transparent, to hide the rail line that runs through that column on
     * Today, and the page colour it was always filled with is a shade warmer than this card.
     */
    @Test fun theRingIsTheListsColourOnTheCardsOwnWhite() {
        val id = runBlocking { repo.add("Ringed", work, null, null, 4) }
        showInLight(id)
        // Unmerged, for the same reason as the pills above: the ring's own circle sits inside a
        // toggleable, which merges everything under it.
        val pixels = rule.onNodeWithTag("task-done-ring", useUnmergedTree = true)
            .captureToImage().toPixelMap()
        // A twelfth of the way in is 1.5dp at any density, inside the ring's 3dp border.
        assertEquals("the ring", Color(0xFFE85A4F), pixels[pixels.width / 12, pixels.height / 2])
        assertEquals("the hole", Color.White, pixels[pixels.width / 2, pixels.height / 2])
    }

    /**
     * Each row says what it is as well as what it holds.
     *
     * The six controls these replaced said only their value: a full-width button reading "Work"
     * with nothing to say it was the list, and another reading "No time" with nothing to say it
     * was the time. The label is why a row's semantics are merged - one node, two texts.
     */
    @Test fun everyRowSaysWhatItIsAboveItsValue() {
        val day = LocalDate.of(2026, 12, 24)
        val id = runBlocking { repo.add("Labelled", work, day, 14 * 60 + 30, 2) }
        show(id)
        rule.onNodeWithTag("task-list-picker").assertTextContains("List")
        rule.onNodeWithTag("task-date").assertTextContains("Date")
        rule.onNodeWithTag("task-time").assertTextContains("Time")
        rule.onNodeWithTag("task-repeat").assertTextContains("Repeat")
        rule.onNodeWithTag("task-length").assertTextContains("Length")
        // And still its value, which is what the rest of this class was written against.
        rule.onNodeWithTag("task-list-picker").assertTextContains("Work")
    }

    /**
     * Five tags fit on the page instead of running off the side of it.
     *
     * They used to sit in a `Row` that scrolled sideways, so a fourth tag was past the edge of the
     * screen with nothing to say it was there - and a test that wanted to tap one had to scroll the
     * page to the delete button first, because the chips' own scrollable parent went the wrong way.
     */
    @Test fun manyTagsWrapInsteadOfRunningOffTheEdge() {
        val names = listOf("telefon", "nakupy", "domov", "prace", "cteni")
        val id = runBlocking {
            repo.add("Tagged", work, null, null, 4).also { tags.attach(it, names) }
        }
        show(id)
        awaitShown("task-tag-cteni")
        rule.onNodeWithTag("task-delete").performScrollTo()
        val page = rule.onNodeWithTag("screen-TaskDetail").getUnclippedBoundsInRoot()
        names.forEach { name ->
            val pill = rule.onNodeWithTag("task-tag-$name").getUnclippedBoundsInRoot()
            assertTrue("the tag $name runs off the page: $pill is outside $page", pill.right <= page.right)
        }
    }
}
