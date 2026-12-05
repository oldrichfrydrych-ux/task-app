package cz.olda.tasks.ui.components

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cz.olda.tasks.data.TaskWithList

/**
 * One section in a list of its own, for the tests that ask questions about a section rather than
 * about a screen.
 *
 * It exists because [taskListSection] is a lazy builder and cannot be called straight from
 * `setContent`: its two `remember`s have to happen above the list. Every screen does exactly this,
 * and so must a test - which is the point. There is no eager section composable any more, so these
 * tests ask their questions of the thing the app actually draws.
 */
@Composable
internal fun OneSection(
    title: String?,
    items: List<TaskWithList>,
    onToggleDone: (Long) -> Unit = {},
    onClick: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    showDate: Boolean = false,
    showList: Boolean = true,
    gestures: RowGestures? = null,
) {
    val rows = rememberFoldingRows(items)
    val timeColumn = rememberTimeColumn(rows.rows, showDate)
    LazyColumn(modifier = modifier) {
        taskListSection(
            section = "test",
            title = title,
            rows = rows,
            timeColumn = timeColumn,
            onToggleDone = onToggleDone,
            onClick = onClick,
            headerModifier = headerModifier,
            showDate = showDate,
            showList = showList,
            gestures = gestures,
        )
    }
}
