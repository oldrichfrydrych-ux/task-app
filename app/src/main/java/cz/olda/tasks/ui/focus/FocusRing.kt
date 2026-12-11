package cz.olda.tasks.ui.focus

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.focus.RingState

private val RingSize = 236.dp
private val RingStroke = 12.dp

/**
 * The ring: a track, and over it a sweep from twelve o'clock clockwise.
 *
 * It draws whatever [ring] says and does not know whether that is a Pomodoro round, a stopwatch or
 * a break. A fraction of zero draws the bare track, which is also what a task with no planned
 * length gets. Past the plan ([RingState.overPlan]) the sweep becomes the whole ring in the "now
 * line" shade, which the theme calls `tertiary`: a colour that already means "this is late".
 * [content] sits in the middle.
 */
@Composable
fun FocusRing(
    ring: RingState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val sweep = MaterialTheme.colorScheme.primary
    val over = MaterialTheme.colorScheme.tertiary
    val fraction = ring.fraction.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .size(RingSize)
            .testTag("focus-ring")
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(RingSize)) {
            val stroke = RingStroke.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(inset, inset)
            if (ring.overPlan) {
                drawArc(over, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                return@Canvas
            }
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (fraction > 0f) {
                drawArc(
                    sweep, -90f, 360f * fraction, false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        content()
    }
}
