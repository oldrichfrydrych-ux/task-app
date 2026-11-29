package cz.olda.tasks.data.parser

import kotlin.math.roundToInt

/**
 * How long a task takes: `na 45 minut`, `na hodinu a pul`, `for half an hour`.
 *
 * **Every Czech form here carries an explicit quantity — a number, or *pul*.** Olda's call on 29
 * November: drop the vague ones. *Hodina* is two words in one, an hour and a lesson, so a bare
 * `na hodinu` would have eaten words out of ordinary Czech — `jit na hodinu klaviru`, `pohlidat
 * deti na hodinu`, `presunout na hodinu H`. English keeps `for an hour`, because *hour* has no
 * second meaning to collide with; the asymmetry is in the languages, not in the rule.
 *
 * `na`/`for` in front is what turns a number into a length. Without it, `koupit 2 rohliky` is two
 * rolls, and `45 minut cvicit` is a title.
 */

/** The written English numbers worth having. Beyond four, Olda would type a digit. */
private val englishNumbers = mapOf(
    "an" to 1, "a" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
)

/** `na`, or English `for`. The preposition is part of the match, so it leaves the title with it. */
private const val FOR = "(?:na|for)"

/**
 * **Tried first**, so `na hodinu a pul` cannot be read as the shorter `na hodinu` with `a pul`
 * stranded in the title. The quantified spellings (`na 1 hodinu a pul`, `na jednu hodinu a pul`)
 * are here too: without them `na 1 hodinu` matched on its own and left `a pul` behind, which is
 * the one thing the ordering is supposed to make impossible.
 */
private val hourAndAHalf = wordPattern(
    "$FOR\\s+(?:(?:1|jednu)\\s+)?(?:hodinu|hodinku)\\s+a\\s+pul|for\\s+an?\\s+hour\\s+and\\s+a\\s+half",
)

/**
 * **Also tried before the plain hours**, so `na 2 a pul hodiny` is two and a half and not two with
 * `a pul hodiny` stranded in the title. Czech only: English says `for two and a half hours` with
 * its own word order, which nobody has asked for.
 */
private val numberAndAHalfHours = wordPattern("na\\s+(\\d{1,2})\\s+a\\s+pul\\s+hodiny")

/**
 * A decimal hour, with **each language's own separator**: Czech writes 1,5 and English 1.5, and
 * neither accepts the other's — `na 1.5 hodiny` is not Czech and `for 1,5 hours` is not English.
 * The result is snapped to five minutes, so a sixth of an hour does not become 10.000001 minutes.
 */
private val czechDecimalHours = wordPattern("na\\s+(\\d{1,2}),(\\d{1,2})\\s*hodiny")
private val englishDecimalHours =
    wordPattern("for\\s+(\\d{1,2})\\.(\\d{1,2})\\s*(?:hours|hour|hrs|hr|h)")

private val halfAnHour = wordPattern("$FOR\\s+pul\\s+hodiny|for\\s+half\\s+an\\s+hour")

/**
 * *pulhodina* written as one word, which is how Czech usually writes it.
 *
 * It carries its own quantity in the word, so it needs no number — the rule that bars a bare
 * `na hodinu` is about *hodina* being a lesson as well as an hour, and *pulhodina* is only ever a
 * length of time.
 */
private val halfHourOneWord = wordPattern("$FOR\\s+pulhodin[uy]")

/** *minut* has no clock reading — nobody says "at 45 minutes" — so any number is safe here. */
private val numberedMinutes =
    wordPattern("$FOR\\s+(\\d{1,3})\\s*(?:minut[yu]?|minuta|min|minutes|minute|mins)")

/**
 * **Czech hours are only 2, 3 and 4, with *hodiny*** — the three the spec's table lists, and the
 * only sizes whose grammar cannot also be a clock time.
 *
 * From five up Czech takes the genitive plural *hodin*, and that is exactly how it says an
 * appointment: `Objednat se na 10 hodin` is "book for ten o'clock", never "for ten hours". With
 * `hodin` in this alternation that title came out as "Objednat se" with a nonsense ten-hour
 * length — three words gone. `na 1 hodinu` is ambiguous the same way as the bare `na hodinu` Olda
 * dropped, so it is not here either; `na 1 hodinu a pul` is unambiguous and [hourAndAHalf] has it.
 */
private val czechHours = wordPattern("na\\s+([234])\\s*hodiny")

/**
 * English has no such collision — *hour* means only an hour — so any number counts, and the bare
 * `h` is safe here too.
 */
