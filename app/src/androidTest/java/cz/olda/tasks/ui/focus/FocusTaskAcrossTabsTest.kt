package cz.olda.tasks.ui.focus

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.AppContainer
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.LocalSnackbarHostState
import cz.olda.tasks.ui.nav.AppNavHost
import cz.olda.tasks.ui.nav.Routes
import cz.olda.tasks.ui.nav.openTab
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The task a Focus button named, across a tab switch, in the **real graph** - which is the only
 * place this can be seen: the task travels beside the navigation in the host, not inside the
 * ViewModel a screen test would own.
 *
 * Against a container of its own, swapped into the application, so the graph's ViewModels reach a
 * database that is not Olda's.
 */
@RunWith(AndroidJUnit4::class)
class FocusTaskAcrossTabsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = context.applicationContext as TasksApplication
    private val dbName = "focus-task-tabs-test.db"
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

    /**
     * Waits for a screen, saying **which screen is there instead** when it never arrives: a bare
     * `ComposeTimeoutException` from five navigations in a row names neither the step nor the state,
     * and this test cost a round of guessing for exactly that reason.
     */
    private fun awaitTag(tag: String) {
        try {
            compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        } catch (timedOut: Throwable) {
            throw AssertionError("no '$tag' on screen:\n" + compose.onRoot().printToString(4), timedOut)
        }
    }

    /**
     * Open a task, tap Focus, glance at another tab, come back. The start face used to have forgotten the
     * task: the host cleared it in a `DisposableEffect(Unit) { onDispose { ... } }`, which a tab
     * switch runs even though the navigation entry and its ViewModel both survive, and the return
     * trip then handed `openFor(null)` back in.
     */
    @Test fun theTaskItsFocusButtonNamedSurvivesAGlanceAtAnotherTab() {
        val taskId = runBlocking {
            container.taskRepository.add(
                "Call Pavel", container.listRepository.inboxId(), null, null, 4,
            )
        }
        compose.setContent {
            AppTheme {
                val controller = rememberNavController()
                nav = controller
                CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                    AppNavHost(controller)
                }
            }
        }
        awaitTag("screen-Today")

        compose.runOnUiThread { nav.navigate(Routes.task(taskId)) }
        awaitTag("task-focus-button")
        compose.onNodeWithTag("task-focus-button").performScrollTo().performClick()
        awaitTag("screen-FocusStart")
        compose.onNodeWithTag("focus-task").assertTextEquals("Call Pavel")

        // Upcoming and not Today: Today's tab has the task's own detail saved behind it by now, and
        // the glance has to be at another tab rather than back at the task.
        compose.runOnUiThread { nav.openTab(Destination.Upcoming) }
        awaitTag("screen-Upcoming")
        compose.runOnUiThread { nav.openTab(Destination.Focus) }
        awaitTag("screen-FocusStart")

        compose.onNodeWithTag("focus-task").assertTextEquals("Call Pavel")
    }
}
