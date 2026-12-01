package cz.olda.tasks.ui.task

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.components.RingTouchTarget
import cz.olda.tasks.ui.components.TaskRing
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.priorityColor

/** The priority stripe's width: a mark down the card's edge, not a band. */
private val StripeWidth = 5.dp

/**
 * What the task says, on one card: its ring, its title, its note, and its priority down the edge.
 *
 * The title and the note used to be two stock `OutlinedTextField`s stacked with a 16dp gap - two
 * bordered boxes with Material's own corners, one of them carrying a floating "Notes" label. On a
 * page of white cards they were the two things that looked bolted on. Here they are plain text on
 * one card, which is also what the add-task sheet is being rebuilt as, so the page you write a
 * task on and the page you read it on are the same shape.
 *
 * **The priority stripe** is the second half of what Olda asked for. It is drawn rather than laid
 * out - `drawBehind` across the content's measured height - because a stripe laid out beside the
 * content needs an intrinsic measurement that a text field does not promise to answer, and
 * because a stripe that is 5dp wide when there is a priority and 0 when there is not would shift
 * the whole card sideways the moment he taps a pill. It is always there; p4, which the spec gives
 * no colour, draws it in the card's own colour, so it glides out rather than vanishing.
 *
 * The card carries the test tag, because the one thing here a machine can only check by sampling
 * a pixel is the stripe's colour, and a drawn stripe has no node of its own to sample.
 */
@Composable
internal fun TaskHeadCard(
    task: TaskEntity,
    listColor: Color,
    title: String,
    onTitleChange: (String) -> Unit,
    notes: String,
    onNotesChange: (String) -> Unit,
    onToggleDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val card = MaterialTheme.colorScheme.surface
    val stripe by animateColorAsState(
        targetValue = priorityColor(task.priority) ?: card,
        animationSpec = AppMotion.effects(),
        label = "task-priority-stripe",
    )
    DetailCard(modifier = modifier.testTag("task-head-card")) {
        Column(
            modifier = Modifier
                .drawBehind { drawRect(color = stripe, size = Size(StripeWidth.toPx(), size.height)) }
                .padding(start = 6.dp, end = DetailCardPadding, top = 4.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                TaskRing(
                    done = task.done,
                    color = listColor,
                    onToggle = onToggleDone,
                    modifier = Modifier.testTag("task-done"),
                    ringModifier = Modifier.testTag("task-done-ring"),
                    holeColor = card,
                )
                TitleField(
                    value = title,
                    onChange = onTitleChange,
                    done = task.done,
                    // The ring's touch target is 48dp tall; this drops the first line of the
                    // title onto the ring's own centre line rather than above it.
                    modifier = Modifier.weight(1f).padding(top = 13.dp),
                )
            }
            NoteField(
                value = notes,
                onChange = onNotesChange,
                // Lined up under the title, not under the ring.
                modifier = Modifier.padding(start = RingTouchTarget),
            )
        }
    }
}

/**
 * The title, as text on the card rather than in a box.
 *
 * A blank title is never written to the database - the stored one stays until a real one is typed -
 * and the old field said so with Material's `isError`, which drew a red border. There is no border
 * now, so the hint says it instead: it is the page's error colour while the field is empty, and
 * the one thing on the card that is not in the app's ink.
 */
@Composable
private fun TitleField(
    value: String,
    onChange: (String) -> Unit,
    done: Boolean,
    modifier: Modifier = Modifier,
) {
    val ink by animateColorAsState(
        targetValue = if (done) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = AppMotion.effects(),
        label = "task-title-ink",
    )
    val style = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        color = ink,
        textDecoration = if (done) TextDecoration.LineThrough else null,
    )
    Box(modifier = modifier) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = style,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.fillMaxWidth().testTag("task-title-field"),
        )
        if (value.isEmpty()) {
            Text(
                text = stringResource(R.string.task_title_hint),
                style = style.copy(
                    color = MaterialTheme.colorScheme.error,
                    textDecoration = null,
                ),
            )
        }
    }
}

/** The note, quieter than the title and on the same card, with room for two lines before it grows. */
@Composable
private fun NoteField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.bodyMedium.copy(
        color = MaterialTheme.colorScheme.onSurface,
    )
    Box(modifier = modifier) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = style,
            minLines = 2,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.fillMaxWidth().testTag("task-notes-field"),
        )
        if (value.isEmpty()) {
            Text(
                text = stringResource(R.string.task_notes),
                style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
    }
}
