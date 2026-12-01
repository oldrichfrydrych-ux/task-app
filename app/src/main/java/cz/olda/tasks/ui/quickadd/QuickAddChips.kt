package cz.olda.tasks.ui.quickadd

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.components.formatLength
import cz.olda.tasks.ui.components.formatMinuteOfDay
import cz.olda.tasks.ui.task.labelOf
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import cz.olda.tasks.ui.theme.parseHex
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The string for a priority from 1 (High) to 4 (None). */
@Composable
internal fun priorityLabel(priority: Int): String = stringResource(
    when (priority) {
        1 -> R.string.priority_1
        2 -> R.string.priority_2
        3 -> R.string.priority_3
        else -> R.string.priority_4
    },
)

/**
 * The chips under the quick-add field: date, time, list, priority, repeat, length, and one for
 * each tag the parser found.
 *
 * **They wrap rather than scrolling sideways.** Two sideways-scrolling rows hid whichever chips
 * did not fit, which on this screen means hiding what the app understood — the one thing the
 * chips exist to show.
 *
 * **Each chip says whether its value was said.** A value Olda typed or chose is a filled ink
 * pill; a value that is only a default is a dashed outline reading "+ Date" and so on. So what
 * the sentence achieved and what it left alone are different at a glance, and tapping a dashed
 * chip is visibly the way to fill it. [QuickAddState.said] is where that distinction is decided;
 * the sharp case is a list that fell back to Inbox, which reads as unsaid rather than claiming he
 * chose Inbox.
 *
 * The order is fixed — date, time, list, priority, repeat, length, then tags — and does not
 * depend on which values are filled, so a chip does not move out from under his thumb while he
 * types.
 *
 * A chip pops when its value changes, so a value the parser filled in while he typed is noticed.
 * With Android's "remove animations" on, the value simply changes.
 */
@Composable
fun QuickAddChips(
    state: QuickAddState,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onPickList: () -> Unit,
    onPickPriority: () -> Unit,
    onPickRepeat: () -> Unit,
    onPickLength: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val said = state.said
    val list = state.lists.firstOrNull { it.id == state.listId }

    val dateSaid = QuickAddField.Date in said
    val timeSaid = QuickAddField.Time in said
    val listSaid = QuickAddField.List in said
    val prioritySaid = QuickAddField.Priority in said
    val repeatSaid = QuickAddField.Repeat in said
    val lengthSaid = QuickAddField.Length in said

    val dateText = if (dateSaid) {
        state.dueDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)).orEmpty()
    } else {
        stringResource(R.string.chip_date_unsaid)
    }
    val timeText = if (timeSaid) {
        state.dueMinute?.let { formatMinuteOfDay(it) }.orEmpty()
    } else {
        stringResource(R.string.chip_time_unsaid)
    }
    val listText = if (listSaid) list?.name.orEmpty() else stringResource(R.string.chip_list_unsaid)
    val priorityText = if (prioritySaid) {
        stringResource(R.string.chip_priority_value, priorityLabel(state.priority))
    } else {
        stringResource(R.string.chip_priority_unsaid)
    }
    // Repeat and length share a trap: both can be *said* and still have no value to show,
    // because picking "Does not repeat" or "No length" pins the field with nothing in it. A
    // said chip is filled, and a filled chip with no words is a solid blob of ink - so each
    // needs a label for the case where he chose to have none. Any field that grows a "none"
    // option later needs the same.
    val repeatText = when {
        !repeatSaid -> stringResource(R.string.chip_repeat_unsaid)
        // His own words, not the stored rule: the rule cannot reconstruct his spelling.
        state.recurrenceText != null -> stringResource(R.string.chip_repeat_value, state.recurrenceText)
        state.recurrence != null -> stringResource(R.string.chip_repeat_value, labelOf(state.recurrence))
        else -> stringResource(R.string.chip_repeat_none)
    }
    val lengthText = if (lengthSaid) {
        state.durationMinutes
            ?.let { stringResource(R.string.chip_length_value, formatLength(it)) }
            ?: stringResource(R.string.length_chip_empty)
    } else {
        stringResource(R.string.chip_length_unsaid)
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PoppingChip(dateText, "chip-date", dateSaid, onPickDate) { Text(dateText) }
        PoppingChip(timeText, "chip-time", timeSaid, onPickTime) { Text(timeText) }
        PoppingChip(
            value = listText,
            tag = "chip-list",
            said = listSaid,
            onClick = onPickList,
            // The dot carries the list's own colour; the text stays in the chip's own colour so
            // it never depends on that colour's contrast. There is nothing to show a colour for
            // until a list has actually been said.
            dotColour = if (listSaid) list?.let { parseHex(it.colorHex) } else null,
        ) { Text(listText) }
        PoppingChip(priorityText, "chip-priority", prioritySaid, onPickPriority) { Text(priorityText) }
        // The repeat and the length chips are always here, filled or dashed, because each is how
        // its value is *set* as well as how it is read. Until Phase 3 the repeat chip appeared
        // only once a repeat had been recognised, and tapping it cleared the repeat and took the
        // chip with it, leaving nothing on screen to bring it back.
        PoppingChip(repeatText, "chip-repeat", repeatSaid, onPickRepeat) { Text(repeatText) }
        PoppingChip(lengthText, "chip-length", lengthSaid, onPickLength) { Text(lengthText) }
        state.tagNames.forEach { tag ->
            // A tag is only ever here because he typed it, so it is always said. There is no
            // "+ tag" chip: adding one by hand would need a picker the app does not have.
            PoppingChip("@$tag", "chip-tag-$tag", said = true, onClick = {}) { Text("@$tag") }
        }
    }
}

