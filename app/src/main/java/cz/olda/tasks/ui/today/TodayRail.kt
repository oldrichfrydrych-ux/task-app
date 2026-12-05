package cz.olda.tasks.ui.today

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cz.olda.tasks.ui.components.RailCentre

/** How far the line stops short of the first row's top and the last row's bottom. */
internal val RailInset = 22.dp

private val RailThickness = 2.dp

/**
 * The line the List view's rows hang off, drawn behind them: an open ring is filled with the page
 * colour, which is what stops the line showing through the middle of a circle.
 *
 * Its span is read in the draw phase from the list's own layout - the first row's top to the last
 * row's bottom, both pulled in by [RailInset] and clamped to what is on screen - so scrolling
 * redraws the line without recomposing the screen. The node is as big as the list, because the tag
 * is on the box that *draws* the rail rather than on the painted line itself; what the line
 * actually does is asked of the pixels, in `TodayScreenTest`.
 *
 * [RailInset] is measured from the top of the body's *content*, which is why the body's own
 * leading gap is an item of its own rather than the first section's `gapAbove`: an item's offset
 * includes its own top padding, so a gap living on that section would put the line that much too
 * high - up through the heading above it.
 */
@Composable
internal fun TodayRail(listState: LazyListState, alpha: Float) {
    val colour = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val inset = with(density) { RailInset.toPx() }
    val centre = with(density) { (SideMargin + RailCentre - RailThickness / 2).toPx() }
    val thickness = with(density) { RailThickness.toPx() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .testTag("today-rail")
            .drawBehind {
                val rows = listState.layoutInfo.visibleItemsInfo.filter { it.key.isRailItem() }
                val first = rows.firstOrNull() ?: return@drawBehind
                val last = rows.last()
                val top = (first.offset + inset).coerceAtLeast(0f)
                val bottom = (last.offset + last.size - inset).coerceAtMost(size.height)
                if (bottom > top) {
                    drawRect(
                        color = colour,
                        topLeft = Offset(centre, top),
                        size = Size(thickness, bottom - top),
                    )
                }
            },
    )
}

/** The List view's own sections, which are what the rail spans - and not the hidden repeats. */
private val RailSections = setOf("overdue", "beforeNow", "afterNow", "anytime")

private fun Any?.isRailItem(): Boolean =
    this is String && (this == "today/now" || substringBefore('/') in RailSections)
