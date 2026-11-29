package cz.olda.tasks.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import cz.olda.tasks.R

/**
 * A length said the way Olda would say it: "45 min", "1 h", "1 h 30".
 *
 * Deliberately not "90 min" past the hour — the Day view writes these on blocks an hour or two
 * tall, and "1 h 30" is read at a glance where "90 min" has to be converted.
 *
 * It lives in `ui/components` rather than beside the length picker because four packages use it:
 * the picker, the quick-add chip, the glance line and the grid's free slots. It had been in
 * `ui/task`, so `ui/today` and `ui/quickadd` were importing from a sibling screen's package.
 *
 * **This overload takes its templates** so it is plain Kotlin: `stringResource` is `@Composable`,
 * and a `formatLength` that fetched its own strings could not be called from a unit test — which
 * is how its test ended up running on a phone. The composable overload below fetches them.
 */
internal fun formatLength(
    minutes: Int,
    minutesOnly: String,
    wholeHours: String,
    hoursAndMinutes: String,
): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> minutesOnly.format(rest)
        rest == 0 -> wholeHours.format(hours)
        else -> hoursAndMinutes.format(hours, rest)
    }
}

/** The same, reading the three templates from resources. Every screen calls this one. */
@Composable
fun formatLength(minutes: Int): String = formatLength(
    minutes = minutes,
    minutesOnly = stringResource(R.string.length_minutes),
    wholeHours = stringResource(R.string.length_hours),
    hoursAndMinutes = stringResource(R.string.length_hours_minutes),
)
