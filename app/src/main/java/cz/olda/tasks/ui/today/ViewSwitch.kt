package cz.olda.tasks.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R

/** Both segments stay comfortably tappable, so the switch does not shrink with its labels. */
private val SegmentHeight = 40.dp

/**
 * The List / Day switch from the top right of the mockups.
 *
 * **Shown on every day, not only today.** The Day view works on whichever day the week strip
 * picks; on a day that is not today the grid simply has no now line. It used to be drawn only on
 * today because that slot also held "Back to today" — the two have stopped sharing it, which is
 * what lets the grid be reached from any day.
 *
 * The choice is remembered by the phone, as the hide-repeats choice is, so Today opens the way he
 * left it.
 */
@Composable
fun ViewSwitch(dayShown: Boolean, onShowDay: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val switchLabel = stringResource(R.string.view_switch)
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(2.dp)
            .semantics { contentDescription = switchLabel }
            .testTag("view-switch"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Segment(
            label = stringResource(R.string.view_list),
            selected = !dayShown,
            onClick = { onShowDay(false) },
            modifier = Modifier.testTag("view-list"),
        )
        Segment(
            label = stringResource(R.string.view_day),
            selected = dayShown,
            onClick = { onShowDay(true) },
            modifier = Modifier.testTag("view-day"),
        )
    }
}

/**
 * The ripple is clipped by taking the click *after* the clip, which is why it lives in here.
 *
 * Which segment is chosen is said out loud as well as drawn: it is a tab whose selected state a
 * screen reader can read, because the only other sign of it is a colour.
 */
@Composable
private fun Segment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.onBackground else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = SegmentHeight)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.background
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}
