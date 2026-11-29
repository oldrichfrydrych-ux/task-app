package cz.olda.tasks.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import cz.olda.tasks.platform.SyncScheduling
import kotlinx.coroutines.flow.map

/**
 * Pull down to sync. One wrapper, so Today, Upcoming, Inbox and a list all gain the gesture
 * without four copies of the plumbing.
 *
 * It is the only trigger Olda can see, and after Task 15's measurement it is expected to be one of
 * the two that actually carry the phase on his phone — the hourly background run being at ColorOS's
 * mercy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.testTag("sync-refresh"),
    ) {
        content()
    }
}

/**
 * Whether a sync asked for right now is still running, straight from WorkManager.
 *
 * Read from the unique work rather than kept in a ViewModel, because the run outlives the screen:
 * he can pull, leave Today, come back, and the spinner should still be turning if it is.
 */
@Composable
fun rememberSyncInFlight(): Boolean {
    val context = LocalContext.current
    val inFlight = remember(context) {
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow(SyncScheduling.NOW_WORK_NAME)
            // RUNNING only. A failed run returns retry(), which leaves the work ENQUEUED for the
            // whole backoff — up to hours — and counting that as "refreshing" left a spinner
            // turning on all four screens until it next ran.
            .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING } }
    }.collectAsStateWithLifecycle(initialValue = false)
    return inFlight.value
}

/** The pair the four screens use: pull to ask, and spin while it runs. */
@Composable
fun SyncRefreshBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    SyncRefreshBox(
        refreshing = rememberSyncInFlight(),
        onRefresh = { SyncScheduling.enqueueNow(context) },
        modifier = modifier,
        content = content,
    )
}
