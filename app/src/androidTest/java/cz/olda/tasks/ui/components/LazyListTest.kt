package cz.olda.tasks.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.ui.AnimationsOn
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.inbox.InboxContent
import cz.olda.tasks.ui.inbox.InboxScreen
import cz.olda.tasks.ui.inbox.InboxViewModel
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * What a lazy list has to get right that a `Column` never had to: rows that are not on screen do
 * not exist, so building them, disposing them and bringing them back are three new things that can
 * go wrong. The Inbox is the screen under test because it is the simplest one — a header and one
 * run of rows — so a failure here is about the list, not about the screen.
 */
class LazyListTest {
    @get:Rule
    val rule = createComposeRule()

    /**
     * Animations must actually be running, or every assertion in this class that advances the
     * clock by hand passes for the wrong reason - see [cz.olda.tasks.ui.AnimationScaleTest].
     */
    @get:Rule
    val animations = AnimationsOn()

    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private var inbox = 0L

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 11, 23)
    private val clock = Clock.fixed(today.atTime(10, 0).atZone(zone).toInstant(), zone)

    @Before fun open() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao())
        inbox = lists.inboxId()
    }

    @After fun close() {
        rule.mainClock.autoAdvance = true
        db.close()
    }

    @Test fun anInboxOfTwoHundredComposesOnlyWhatFits() {
        runBlocking { repeat(200) { repo.add("Task $it", inbox, null, null, 4) } }
        showInbox()
        val composed = taskNodes()
        assertTrue("$composed of 200 rows were composed", composed in 1..40)
    }

    /**
     * The fold, in a lazy list. `TaskListSectionTest` asks this of the old `Column` composable and
     * cannot be reused: it drives the clock by hand, which the Inbox's own screen cannot do because
     * its rows arrive from Room asynchronously. So the section goes under test directly, with a
     * list in a `MutableState` and the tracker the real screens read.
     *
     * A row Olda ticked has no data behind it any more - the repository has already re-emitted the
     * list without it - and in a lazy list the item is free to be disposed. The only thing keeping
     * it on screen while it folds is the holder.
     */
    @Test fun aCompletedRowIsStillThereWhileItFoldsInALazyList() {
        val section = showSection(listOf(task(1, "Zavolat na urad")))
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { section.complete(1) }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("task-1").assertIsDisplayed()

        rule.mainClock.advanceTimeBy(2000)
        rule.onNodeWithTag("task-1").assertDoesNotExist()
    }

    /**
     * The fold's clock, from the other side. A row Olda ticked is held so it can fold; in a lazy
     * list he can scroll it out of sight while it is folding, and the item - with any timer inside
     * it - is disposed. If nothing above the items is counting, the row is held for ever and comes
     * back struck through every time he scrolls past it.
     */
    @Test fun aRowTickedAndScrolledAwayDoesNotComeBack() {
        val section = showSection((1L..60L).map { task(it, "Task $it") })
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { section.complete(1) }
        rule.mainClock.advanceTimeByFrame()

        // Away while it is still folding, so its item - and anything inside it - is disposed
        // halfway through. The whole fold then runs its course with nothing on screen.
        rule.onNodeWithTag("lazy-list").performScrollToIndex(50)
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithTag("task-2").assertDoesNotExist()

        // Back at the top, the row he ticked is simply gone. With the clock inside the row this is
        // where it reappeared, struck through, to fold a second time in front of him.
        rule.onNodeWithTag("lazy-list").performScrollToIndex(0)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("task-1").assertDoesNotExist()
        rule.onNodeWithTag("task-2").assertIsDisplayed()
    }

    /**
     * Review Focus 4: each held row owns its clock, so two of them overlapping both finish. The
     * known limitation stands - two gestures inside one frame hold only the second, because the
     * tracker has one slot - so these are a frame apart, which is as close as two thumbs get.
     */
    @Test fun twoHeldRowsEachFoldOnTheirOwnClock() {
        val section = showSection((1L..3L).map { task(it, "Task $it") })
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { section.complete(1) }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { section.complete(2) }
        rule.mainClock.advanceTimeBy(3000)

        rule.onNodeWithTag("task-1").assertDoesNotExist()
        rule.onNodeWithTag("task-2").assertDoesNotExist()
        rule.onNodeWithTag("task-3").assertIsDisplayed()
    }

    /**
     * Review Focus 3: `rememberLazyListState` is saveable and restores by item *index*. After
     * process death the list behind it may be shorter - tasks done on another device, a sync, a
     * list emptied - and an index past the end must leave him at the end of what is left rather
     * than on a blank screen or a crash.
     */
    /**
     * The fold deliberately keeps a held copy of a task in the section it is leaving while the
     * live copy is already in the one it arrived in - swipe a Friday task to *Zítra* and both are
     * in one list. A lazy list requires its keys to be unique across the whole list, so a bare
     * task id is `IllegalArgumentException: Key ... was already used` on that one gesture, and
     * the section's keys are `"$section/$id"` for exactly this reason.
     *
     * Two sections and a hand-driven clock, because this is the only way the two copies can be
     * caught together: on a real screen every assertion waits for the screen to go idle, which
     * means waiting until the fold is over and one copy has already gone.
     */
    @Test fun aRowHeldInOneSectionAndLiveInAnotherDoesNotCollide() {
        val moving = task(1, "Zaplatit najem")
        val staying = task(2, "Umyt auto")
        val friday = mutableStateOf(listOf(moving, staying))
        val tomorrow = mutableStateOf(emptyList<TaskWithList>())
        val tracker = CompletionTracker()
        rule.setContent {
            CompositionLocalProvider(LocalCompletionTracker provides tracker) {
                AppTheme {
                    val leaving = rememberFoldingRows(friday.value)
                    val arriving = rememberFoldingRows(tomorrow.value)
                    LazyColumn(modifier = Modifier.testTag("lazy-list")) {
                        taskListSection("friday", "Patek", leaving, null, {}, {})
                        taskListSection("tomorrow", "Zitra", arriving, null, {}, {})
                    }
                }
            }
        }
        rule.mainClock.autoAdvance = false
        // One move, as the repository delivers it: out of one day and into the other in a single
        // emission, with the stamp the gesture leaves behind.
        rule.runOnUiThread {
            tracker.justActedOn = Departure(1, asDone = false)
            friday.value = listOf(staying)
            tomorrow.value = listOf(moving)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onAllNodes(hasTestTag("task-1")).assertCountEquals(2)

        rule.mainClock.advanceTimeBy(2000)
        rule.onAllNodes(hasTestTag("task-1")).assertCountEquals(1)
    }

    /**
     * A section's header must not drop out from over its last row while that row is still folding.
     * `TaskListSectionTest.theHeaderStaysWhileTheLastRowFolds` asks this of the old `Column`
     * composable; in a lazy list the header is an item of its own, several items away from the row
     * it belongs to, so nothing holds the two together but the section's own rule - it draws
     * nothing at all only once `rows` is empty, and a folding row is still in `rows`.
     *
     * This is where Upcoming's day headers are really covered: the moment only exists with the
     * clock stopped mid-fold, which a screen whose rows come from Room cannot offer.
     */
    /**
     * A screen's own furniture and a section's heading must not be able to claim the same key.
     *
     * Every screen here emits an `item(key = "<screen>/header")` of its own, and three of them
     * name a section after the screen as well - `"inbox"`, `"upcoming"`, `"today"`. A section's
     * heading used to be keyed `"<section>/header"`, the same string, and a duplicate key in a
     * `LazyColumn` is not a warning but a crash. It did not fire only because none of those
     * sections happens to have a title today: giving the Inbox one would have been a crash with
     * nothing to warn about it, in a change whose whole point is the app's future.
     */
    @Test fun aScreensOwnHeaderDoesNotCollideWithASectionHeading() {
        val tracker = CompletionTracker()
        rule.setContent {
            CompositionLocalProvider(LocalCompletionTracker provides tracker) {
                AppTheme {
                    val rows = rememberFoldingRows(listOf(task(1, "Zavolat na urad")))
                    LazyColumn(modifier = Modifier.testTag("lazy-list")) {
                        // Found by tag, not by its words: every row carries its list's name, and
                        // the list these rows are in is called Inbox too.
                        item(key = "inbox/header") {
                            Text("Inbox", modifier = Modifier.testTag("screen-header"))
                        }
                        taskListSection("inbox", "Dnes", rows, null, {}, {})
                    }
                }
            }
        }
        rule.onNodeWithTag("screen-header").assertIsDisplayed()
        rule.onNodeWithText("Dnes").assertIsDisplayed()
    }

    @Test fun aSectionHeaderStaysWhileItsLastRowFolds() {
        val section = showSection(listOf(task(1, "Zavolat na urad")))
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { section.complete(1) }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("task-1").assertIsDisplayed()
        rule.onNodeWithText("Dnes").assertIsDisplayed()

        rule.mainClock.advanceTimeBy(2000)
        rule.onNodeWithTag("task-1").assertDoesNotExist()
        rule.onNodeWithText("Dnes").assertDoesNotExist()
    }

    /**
     * `LazyListState` is saveable and restores by item *index*; after process death the list may
     * be shorter than the index it kept. The screen must open at the end of what is left - not
     * blank, not crashed, and not quietly back at the top.
     *
     * Twenty rows, not five: a list that fits on one screen would show its last row whether the
     * restore clamped, reset or was ignored, and the assertion would mean nothing. These overflow,
     * so "Task 0 is not on screen" is a real claim about where the list opened.
     */
    @Test fun aRestoredScrollIndexPastTheEndIsHarmless() {
        val restorer = StateRestorationTester(rule)
        var tasks by mutableStateOf((0 until 60).map { task(it.toLong(), "Task $it") })
        restorer.setContent { AppTheme { InboxContent(tasks, {}, {}) } }
        rule.onNodeWithTag("screen-Inbox").performScrollToIndex(55)
        tasks = (0 until 20).map { task(it.toLong(), "Task $it") }
        restorer.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag("screen-Inbox").assertIsDisplayed()
        rule.onNodeWithText("Task 19").assertIsDisplayed()
        rule.onAllNodesWithText("Task 0").assertCountEquals(0)
    }

    /**
     * Undo, after a *swipe* rather than a tick.
     *
     * `InboxScreenTest.completingARowRemovesItWithAnUndo` already asks this of a ticked row and is
     * green: a tick never moves the row sideways, so there is no gesture state to come back wrong.
     * A swipe is different. The row settles dismissed, off the screen edge, and in a lazy list its
     * `rememberSaveable` state is kept against its key even after the item is gone - so the row
     * undo brings back is restored still dismissed: present, tappable in the semantics tree, and
     * invisible. A `Column` never had this, because state keyed on a row that left was simply lost.
     */
    @Test fun anUndoneRowIsNotRestoredOffTheScreenEdge() {
        val id = runBlocking { repo.add("Zavolat na urad", inbox, null, null, 4) }
        showInbox()
        rule.onNodeWithTag("task-$id").performTouchInput { swipeRight() }
        awaitGoneTag("task-$id")

        rule.onNodeWithText("Undo").performClick()
        awaitShownTag("task-$id")
        rule.onNodeWithTag("task-$id").assertIsDisplayed()
    }

    /**
     * The same question with the item disposed in between, which is the only way its saved state
     * can outlive it: undo arrives while the row is far off screen, so it is rebuilt from whatever
     * the list kept against its key rather than recomposed in place.
     */
    @Test fun anUndoneRowIsVisibleEvenWhenItWasRestoredOffScreen() {
        val ids = runBlocking { (0 until 60).map { repo.add("Task $it", inbox, null, null, 4) } }
        showInbox()
        rule.onNodeWithTag("task-${ids[0]}").performTouchInput { swipeRight() }
        awaitGoneTag("task-${ids[0]}")

        rule.onNodeWithTag("screen-Inbox").performScrollToIndex(50)
        rule.onNodeWithText("Undo").performClick()
        rule.onNodeWithTag("screen-Inbox").performScrollToIndex(0)
        awaitShownTag("task-${ids[0]}")
        rule.onNodeWithTag("task-${ids[0]}").assertIsDisplayed()
    }

    private fun awaitGoneTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()
    }

    private fun awaitShownTag(tag: String) = rule.waitUntil(timeoutMillis = 10_000) {
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    /** What the repository does when a row is completed: stamp it, then stop emitting it. */
    private class Section(
        val items: MutableState<List<TaskWithList>>,
        val tracker: CompletionTracker,
    ) {
        fun complete(id: Long) {
            tracker.justActedOn = Departure(id, asDone = true)
            items.value = items.value.filterNot { it.task.id == id }
        }
    }

    private fun showSection(initial: List<TaskWithList>): Section {
        val section = Section(mutableStateOf(initial), CompletionTracker())
        rule.setContent {
            CompositionLocalProvider(LocalCompletionTracker provides section.tracker) {
                AppTheme {
                    val rows = rememberFoldingRows(section.items.value)
                    val timeColumn = rememberTimeColumn(rows.rows, showDate = false)
                    LazyColumn(modifier = Modifier.testTag("lazy-list")) {
                        taskListSection(
                            section = "test",
                            title = "Dnes",
                            rows = rows,
                            timeColumn = timeColumn,
                            onToggleDone = {},
                            onClick = {},
                        )
                    }
                }
            }
        }
        return section
    }

    private fun task(id: Long, title: String) = TaskWithList(
        task = TaskEntity(
            id = id,
            title = title,
            titleNormalised = title.lowercase(),
            notesNormalised = "",
            listId = 1,
        ),
        listName = "Inbox",
        listColorHex = "#3D6BE0",
    )

    private fun showInbox() {
        val viewModel = InboxViewModel(repo, lists)
        rule.setContent {
            AppTheme {
                val hostState = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides hostState) {
                    Scaffold(snackbarHost = { SnackbarHost(hostState) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            InboxScreen(viewModel = viewModel, onOpenTask = {})
                        }
                    }
                }
            }
        }
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("inbox-empty")).fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodes(hasContentDescription("Complete task")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * `onAllNodesWithTag` matches exactly, and a row's tag carries its id. `task-time-<id>` and
     * `task-list-<id>` start the same way and are not rows, hence the digits-only tail.
     */
    private fun taskNodes(): Int = rule.onAllNodes(
        SemanticsMatcher("test tag matches task-<digits>") { node ->
            node.config.getOrNull(SemanticsProperties.TestTag)?.matches(Regex("""task-\d+""")) == true
        },
    ).fetchSemanticsNodes().size
}
