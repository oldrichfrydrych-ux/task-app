package cz.olda.tasks.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.ui.components.EmptyStateText
import cz.olda.tasks.ui.components.rememberFoldingRows
import cz.olda.tasks.ui.components.rememberRowGestures
import cz.olda.tasks.ui.components.rememberTimeColumn
import cz.olda.tasks.ui.components.taskListSection

/** A search field and the open tasks whose title or notes match it. */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onOpenTask: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gestures = rememberRowGestures(viewModel)
    // The field keeps its own text so typing never waits on the database; the ViewModel follows it.
    var text by rememberSaveable { mutableStateOf(state.query) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text) { viewModel.setQuery(text) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen-Search")
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("search-back")) {
                Icon(AppIcons.Back, contentDescription = stringResource(R.string.back))
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // The results already follow the text as it is typed, so the key only has to put the keyboard away.
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                trailingIcon = {
                    if (text.isNotEmpty()) {
                        IconButton(onClick = { text = "" }, modifier = Modifier.testTag("search-clear")) {
                            Icon(AppIcons.Clear, contentDescription = stringResource(R.string.search_clear))
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus)
                    .testTag("search-field"),
            )
        }
        // Both of these have to be called here rather than inside the list: a lazy builder block
        // is not a composable scope, so neither `remember` is available down there.
        val rows = rememberFoldingRows(state.results)
        val timeColumn = rememberTimeColumn(rows.rows, showDate = true)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // Every query starts at the top. A remembered index means nothing once the whole
            // result set has changed, and the usual `rememberLazyListState` would hand the next
            // query whatever position the last one was left at.
            state = remember(state.query) { LazyListState() },
        ) {
            taskListSection(
                section = "search",
                title = null,
                rows = rows,
                timeColumn = timeColumn,
                onToggleDone = gestures.complete,
                onClick = onOpenTask,
                showDate = true,
                gestures = gestures,
            )
            // Only once the results for what is typed have arrived, so it never flashes mid-typing.
            if (text.isNotBlank() && state.query == text && state.results.isEmpty()) {
                item(key = "search/empty") {
                    EmptyStateText(
                        text = stringResource(R.string.search_no_results),
                        modifier = Modifier.testTag("search-no-results"),
                    )
                }
            }
        }
    }
}
