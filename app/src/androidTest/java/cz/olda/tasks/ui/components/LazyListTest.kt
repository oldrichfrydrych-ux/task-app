package cz.olda.tasks.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.LocalSnackbarHostState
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
