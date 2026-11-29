package cz.olda.tasks.ui.today.day

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.day.FreeSlot
import cz.olda.tasks.ui.components.formatLength

/**
 * A gap in the day: dashed, labelled with how long it is, and saying what it is for.
 *
 * Gaps are first-class here — a free slot is a labelled, droppable thing and not blank space,
 * which is what makes the grid a thing you move tasks around in rather than a picture of one. A
 * gap shorter than a quarter of an hour never reaches this: the layout drops it, because a slot
 * too small to hit is a worse promise than none.
 */
@Composable
fun FreeSlotBand(slot: FreeSlot, lit: Boolean = false, modifier: Modifier = Modifier) {
    val outline = if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val dashes = remember { PathEffect.dashPathEffect(floatArrayOf(DASH_ON, DASH_OFF), 0f) }

    Box(
        modifier = modifier
            .padding(end = 2.dp, bottom = 1.dp)
            .drawBehind {
                if (lit) drawRoundRect(color = outline.copy(alpha = 0.12f), cornerRadius = CornerRadius(8.dp.toPx()))
                drawRoundRect(
                    color = outline,
                    size = Size(size.width, size.height),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(width = if (lit) 2.dp.toPx() else 1.dp.toPx(), pathEffect = dashes),
                )
            }
            // One object, not two labels: a screen reader should say "Free · 2 h 30, drop a task
            // here" in one breath, which is also what a slot *is*.
            .semantics(mergeDescendants = true) {}
            .testTag(if (lit) "grid-slot-${slot.startMinute}-lit" else "grid-slot-${slot.startMinute}"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.grid_slot_label, formatLength(slot.lengthMinutes)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.grid_slot_drop),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

private const val DASH_ON = 8f
private const val DASH_OFF = 6f
