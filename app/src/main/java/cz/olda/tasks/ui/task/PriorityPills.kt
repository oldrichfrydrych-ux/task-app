package cz.olda.tasks.ui.task

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.priorityColor
import cz.olda.tasks.ui.theme.priorityTextColor

/** The four priorities, in the order the spec names them: p1 is the urgent one. */
private val Priorities = listOf(
    1 to R.string.priority_1,
    2 to R.string.priority_2,
    3 to R.string.priority_3,
    4 to R.string.priority_4,
)

/** How much of its colour a chosen pill is filled with. Enough to read as chosen, not as a block. */
private const val ChosenFill = 0.18f

/** How strong an unchosen pill's edge is, so four pills read as four colours, not four buttons. */
private const val UnchosenEdge = 0.40f

/** A pill's dot: small enough to be a mark beside a word, big enough to have a colour. */
private val DotSize = 10.dp

/**
 * The four priorities, each wearing its own colour.
 *
 * This is the part Olda asked for by name. Until now the priority was four stock `FilterChip`s -
 * identical grey outlines with "High", "Medium", "Low", "None" in them - on a page that is the
 * only place in the app where a priority is **set**, while every task row in the app already
 * draws that same priority as a coloured bar. The colour existed; this screen was the one that
 * did not use it.
 *
 * Each pill carries a dot in its priority's colour, chosen or not, so all four colours are legible
 * at a glance and the choice is a tint and a heavier edge rather than a colour appearing out of
 * nowhere. The dot stays its own node ([tag] `task-priority-dot-N`) because a colour is the one
 * thing about this screen that can only be checked by sampling a pixel.
 *
 * p4 has no colour of its own - `docs/design.md`: "p4 no colour (secondary text)" - so it wears
 * the page's quiet text instead, which is exactly what a task row does with it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PriorityPills(
    priority: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = DetailCardPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.priority),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Wrapping, not a sideways scroll and not a fixed Row: four pills with Czech or a large
        // font do not fit a narrow phone, and a pill off the edge of the screen cannot be chosen.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Priorities.forEach { (value, label) ->
                PriorityPill(
                    value = value,
                    label = stringResource(label),
                    chosen = priority == value,
                    onClick = { onChange(value) },
                )
            }
        }
    }
}

@Composable
private fun PriorityPill(
    value: Int,
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    val mark = priorityColor(value) ?: MaterialTheme.colorScheme.onSurfaceVariant
    val ink = priorityTextColor(value) ?: MaterialTheme.colorScheme.onSurfaceVariant
    // Colour, so an effects spring: critically damped, because an overshoot in a colour is a
    // flicker rather than a bounce.
    val fill by animateColorAsState(
        targetValue = if (chosen) mark.copy(alpha = ChosenFill) else Color.Transparent,
        animationSpec = AppMotion.effects(),
        label = "task-priority-$value-fill",
    )
    val edge by animateColorAsState(
        targetValue = if (chosen) mark else mark.copy(alpha = UnchosenEdge),
        animationSpec = AppMotion.effects(),
        label = "task-priority-$value-edge",
    )
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(fill)
            .border(if (chosen) 2.dp else 1.dp, edge, CircleShape)
            .selectable(selected = chosen, onClick = onClick)
            // Fully round and at least 44px, as `docs/design.md` asks of every button.
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("task-priority-$value"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(DotSize)
                .clip(CircleShape)
                .background(mark)
                .testTag("task-priority-dot-$value"),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (chosen) FontWeight.ExtraBold else FontWeight.Medium,
            ),
            color = ink,
            maxLines = 1,
        )
    }
}
