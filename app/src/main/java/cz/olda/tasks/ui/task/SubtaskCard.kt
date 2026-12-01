package cz.olda.tasks.ui.task

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.ui.components.TaskRing
import cz.olda.tasks.ui.theme.AppMotion

/**
 * The task's subtasks and the line that adds one, on their own card.
 *
 * Each subtask gets the ring every task row in the app gets, in the parent's list colour, instead
 * of the stock `Checkbox` that used to sit here - so a subtask read on this page and the same task
 * read on Today are drawn the same way. The title is still the whole tap target that opens it,
 * which is the only route to an undated subtask.
 */
@Composable
internal fun SubtaskCard(
    subtasks: List<TaskEntity>,
    listColor: Color,
    onToggle: (Long) -> Unit,
    onOpen: (Long) -> Unit,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val card = MaterialTheme.colorScheme.surface
    DetailCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.subtasks),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = DetailCardPadding, vertical = 2.dp),
            )
            subtasks.forEach { sub ->
                SubtaskRow(
                    sub = sub,
                    listColor = listColor,
                    holeColor = card,
                    onToggle = { onToggle(sub.id) },
                    onOpen = { onOpen(sub.id) },
                )
            }
            AddSubtaskRow(onAdd = onAdd)
        }
    }
}

@Composable
private fun SubtaskRow(
    sub: TaskEntity,
    listColor: Color,
    holeColor: Color,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    // A done subtask fades back as well as striking through. The strike cannot be animated - a
    // text decoration is on or off - and on a card of four subtasks the fade is what the eye
    // reads first, so this is the part that carries the tick.
    val fade by animateFloatAsState(
        targetValue = if (sub.done) DoneFade else 1f,
        animationSpec = AppMotion.effects(),
        label = "subtask-${sub.id}-fade",
    )
    Row(
        modifier = Modifier.fillMaxWidth().testTag("subtask-${sub.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TaskRing(
            done = sub.done,
            color = listColor,
            onToggle = onToggle,
            modifier = Modifier.testTag("subtask-done-${sub.id}"),
            holeColor = holeColor,
        )
        Text(
            text = sub.title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textDecoration = if (sub.done) TextDecoration.LineThrough else null,
            // Tapping the title opens the subtask, the only way to reach an undated one.
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = fade }
                .heightIn(min = 48.dp)
                .clickable(onClick = onOpen)
                .wrapContentHeight(Alignment.CenterVertically)
                .padding(end = DetailCardPadding)
                .testTag("subtask-title-${sub.id}"),
        )
    }
}

/** How far back a done subtask fades: read as done, still readable. */
private const val DoneFade = 0.55f

/**
 * The line that adds a subtask: a well in the page's own paper colour, inside the white card.
 *
 * An `OutlinedTextField` used to sit here, the third bordered box on the page. A field a shade
 * darker than the card it sits on is how the rest of the app says "type here" without drawing a
 * border round it.
 */
@Composable
private fun AddSubtaskRow(onAdd: (String) -> Unit) {
    var newTitle by rememberSaveable { mutableStateOf("") }
    val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = DetailCardPadding, end = 4.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(DetailRowCorner))
                .background(MaterialTheme.colorScheme.background)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp)
                .wrapContentHeight(Alignment.CenterVertically),
        ) {
            BasicTextField(
                value = newTitle,
                onValueChange = { newTitle = it },
                textStyle = style,
                singleLine = true,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth().testTag("subtask-field"),
            )
            if (newTitle.isEmpty()) {
                Text(
                    text = stringResource(R.string.add_subtask_hint),
                    style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
        }
        TextButton(
            onClick = { onAdd(newTitle); newTitle = "" },
            enabled = newTitle.isNotBlank(),
            modifier = Modifier.testTag("subtask-add"),
        ) { Text(stringResource(R.string.add)) }
    }
}
