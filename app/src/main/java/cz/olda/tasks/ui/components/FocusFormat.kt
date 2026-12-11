package cz.olda.tasks.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R

/**
 * Focused time said as a length ("45 min", "1 h 20"), whole minutes rounded down.
 *
 * Under a minute it says so instead of "0 min": a session that was really worked deserves better
 * than a nought, and rounding it up to one minute would be a small lie.
 */
@Composable
fun formatFocusTime(millis: Long): String {
    val minutes = (millis / 60_000L).toInt()
    return if (minutes == 0) stringResource(R.string.focus_under_a_minute) else formatLength(minutes)
}
