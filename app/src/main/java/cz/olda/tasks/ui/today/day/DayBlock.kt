package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.day.PlacedBlock
import cz.olda.tasks.ui.components.formatMinuteOfDay
import cz.olda.tasks.ui.theme.parseHex
import cz.olda.tasks.ui.today.DayBlockRow

/** The corner radius of a block, matching the chips and cards elsewhere. */
private val BlockCorner = 8.dp

/**
 * One task as a block on the grid: tinted and outlined in its list's colour, with its title, its
 * range and its list.
 *
 * **The range on the label is the true one**, even when the block is drawn at the floor height —
 * the picture is approximate for a short task and the text is exact, which is the right way round.
 *
 * A done task is still here, struck through and dimmed: a day with its finished work erased is not
 * a picture of the day.
 */
@Composable
fun DayBlock(
    row: DayBlockRow,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
    lifted: Boolean = false,
) {
    val task = row.task.task
    val colour = parseHex(row.task.listColorHex) ?: MaterialTheme.colorScheme.primary
    val dim = if (task.done) 0.55f else 1f

    Column(
        modifier = modifier
            .fillMaxSize()
            .shadow(if (lifted) 8.dp else 0.dp, RoundedCornerShape(BlockCorner))
            .clip(RoundedCornerShape(BlockCorner))
            .background(colour.copy(alpha = if (task.done) 0.06f else 0.12f))
            .border(1.dp, colour.copy(alpha = if (task.done) 0.3f else 0.6f), RoundedCornerShape(BlockCorner))
            .clickable { onOpenTask(task.id) }
            .padding(horizontal = 8.dp, vertical = 3.dp)
            // A lifted block answers to its own tag, so a test can see it is in the air.
            .testTag(if (lifted) "grid-block-${task.id}-lifted" else "grid-block-${task.id}"),
    ) {
        Text(
            text = task.title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim),
            textDecoration = if (task.done) TextDecoration.LineThrough else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(
                R.string.grid_block_label,
                rangeOf(row.block),
                row.task.listName,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "10:30–11:30", from the block's **true** minutes rather than its drawn ones. */
@Composable
internal fun rangeOf(block: PlacedBlock): String = stringResource(
    R.string.grid_block_range,
    formatMinuteOfDay(block.startMinute),
    formatMinuteOfDay(block.endMinute % (24 * 60)),
)

/** Kept so a preview or a test can tint without a list. */
internal val NoColour = Color.Transparent
