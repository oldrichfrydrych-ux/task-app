package cz.olda.tasks.ui.components

import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The due-day formatter is built once per locale and skeleton, not once per date.
 *
 * `remember` already keeps a row from re-formatting its own date, but it caches the finished
 * string, so every *new* date pays the whole price again: an ICU pattern lookup and a parsed
 * `DateTimeFormatter`. On Upcoming almost every row has a date of its own, so "every new date"
 * means every row. The pattern lookup is injected here so this can be a plain JVM test -
 * `DateFormat.getBestDateTimePattern` is Android's.
 */
class DayFormatterCacheTest {

    private fun counting(): Pair<(Locale, String) -> String, () -> Int> {
        var calls = 0
        return { _: Locale, skeleton: String -> calls++; skeleton } to { calls }
    }

    @Test
    fun theSameLocaleAndSkeletonBuildOneFormatter() {
        val cache = mutableMapOf<Pair<Locale, String>, DateTimeFormatter>()
        val (pattern, calls) = counting()

        val first = dayFormatter(Locale.UK, "d MMM", cache, pattern)
        val second = dayFormatter(Locale.UK, "d MMM", cache, pattern)

        assertSame(first, second)
        assertEquals(1, calls())
    }

    @Test
    fun aDifferentSkeletonBuildsItsOwnFormatter() {
        val cache = mutableMapOf<Pair<Locale, String>, DateTimeFormatter>()
        val (pattern, calls) = counting()

        val short = dayFormatter(Locale.UK, "d MMM", cache, pattern)
        val withYear = dayFormatter(Locale.UK, "d MMM y", cache, pattern)

        assertNotSame(short, withYear)
        assertEquals(2, calls())
    }

    @Test
    fun aDifferentLocaleBuildsItsOwnFormatter() {
        val cache = mutableMapOf<Pair<Locale, String>, DateTimeFormatter>()
        val (pattern, calls) = counting()

        val uk = dayFormatter(Locale.UK, "d MMM", cache, pattern)
        val czech = dayFormatter(Locale.forLanguageTag("cs-CZ"), "d MMM", cache, pattern)

        assertNotSame(uk, czech)
        assertEquals(2, calls())
    }

    /** The cached formatter carries its locale, so a Czech row is not formatted in English. */
    @Test
    fun theFormatterKeepsTheLocaleItWasBuiltFor() {
        val cache = mutableMapOf<Pair<Locale, String>, DateTimeFormatter>()
        val (pattern, _) = counting()

        val czech = Locale.forLanguageTag("cs-CZ")

        assertEquals(czech, dayFormatter(czech, "d MMM", cache, pattern).locale)
    }
}
