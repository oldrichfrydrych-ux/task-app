package cz.olda.tasks.ui.focus

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.AppContainer
import cz.olda.tasks.R
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.nav.AppNavHost
import cz.olda.tasks.ui.nav.openTab
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The discard's Undo across **navigation**, which is the one way out of the Focus screen that the
 * rest of the tests cannot see: they own the ViewModel themselves and only take the screen out of
 * composition. Here the real graph owns it, so Back really does pop the entry and clear it.
 *
 * Everything runs against a **container of its own**, swapped into the application, because the
 * graph builds its ViewModels through `AppViewModelProvider` - which reaches the repository through
 * the application - and without the swap this test would discard rows from Olda's real `tasks.db`.
 */
@RunWith(AndroidJUnit4::class)
class FocusUndoAcrossNavigationTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = context.applicationContext as TasksApplication
    private val dbName = "focus-undo-nav-test.db"
    private lateinit var container: AppContainer
    private lateinit var nav: NavHostController

    private object NoBell : BellBooking {
        override fun book(atMillis: Long) = Unit
        override fun cancel() = Unit
    }

    @Before fun setUp() {
        context.deleteDatabase(dbName)
        container = AppContainer(context, dbName, NoBell)
        app.useContainerForTest(container)
    }

    @After fun tearDown() {
        app.useContainerForTest(null)
        container.database.close()
        context.deleteDatabase(dbName)
    }

    private fun text(id: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private val undo: String get() = text(R.string.undo)

    private fun rows(): List<FocusSessionEntity> =
        runBlocking { container.database.focusSessionDao().observeBetween(0, Long.MAX_VALUE).first() }

    /** One closed session an hour ago, as it stands in the table before anything is discarded. */
    private fun closedSession(): FocusSessionEntity = runBlocking {
        val now = System.currentTimeMillis()
        val id = container.database.focusSessionDao().insert(
            FocusSessionEntity(
                taskId = null, startedAt = now - 60 * 60_000L, endedAt = now - 20 * 60_000L,
                pausedAt = null, pausedMillis = 5 * 60_000L, mode = FocusMode.STOPWATCH,
                plannedMillis = null,
            ),
        )
        checkNotNull(container.database.focusSessionDao().get(id))
    }

    /** The whole app's graph, with the shell's snackbar host beside it. */
    private fun showGraph() {
        compose.setContent {
            AppTheme {
                val controller = rememberNavController()
                nav = controller
                val snackbars = remember { SnackbarHostState() }
                CompositionLocalProvider(LocalSnackbarHostState provides snackbars) {
                    Box {
                        AppNavHost(controller)
                        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("screen-Today").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Opens Focus the way the chip on Today and a task's Focus button do. */
    private fun openFocus() {
        compose.runOnUiThread { nav.openTab(Destination.Focus) }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * What he will actually do with the junk session in his database: open Focus, bin the row, leave.
     *
     * Back pops the Focus entry, and the entry owns the ViewModel - so an undo held in one is gone
     * while the row has already left the table. The offer has to outlive the entry, and be there
     * again when he comes back inside the window.
     */
    @Test fun anUndoOutlivesBackOutOfTheFocusEntry() {
        val before = closedSession()
        showGraph()
        openFocus()

        compose.onNodeWithTag("focus-past-discard-${before.id}").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(undo).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("the row must leave the table at once", emptyList<FocusSessionEntity>(), rows())

        Espresso.pressBack()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("screen-FocusStart").fetchSemanticsNodes().isEmpty()
        }
        openFocus()

        compose.waitUntil(5_000) { compose.onAllNodesWithText(undo).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(undo).performClick()

        compose.waitUntil(5_000) { rows().size == 1 }
        assertEquals("not the row it was", before, rows().single())
    }
}
