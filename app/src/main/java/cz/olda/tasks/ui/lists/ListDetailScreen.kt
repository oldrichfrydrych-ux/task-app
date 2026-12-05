package cz.olda.tasks.ui.lists

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.ui.components.SyncRefreshBox
import cz.olda.tasks.ui.components.EmptyStateText
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import cz.olda.tasks.ui.components.ConfirmDeleteDialog
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.ui.components.rememberFoldingRows
import cz.olda.tasks.ui.components.rememberRowGestures
import cz.olda.tasks.ui.components.rememberTimeColumn
import cz.olda.tasks.ui.components.taskListSection

/** One list: its loose tasks first, then each heading with the tasks filed under it. */
@Composable
fun ListDetailScreen(
    viewModel: ListDetailViewModel,
    onOpenTask: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gestures = rememberRowGestures(viewModel)
    val complete = gestures.complete
    var addingHeading by rememberSaveable { mutableStateOf(false) }
    var deletingHeadingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var renamingHeadingId by rememberSaveable { mutableStateOf<Long?>(null) }

    // Pull down to sync, like the other three task screens. The dialogs below stay outside it.
    SyncRefreshBox {
    Column(modifier = modifier.fillMaxSize().testTag("screen-ListDetail")) {
        val list = state.list
        ScreenHeader(
            title = list?.name,
            onBack = onBack,
            backModifier = Modifier.testTag("list-back"),
            titleModifier = Modifier.testTag("list-title"),
            trailing = {
                if (list != null) {
                    TextButton(onClick = { addingHeading = true }, modifier = Modifier.testTag("add-heading")) {
                        Text(stringResource(R.string.add_heading))
                    }
                }
            },
        )
        // Nothing below shows until the list has loaded, so no empty message flashes on start.
        if (state.list != null) {
            // Fades up rather than popping in behind the screen transition. A draw step, not
            // a gate: the content is laid out and tappable from the first frame it exists.
            // The branch itself only exists once the list has loaded, so the value has to be
            // flipped after the first composition; a fixed target would start already there.
            var arrived by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { arrived = true }
            val animated by animateFloatAsState(
                targetValue = if (arrived) 1f else 0f,
                animationSpec = AppMotion.fastEffects(),
                label = "list-detail-arrival",
            )
            val arrival = if (LocalAnimationsEnabled.current) animated else 1f
            // All of these have to be called here rather than inside the list: a lazy builder
            // block is not a composable scope, so no `remember` is available down there. Each
            // heading's own fold is wrapped in `key`, or adding a heading would shift every
            // section's remembered state onto its neighbour.
            val unheaded = rememberFoldingRows(state.unheaded)
            val unheadedColumn = rememberTimeColumn(unheaded.rows, showDate = true)
            val headed = state.sections.map { section ->
                key(section.heading.id) {
                    val rows = rememberFoldingRows(section.tasks)
                    Triple(section.heading, rows, rememberTimeColumn(rows.rows, showDate = true))
                }
            }
            LazyColumn(
                modifier = Modifier
                    .graphicsLayer { alpha = arrival }
                    .weight(1f),
                // What the scrolling Column carried as its own padding. On the list rather than on
                // each item because every child here wants the same side margin.
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
            ) {
                taskListSection(
                    section = "unheaded",
                    title = null,
                    rows = unheaded,
                    timeColumn = unheadedColumn,
                    onToggleDone = complete,
                    onClick = onOpenTask,
                    showDate = true,
                    showList = false,
                    gestures = gestures,
                )
                headed.forEachIndexed { index, (heading, rows, timeColumn) ->
                    item(key = "heading-${heading.id}", contentType = "heading") {
                        Row(
                            modifier = Modifier
                                // The 16.dp that `spacedBy` used to put *between* blocks, which
                                // means none above the first thing on the screen.
                                .padding(top = if (index == 0 && unheaded.isEmpty) 0.dp else 16.dp)
                                .fillMaxWidth()
                                .testTag("heading-${heading.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = heading.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("heading-title-${heading.id}"),
                            )
                            TextButton(
                                onClick = { renamingHeadingId = heading.id },
                                modifier = Modifier.testTag("heading-rename-${heading.id}"),
                            ) { Text(stringResource(R.string.rename)) }
                            TextButton(
                                onClick = { deletingHeadingId = heading.id },
                                modifier = Modifier.testTag("heading-delete-${heading.id}"),
                            ) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    taskListSection(
                        section = "heading-${heading.id}",
                        title = null,
                        rows = rows,
                        timeColumn = timeColumn,
                        onToggleDone = complete,
                        onClick = onOpenTask,
                        showDate = true,
                        showList = false,
                        gestures = gestures,
                        gapAbove = 6.dp,
                    )
                }
                if (state.unheaded.isEmpty() && state.sections.all { it.tasks.isEmpty() }) {
                    item(key = "list/empty") {
                        EmptyStateText(
                            text = stringResource(R.string.list_empty),
                            modifier = Modifier
                                // The same 16.dp `spacedBy` used to put between every pair of
                                // children, the empty text included. None when the words are the
                                // only thing on the screen, which is the usual case; a heading
                                // with nothing under it is the one that needs the clearance.
                                .padding(top = if (headed.isEmpty()) 0.dp else 16.dp)
                                .testTag("list-empty"),
                        )
                    }
                }
            }
        }
    }
    }

    if (addingHeading) {
        HeadingNameDialog(
            title = stringResource(R.string.add_heading),
            initial = "",
            onSave = { viewModel.addHeading(it); addingHeading = false },
            onDismiss = { addingHeading = false },
        )
    }
    renamingHeadingId?.let { id ->
        val current = state.sections.firstOrNull { it.heading.id == id }?.heading
        if (current == null) {
            renamingHeadingId = null
        } else {
            HeadingNameDialog(
                title = stringResource(R.string.rename_heading),
                initial = current.name,
                onSave = { viewModel.renameHeading(id, it); renamingHeadingId = null },
                onDismiss = { renamingHeadingId = null },
            )
        }
    }
    deletingHeadingId?.let { id ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.delete_heading_title),
            message = stringResource(R.string.delete_heading_keeps_tasks),
            onConfirm = { viewModel.deleteHeading(id); deletingHeadingId = null },
            onDismiss = { deletingHeadingId = null },
        )
    }
}

@Composable
private fun HeadingNameDialog(title: String, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(stringResource(R.string.heading_name_hint)) },
                singleLine = true,
                modifier = Modifier.testTag("heading-name-field"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("heading-save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
