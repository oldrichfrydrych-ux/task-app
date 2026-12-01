package cz.olda.tasks.ui.task

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One fact about the task and the tap that changes it: the fact's name above, its value below.
 *
 * This is what replaced six controls that had nothing to do with each other - two full-width
 * `OutlinedButton`s for the list and the heading, two more for the date and the time, and two
 * `AssistChip`s for the repeat and the length, each with its own height, its own corner and its
 * own idea of where a label goes. One row, used six times, is the whole of "the text boxes fit
 * the app" for everything that is not typed into.
 *
 * [value] is always said, never left blank: a date that is not set reads "No date" with [unset]
 * true, which greys it. A row that said nothing when empty would leave no way to tell "no date"
 * from a row that had failed to load.
 *
 * The tap area is the label and the value together, and it is a sibling of [trailing] rather than
 * its parent - so the x that clears a repeat is its own node with its own tag, and the row's own
 * tap cannot swallow it. Its semantics are merged, so [tag] names one node that holds both the
 * label and the value.
 */
@Composable
internal fun DetailFieldRow(
    label: String,
    value: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    unset: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(DetailRowCorner))
                .clickable(onClick = onClick)
                .heightIn(min = DetailRowHeight)
                .padding(horizontal = DetailCardPadding, vertical = 8.dp)
                .semantics(mergeDescendants = true) {}
                .testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            leading?.invoke()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (unset) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}
