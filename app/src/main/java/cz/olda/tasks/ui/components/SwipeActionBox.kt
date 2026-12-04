package cz.olda.tasks.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.ui.theme.LocalThemeShading
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.contrastRatio
import cz.olda.tasks.ui.theme.priorityShade
import kotlin.math.abs

/** Material's own threshold, said in the spec's words: a quarter of the row, a thumb's lazy flick. */
private const val ThresholdFraction = 0.25f

/**
 * A horizontal drag on whatever [content] draws, with the pill that says what letting go will do.
 *
 * **One wrapper, two callers.** `TaskListSection` puts this around the row it already wraps in
 * `AnimatedVisibility`, and `OverdueBanner` - the only other place that draws a `TaskRow` - uses
 * it exactly the same way. Neither screen grows a gesture of its own, and neither passes the
 * mapping: this reads it from [LocalSwipeMapping], so one provider at the top of the app decides
 * for every row at once.
 *
 * Built on `SwipeToDismissBox` rather than a hand-rolled `anchoredDraggable`, which already knows
 * about the threshold, the spring back, and letting the list underneath keep its own scroll.
 *
 * What letting go does depends on the action: *Hotovo* and *Smazat* leave the row off-screen, so
 * the fold that follows has something to fold; *Zítra* and *Přeplánovat* spring the row back,
 * because the task may well still belong where it is. A side set to *Nic* is simply not enabled,
 * so the row never moves under a thumb it cannot answer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeActionBox(
    onAction: (SwipeAction) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val mapping = LocalSwipeMapping.current
    // Both are read through `rememberUpdatedState` because the state below is remembered once and
    // keeps whatever lambda it was built with: without this, changing the mapping in Settings
    // would leave every row already on screen firing the old action.
    val act by rememberUpdatedState(onAction)
    val current by rememberUpdatedState(mapping)

    // One action per gesture. `confirmValueChange` is asked again on every frame of the settling
    // animation, and a vetoed side never stops being asked - without this latch a single flick
    // left fired *Přeplánovat* eight times. Cleared below, once the row is back at rest.
    val latch = remember { mutableStateOf<SwipeToDismissBoxValue?>(null) }

    @Suppress("DEPRECATION")
    val state = rememberSwipeToDismissBoxState(
        // The veto *is* the spring back. See the ledger: `confirmValueChange` is deprecated in
        // material3 1.4.0, and the replacement (`onDismiss`) only speaks once the row has already
        // flown off - which would make a reschedule look like a delete for half a second.
        confirmValueChange = { value ->
            when (val action = current.forDirection(value)) {
                null, SwipeAction.None -> true
                else -> {
                    if (latch.value != value) {
                        latch.value = value
                        act(action)
                    }
                    action.leavesTheRowOffScreen()
                }
            }
        },
        positionalThreshold = { distance -> distance * ThresholdFraction },
    )

    // `dismissDirection` is read off the offset, so this says "the row is sitting still again" -
    // which is the only honest end of a gesture a vetoed swipe ever reaches.
    LaunchedEffect(state) {
        snapshotFlow { state.dismissDirection }
            .collect { if (it == SwipeToDismissBoxValue.Settled) latch.value = null }
    }

    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = mapping.on(SwipeSide.Right) != SwipeAction.None,
        enableDismissFromEndToStart = mapping.on(SwipeSide.Left) != SwipeAction.None,
        backgroundContent = {
            val direction = state.dismissDirection
            val action = mapping.forDirection(direction)
            if (action != null && action != SwipeAction.None) {
                var width by remember { mutableIntStateOf(0) }
                val offset = runCatching { state.requireOffset() }.getOrDefault(0f)
                // The pill is full size exactly at the threshold, so its growing *is* the signal
                // that letting go would now do something - no second "armed" state to read.
                val reach = if (width == 0) 0f else {
                    (abs(offset) / (width * ThresholdFraction)).coerceIn(0f, 1f)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { width = it.width },
                    contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                        Alignment.CenterStart
                    } else {
                        Alignment.CenterEnd
                    },
                ) {
                    SwipePill(action = action, scale = 0.62f + 0.38f * reach)
                }
            }
        },
        content = { content() },
    )
}

/**
 * The icon and the word, on a coloured chip. Drawn behind the row, so it never measures it: the
 * row keeps the height its own content asked for even when the words inside the pill are twice
 * their usual size.
 */
@Composable
private fun SwipePill(action: SwipeAction, scale: Float) {
    val fill = swipeColor(action)
    Row(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .scale(scale)
            .background(fill, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            // One label, not an icon plus a word: the pill says one thing, and TalkBack and the
            // tests should both be able to read it off the pill itself.
            .semantics(mergeDescendants = true) {}
            .testTag("swipe-pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val content = onSwipeColor(fill)
        Icon(
            imageVector = action.icon(),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(action.label()),
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/**
 * Meaning picks the colour, not the theme, with one concession to the theme: green is green
 * everywhere, but it goes through the app's own shading so Carbon gets a readable pill rather than
 * a bright one. Green is the palette's own Green, not a new colour.
 */
@Composable
private fun swipeColor(action: SwipeAction): Color = when (action) {
    SwipeAction.Done -> priorityShade(
        ListPalette.first { it.name == "Green" }.light,
        LocalThemeShading.current,
    )
    SwipeAction.Tomorrow, SwipeAction.Reschedule -> MaterialTheme.colorScheme.primary
    SwipeAction.Delete -> MaterialTheme.colorScheme.error
    SwipeAction.None -> Color.Transparent
}

/** Whichever of black and white reads better on the chip - the chip's colour is the meaning. */
private fun onSwipeColor(fill: Color): Color =
    if (contrastRatio(Color.White, fill) >= contrastRatio(Color.Black, fill)) Color.White else Color.Black

/** The row leaves the list for the two actions that take the task out of it, and springs back otherwise. */
private fun SwipeAction.leavesTheRowOffScreen(): Boolean =
    this == SwipeAction.Done || this == SwipeAction.Delete

private fun SwipeAction.label(): Int = when (this) {
    SwipeAction.Done -> R.string.swipe_done
    SwipeAction.Tomorrow -> R.string.swipe_tomorrow
    SwipeAction.Reschedule -> R.string.swipe_reschedule
    SwipeAction.Delete -> R.string.swipe_delete
    SwipeAction.None -> R.string.swipe_done
}

private fun SwipeAction.icon(): ImageVector = when (this) {
    SwipeAction.Done -> AppIcons.Check
    SwipeAction.Tomorrow -> AppIcons.Forward
    SwipeAction.Reschedule -> AppIcons.Today
    SwipeAction.Delete -> AppIcons.Delete
    SwipeAction.None -> AppIcons.Check
}

/** Which side of the row a dismiss direction is, in this app's own words. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SwipeMapping.forDirection(value: SwipeToDismissBoxValue): SwipeAction? = when (value) {
    SwipeToDismissBoxValue.StartToEnd -> on(SwipeSide.Right)
    SwipeToDismissBoxValue.EndToStart -> on(SwipeSide.Left)
    SwipeToDismissBoxValue.Settled -> null
}
