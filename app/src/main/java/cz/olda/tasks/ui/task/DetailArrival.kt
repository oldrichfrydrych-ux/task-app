package cz.olda.tasks.ui.task

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import kotlinx.coroutines.delay

/** How far below its place a card starts. */
private val Rise = 14.dp

/** How long each card waits behind the one above it. */
private const val StepMs = 45L

/**
 * How far the card at [index] has arrived: 0 to 1, overshooting 1 by a hair on the way.
 *
 * The page used to fade in as one block - a single `alpha` over everything under the header. That
 * hid the instant Room answered, which was its job, but it said nothing about the page: eight
 * things appeared at the same moment and the eye had nowhere to start. Now each card rises into
 * place a beat after the one above it, top to bottom, so the page reads itself out in the order it
 * is meant to be read.
 *
 * A spring, as `docs/design.md` asks: "movement uses spring physics, so it settles naturally and
 * the next touch can interrupt it midway". [AppMotion.fastSpatial] is under-damped, so a card
 * passes its resting place by a hair and comes back, rather than "sliding politely from A to B".
 * The last card starts at four times [StepMs], which keeps the whole page inside the spec's
 * 200-350ms for a transition.
 *
 * With the phone's animations off this returns 1 at once and starts no coroutine, so there is
 * nothing left running for a test or a tap to wait on.
 */
@Composable
internal fun arrivalOf(index: Int): Float {
    if (!LocalAnimationsEnabled.current) return 1f
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(index) {
        delay(index * StepMs)
        started = true
    }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = AppMotion.fastSpatial(),
        label = "task-detail-arrival-$index",
    )
    return progress
}

/**
 * Draws a card at [progress] of its arrival: risen from [Rise] below, faded in.
 *
 * A draw step and nothing else. The card is composed, measured, laid out and tappable from the
 * first frame it exists - which is what keeps the page's own purpose unblocked, and what lets the
 * page's tests stay honest, since a `graphicsLayer` is invisible to the semantics tree.
 *
 * Alpha is clamped because the spring overshoots past 1 deliberately, and an alpha above 1 is not
 * a brighter card, it is undefined.
 */
@Composable
internal fun Modifier.arriving(progress: Float): Modifier {
    val rise = with(LocalDensity.current) { Rise.toPx() }
    return this.graphicsLayer {
        alpha = progress.coerceIn(0f, 1f)
        translationY = (1f - progress) * rise
    }
}
