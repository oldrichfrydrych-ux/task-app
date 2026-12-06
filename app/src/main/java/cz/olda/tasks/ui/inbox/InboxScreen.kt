package cz.olda.tasks.ui.inbox

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.ui.components.SyncRefreshBox
import cz.olda.tasks.ui.components.EmptyStateText
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.components.RowGestures
import cz.olda.tasks.ui.components.rememberFoldingRows
import cz.olda.tasks.ui.components.rememberRowGestures
import cz.olda.tasks.ui.components.rememberTimeColumn
import cz.olda.tasks.ui.components.taskListSection

/** The tasks that have not been filed into a list yet. */
@Composable
fun InboxScreen(
    viewModel: InboxViewModel,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tasks by viewModel.state.collectAsStateWithLifecycle()
    val gestures = rememberRowGestures(viewModel)
    SyncRefreshBox {
        InboxContent(
            tasks = tasks,
            onToggleDone = gestures.complete,
            onOpenTask = onOpenTask,
            modifier = modifier,
            gestures = gestures,
        )
    }
}

/** The stateless body of [InboxScreen]; [tasks] is null until the first load. */
@Composable
fun InboxContent(
    tasks: List<TaskWithList>?,
    onToggleDone: (Long) -> Unit,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
    gestures: RowGestures? = null,
) {
    // Both of these have to be called here rather than inside the list: a lazy builder block is
    // not a composable scope, so neither `remember` is available down there.
    val rows = rememberFoldingRows(tasks.orEmpty())
    val timeColumn = rememberTimeColumn(rows.rows, showDate = true)

    LazyColumn(modifier = modifier.fillMaxSize().testTag("screen-Inbox")) {
        item(key = "inbox/header", contentType = "header") {
            ScreenHeader(title = stringResource(R.string.inbox), titleModifier = Modifier.testTag("inbox-header"))
        }
        taskListSection(
            section = "inbox",
            title = null,
            rows = rows,
            timeColumn = timeColumn,
            onToggleDone = onToggleDone,
            onClick = onOpenTask,
            // The side margin goes on each item, never on the list's `contentPadding`, which
            // would inset ScreenHeader as well - and it pads itself.
            itemModifier = Modifier.padding(horizontal = 20.dp),
            showDate = true,
            showList = false,
            gestures = gestures,
            gapAbove = 4.dp,
        )
        if (tasks != null && tasks.isEmpty()) {
            item(key = "inbox/empty") {
                EmptyStateText(
                    text = stringResource(R.string.inbox_empty),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        // The words are a block of their own, so they take the 16.dp that used
                        // to sit between blocks - except when nothing is above them but the
                        // header, where they take the body's own 4.dp, exactly as the first row
                        // would. A row that is still folding is still in `rows`, so the clearance
                        // holds while it collapses instead of snapping open under it.
                        .padding(top = if (rows.isEmpty) 4.dp else 16.dp)
                        .testTag("inbox-empty"),
                )
            }
        }
        // The clearance the old scrolling Column carried as its own bottom padding.
        item(key = "inbox/bottom") { Spacer(Modifier.height(12.dp)) }
    }
}