private val englishHours = wordPattern("for\\s+(\\d{1,2})\\s*(?:hours|hour|hrs|hr|h)")

/**
 * `na 2 h`, the abbreviation — **bound to 2, 3 and 4 exactly like the spelled-out form**.
 *
 * An earlier version took any number, on the reasoning that `h` is never how Czech writes a clock
 * time after *na*. It is: `Objednat se na 10 h`, `Sraz na 18 h` and `Schůzka na 14 h` are all
 * ordinary written Czech, and that version turned the first into the task "Objednat se" with a
 * ten-hour block — word for word the harm `na 10 hodin` is barred for. The day ceiling cannot
 * help, because every hour of the clock is under it.
 */
private val czechHoursAbbreviated = wordPattern("na\\s+([234])\\s*h")

/** English only: `for an hour`, `for two hours`. Czech needs a digit or *pul*. */
private val writtenHours =
    wordPattern("for\\s+(${englishNumbers.keys.joinToString("|")})\\s+(?:hours|hour)")

/**
 * A length, in minutes. Lengths claim no day and no time: `psat na 2 hodiny` says how long, not
 * when, so [Candidate.date] and [Candidate.minute] stay null and `zitra ve 3 porada na hodinu a
 * pul` keeps both the clock and the length.
 */
internal fun durationCandidates(folded: String): List<Candidate> =
    // Longest first, which reads well but carries no weight: `resolve` sorts by start then by
    // length, so list order only breaks a tie between two candidates with the *same* start and
    // length, and no two families here can produce one. What actually stops `na 2 h` matching
    // inside `na 2 hodiny` is `wordPattern`.s trailing boundary, which rejects it at the `o`.
    hourAndAHalf.candidates(folded) { 90 } +
        numberAndAHalfHours.candidates(folded) { groups -> groups[1].halfPastHours() } +
        czechDecimalHours.candidates(folded) { groups -> decimalHours(groups[1], groups[2]) } +
        englishDecimalHours.candidates(folded) { groups -> decimalHours(groups[1], groups[2]) } +
        halfAnHour.candidates(folded) { 30 } +
        halfHourOneWord.candidates(folded) { 30 } +
        numberedMinutes.candidates(folded) { groups -> groups[1].minutes(1) } +
        czechHours.candidates(folded) { groups -> groups[1].minutes(60) } +
        englishHours.candidates(folded) { groups -> groups[1].minutes(60) } +
        czechHoursAbbreviated.candidates(folded) { groups -> groups[1].minutes(60) } +
        writtenHours.candidates(folded) { groups -> englishNumbers[groups[1]]?.times(60) }

/**
 * `1` and `5` as an hour and a half, snapped to five minutes — the decimal is a fraction of an
 * hour, so `,25` is a quarter of one and `,5` is a half whatever its number of digits.
 */
private fun decimalHours(whole: String, fraction: String): Int? {
    val hours = whole.toIntOrNull() ?: return null
    val part = fraction.toIntOrNull() ?: return null
    val denominator = generateSequence(1) { it * 10 }.elementAt(fraction.length)
    val minutes = hours * 60 + (part.toFloat() / denominator * 60).roundToInt()
    val snapped = (minutes.toFloat() / 5).roundToInt() * 5
    return snapped.takeIf { it > 0 && it <= 24 * 60 }
}

/**
 * This group's number as minutes, or null if it is not a length at all.
 *
 * Nothing longer than a day: a length is drawn as a block in the Day view, and a number that
 * cannot fit in a day is a misread rather than a plan. The phrase then stays in the title, where
 * Olda can see what was not understood.
 */
private fun String.minutes(perUnit: Int): Int? =
    toIntOrNull()?.times(perUnit)?.takeIf { it > 0 && it <= 24 * 60 }

private fun Regex.candidates(folded: String, read: (List<String>) -> Int?): List<Candidate> =
    findAll(folded).mapNotNull { match ->
        val minutes = read(match.groupValues) ?: return@mapNotNull null
        Candidate(
            start = match.range.first,
            end = match.range.last + 1,
            kind = TokenKind.DURATION,
            durationMinutes = minutes,
        )
    }.toList()

/**
 * This group's number as that many hours and a half.
 *
 * The ceiling is applied **after** the half is added, not before: `na 24 a pul hodiny` is a day
 * and a half, and checking the 24 on its own let it through at 1470 minutes.
 */
private fun String.halfPastHours(): Int? =
    toIntOrNull()?.let { it * 60 + 30 }?.takeIf { it > 0 && it <= 24 * 60 }
