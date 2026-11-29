package cz.olda.tasks.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The one sync trigger Olda can see. One wrapper, so four screens gain the gesture without four
 * copies of the plumbing.
 */
@RunWith(AndroidJUnit4::class)
class SyncRefreshBoxTest {

    @get:Rule
    val compose = createComposeRule()

    private var asks = 0

    private fun box(refreshing: Boolean) {
        compose.setContent {
            AppTheme {
                SyncRefreshBox(
                    refreshing = refreshing,
                    onRefresh = { asks++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // A scrollable child, because that is what the four screens put inside it and
                    // because the pull gesture arrives through nested scroll: wrapped round a
                    // plain Box, nothing would ever reach it.
                    LazyColumn(Modifier.fillMaxSize().testTag("content")) {
                        items((1..20).toList()) { Text("Zavolat zubaři $it") }
                    }
                }
            }
        }
    }

    @Test
    fun pullingDownAsksForASync() {
        box(refreshing = false)

        compose.onNodeWithTag("sync-refresh").performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals("a pull must ask for one sync", 1, asks)
    }

    @Test
    fun itStillShowsItsContentWhileRefreshing() {
        box(refreshing = true)

        compose.onNodeWithTag("content").assertIsDisplayed()
    }

    @Test
    fun itShowsItsContentWhenIdleToo() {
        box(refreshing = false)

        compose.onNodeWithTag("content").assertIsDisplayed()
    }

    /** The box is what the four screens wrap their lists in, so it has to be findable. */
    @Test
    fun theBoxIsThere() {
        box(refreshing = false)

        compose.onNodeWithTag("sync-refresh").assertIsDisplayed()
    }
}
