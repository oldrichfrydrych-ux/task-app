package cz.olda.tasks.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.LocalBottomBarColors
import cz.olda.tasks.ui.theme.ThemePalette

/**
 * Today, small enough to fit on a card: the paper, a week strip with the ink pill on the chosen
 * day, two rail rows with their rings, the now line, and the floating bar with its accent button.
 *
 * It takes every colour from [AppTheme], which it wraps itself in, so it cannot drift away from
 * the app the way a hand-copied set of hex values would. It draws bars rather than words: the
 * shapes carry the look, and inventing task titles for a thumbnail would mean inventing strings.
 *
 * The rings are the theme's own accent and quiet ink, not list colours — a list's colour is
 * Olda's and no theme touches it, so showing one here would promise something untrue.
 */
@Composable
fun ThemePreview(palette: ThemePalette, darkMode: Boolean, modifier: Modifier = Modifier) {
    AppTheme(palette = palette, darkTheme = darkMode) {
        val colours = MaterialTheme.colorScheme
        val bar = LocalBottomBarColors.current
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(colours.background)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Bar(width = 34.dp, height = 7.dp, color = colours.onBackground)
            WeekStrip(ink = colours.onBackground, paper = colours.background, quiet = colours.onSurfaceVariant)
            Bar(width = 64.dp, height = 3.dp, color = colours.primary)
            RailRow(ring = colours.primary, paper = colours.background, text = colours.onBackground)
            NowLine(colours.secondary)
            RailRow(ring = colours.onSurfaceVariant, paper = colours.background, text = colours.onSurfaceVariant)
            BottomPill(container = bar.container, pill = bar.selectedPill, icon = bar.onUnselected, add = bar.addButton)
        }
    }
}

@Composable
private fun WeekStrip(ink: Color, paper: Color, quiet: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(7) { index ->
            val chosen = index == 4
            Box(
                modifier = Modifier
                    .size(width = 9.dp, height = 11.dp)
                    .clip(CircleShape)
                    .background(if (chosen) ink else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Bar(width = 4.dp, height = 2.dp, color = if (chosen) paper else quiet)
            }
        }
    }
}

@Composable
private fun RailRow(ring: Color, paper: Color, text: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(paper)
                .border(2.dp, ring, CircleShape),
        )
        Bar(width = 46.dp, height = 4.dp, color = text)
    }
}

@Composable
private fun NowLine(color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Bar(width = 10.dp, height = 2.dp, color = color)
        Box(Modifier.fillMaxWidth().height(1.dp).background(color))
    }
}

@Composable
private fun BottomPill(container: Color, pill: Color, icon: Color, add: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(pill))
            repeat(2) { Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(icon)) }
        }
        Box(Modifier.size(11.dp).clip(CircleShape).background(add))
    }
}

@Composable
private fun Bar(width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, color: Color) {
    Box(Modifier.width(width).height(height).clip(CircleShape).background(color))
}