/** The dashes of an unsaid chip's border, in dp. */
private val ChipDashOn = 4.dp
private val ChipDashOff = 3.dp

/**
 * One chip, filled when its value was [said] and dashed when it was not, which pops once
 * whenever [value] changes so a parsed value announces itself.
 *
 * The provenance is also a node of its own, tagged `<tag>-said` or `<tag>-unsaid`, because a
 * test cannot see a fill or a dash — and the difference between the two is the point of this
 * task, so it needs to be assertable.
 */
@Composable
private fun PoppingChip(
    value: String,
    tag: String,
    said: Boolean,
    onClick: () -> Unit,
    dotColour: Color? = null,
    label: @Composable () -> Unit,
) {
    val animate = LocalAnimationsEnabled.current
    var popped by remember { mutableStateOf(true) }
    LaunchedEffect(value) {
        if (animate) {
            popped = false
            popped = true
        }
    }
    val scale by animateFloatAsState(
        targetValue = if (popped) 1f else 0.88f,
        animationSpec = AppMotion.fastSpatial(),
        label = "chip-pop-$tag",
    )

    val shape = MaterialTheme.shapes.small
    val dashColour = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val dashes = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(ChipDashOn.toPx(), ChipDashOff.toPx()), 0f) }
    }

    val icon: (@Composable () -> Unit)? = if (dotColour != null) {
        { Box(Modifier.size(10.dp).clip(CircleShape).background(dotColour)) }
    } else {
        null
    }

    Box(Modifier.testTag(if (said) "$tag-said" else "$tag-unsaid")) {
        AssistChip(
            onClick = onClick,
            label = label,
            leadingIcon = icon,
            shape = shape,
            // Material's own border is dropped either way: a said chip has no outline because it
            // is filled, and an unsaid one draws its own dashes below.
            border = null,
            colors = if (said) {
                AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.onBackground,
                    labelColor = MaterialTheme.colorScheme.background,
                    leadingIconContentColor = MaterialTheme.colorScheme.background,
                )
            } else {
                AssistChipDefaults.assistChipColors(
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    leadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(
                    if (said) {
                        Modifier
                    } else {
                        Modifier.drawBehind {
                            // The outline is taken from the shape the chip is actually drawn
                            // with, rather than a corner radius written again here: that figure
                            // is a theme value now and a copy of it would drift the moment the
                            // theme's own changes.
                            drawOutline(
                                outline = shape.createOutline(size, layoutDirection, this),
                                color = dashColour,
                                style = Stroke(width = 1.dp.toPx(), pathEffect = dashes),
                            )
                        }
                    },
                )
                .testTag(tag),
        )
    }
}
