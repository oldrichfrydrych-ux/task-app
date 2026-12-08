package cz.olda.tasks.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.olda.tasks.data.stats.ListShare
import cz.olda.tasks.ui.theme.parseHex

/** The bar is a shape, not a row of numbers, so it stays thin. */
val SplitBarHeight = 8.dp

/**
 * One thin bar split by list colour, each segment weighted by its share.
 *
 * Two screens draw it: Today's glance splits the day's open tasks, and the statistics screen
 * splits a period's completions. They are the same picture at two scales, so they are one
 * component — a second copy is how the two would drift apart on colour, corner or height.
 *
 * The bar is drawn rather than written, so it carries a description listing the shares: what a
 * test reads here is what a screen reader reads.
 */
@Composable
fun SplitBar(shares: List<ListShare>, modifier: Modifier = Modifier) {
    if (shares.isEmpty()) return
    val fallback = MaterialTheme.colorScheme.onSurfaceVariant
    val description = shares.joinToString(", ") { "${it.name} ${it.count}" }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(SplitBarHeight)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        shares.forEach { share ->
            Box(
                modifier = Modifier
                    .weight(share.count.toFloat())
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(SplitBarHeight / 2))
                    .background(parseHex(share.colorHex) ?: fallback),
            )
        }
    }
}
