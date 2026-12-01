package cz.olda.tasks.ui.task

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The corner every card on the task page is drawn with.
 *
 * Said here rather than read from `MaterialTheme.shapes`, because the app has never given Material
 * a shape scale and so every Material surface in it still draws Material's own corners. Giving the
 * whole app its shapes is a separate piece of work, already planned as Task 2 of
 * `docs/superpowers/plans/2026-12-01-add-task-sheet.md`; until that lands, this page says its own
 * corner out loud rather than inherit one it does not want. `docs/design.md`, Look: "Cards have
 * 16-22 px corners".
 */
internal val DetailCardCorner = 18.dp

/** Between a card's edge and its content. */
internal val DetailCardPadding = 14.dp

/** Between one card and the next. */
internal val DetailGap = 12.dp

/** Between the cards and the edge of the screen. */
internal val DetailPageMargin = 16.dp

/** The smallest a tappable row may be, which is above the spec's 44px floor for touch targets. */
internal val DetailRowHeight = 56.dp

/** The corner of the tap area inside a row, so a pressed row is a rounded shape, not a band. */
internal val DetailRowCorner = 12.dp

/**
 * One card on the task page.
 *
 * Flat on purpose - no shadow, no tonal elevation. The theme's `surface` already sits a shade
 * apart from its `background` in all six themes, which is how every other card in the app stands
 * off the page; a shadow under a full-width card reads as a seam rather than as a card.
 */
@Composable
internal fun DetailCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(DetailCardCorner),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

/**
 * The hairline between two rows of the same card, inset so it never touches the card's corners.
 *
 * It is the theme's own line colour - the same one the Today rail and the Day grid are drawn in -
 * so a card of rows reads as part of the same drawing as the rest of the app.
 */
@Composable
internal fun DetailRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = DetailCardPadding),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
