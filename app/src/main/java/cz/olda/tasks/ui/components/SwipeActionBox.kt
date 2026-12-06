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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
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
    // left fired *Přeplánovat* eight times. Cleared when a new thumb lands, and when the row
    // comes back to rest - both below.
    val latch = remember { mutableStateOf<SwipeToDismissBoxValue?>(null) }

    // One action per *gesture*, and a gesture begins when the thumb lands. The settle below is
    // the honest end of one, but it arrives about 200 ms after a vetoed *Zítra* or *Přeplánovat*
    // has let go, and a second flick the same way inside that window was swallowed whole: the
    // latch still held that direction, so `confirmValueChange` found nothing new to confirm and
    // no action fired. No pill, no movement, nothing - which reads as the app missing the touch.
    //
    // Watched on the initial pass and never consumed, so the drag itself still belongs to
    // `SwipeToDismissBox`; this only listens for the moment a new gesture starts.
    val clearTheLatchOnANewTouch = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.changedToDownIgnoreConsumed() }) latch.value = null
            }
        }
    }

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
        modifier = modifier.then(clearTheLatchOnANewTouch),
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
                        .onSizeChanged { width = it.width }
                        // Drawn only inside the gap the thumb has opened. The row has no
                        // background of its own, so without this the pill shows through it and
                        // hangs in the space while the row springs back, then disappears all at
                        // once when the state settles. Clipped, it is wiped away continuously by
                        // the returning row and there is nothing left to disappear.
                        //
                        // The offset is read here, in the draw phase, rather than taken from the
                        // one read during composition: the clip then follows the row frame by
                        // frame instead of one recomposition behind it.
                        .drawWithContent {
                            val live = runCatching { state.requireOffset() }.getOrDefault(0f)
                            val (left, right) = revealedGap(live, size.width)
                            if (right > left) {
                                clipRect(left = left, right = right) { this@drawWithContent.drawContent() }
                            }
                        },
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
 * The slice of the row the thumb has opened, as `left to right` in pixels.
 *
 * A swipe to the right opens the gap at the left edge, a swipe to the left at the right edge, and
 * a row back in its place opens nothing. Never wider than the row itself, so a row carried off
 * the edge does not ask for a clip beyond its own bounds.
 *
 * Geometry only, and deliberately not measurement: the pill is still measured against the whole
 * row, so the word inside it is laid out once, whole, and then revealed - rather than being
 * measured into a sliver and broken mid-way as the gap narrows.
 */
internal fun revealedGap(offset: Float, width: Float): Pair<Float, Float> {
    val open = abs(offset).coerceIn(0f, width)
    return when {
        open == 0f -> 0f to 0f
        offset > 0f -> 0f to open
        else -> (width - open) to width
    }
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
            imageVector = action.glyph(),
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

/** Which side of the row a dismiss direction is, in this app's own words. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SwipeMapping.forDirection(value: SwipeToDismissBoxValue): SwipeAction? = when (value) {
    SwipeToDismissBoxValue.StartToEnd -> on(SwipeSide.Right)
    SwipeToDismissBoxValue.EndToStart -> on(SwipeSide.Left)
    SwipeToDismissBoxValue.Settled -> null
}
