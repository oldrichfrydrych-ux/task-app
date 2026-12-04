package cz.olda.tasks.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.components.SwipeAction
import cz.olda.tasks.ui.components.SwipeMapping
import cz.olda.tasks.ui.components.SwipeSide

/**
 * Which action each side of a task row carries.
 *
 * Two rows rather than a segmented row per side: five choices will not fit across a phone, and the
 * thing Olda needs to see at a glance is what each side holds *now* - so each row says that, and
 * opens the five choices only when he asks.
 *
 * Picking the action the other side already holds swaps them, which is `withPick`'s business, not
 * this screen's. This reports the pick and draws whatever comes back.
 */
@Composable
fun GestureSection(
    mapping: SwipeMapping,
    onPick: (SwipeSide, SwipeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // One picker open at a time, the way the colour rows do it: two lists of five stacked would
    // push the rest of Settings off the bottom of the screen.
    var open by rememberSaveable { mutableStateOf<SwipeSide?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.settings_gestures), style = MaterialTheme.typography.titleMedium)
        SwipeSide.entries.forEach { side ->
            GestureRow(
                side = side,
                action = mapping.on(side),
                expanded = open == side,
                onToggle = { open = if (open == side) null else side },
                onPick = { picked ->
                    onPick(side, picked)
                    open = null
                },
            )
        }
    }
}

/** One side: its name, the action it holds, and - when tapped - the five it could hold. */
@Composable
private fun GestureRow(
    side: SwipeSide,
    action: SwipeAction,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (SwipeAction) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onToggle)
                .testTag("gesture-row-$side"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(side.label), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(action.settingsLabel),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            Column(modifier = Modifier.testTag("gesture-picker-$side")) {
                SwipeAction.entries.forEach { choice ->
                    val chosen = choice == action
                    Text(
                        text = stringResource(choice.settingsLabel),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (chosen) FontWeight.Bold else null,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPick(choice) }
                            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp)
                            .testTag("gesture-pick-$side-${choice.stored}"),
                    )
                }
            }
        }
    }
}

/** The side's own words. Kept here, not in the enum: `SwipeSide` is Phase 8 code. */
private val SwipeSide.label: Int
    get() = when (this) {
        SwipeSide.Right -> R.string.gesture_swipe_right
        SwipeSide.Left -> R.string.gesture_swipe_left
    }

/**
 * The action's name as a row of Settings says it - sentence case, the same words the long-press
 * sheet uses, because a menu and a setting naming the same thing differently is two things.
 */
private val SwipeAction.settingsLabel: Int
    get() = when (this) {
        SwipeAction.Done -> R.string.row_actions_done
        SwipeAction.Tomorrow -> R.string.row_actions_tomorrow
        SwipeAction.Reschedule -> R.string.row_actions_reschedule
        SwipeAction.Delete -> R.string.row_actions_delete
        SwipeAction.None -> R.string.gesture_none
    }
