package cz.olda.tasks.data.parser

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
 * stranded in the title — which, since bare `na hodinu` is not a length, would lose the phrase
 * entirely. [durationCandidates] offers them all and resolution keeps the longest at a start, but
 * ordering them here means the shorter one never even has a chance at a different start.
 */
private val hourAndAHalf = wordPattern("$FOR\\s+(?:hodinu|hodinku)\\s+a\\s+pul|for\\s+an?\\s+hour\\s+and\\s+a\\s+half")

private val halfAnHour = wordPattern("$FOR\\s+pul\\s+hodiny|for\\s+half\\s+an\\s+hour")

private val numberedMinutes =
    wordPattern("$FOR\\s+(\\d{1,3})\\s*(?:minut[yu]?|minuta|min|minutes|minute|mins)")

private val numberedHours =
    wordPattern("$FOR\\s+(\\d{1,2})\\s*(?:hodiny|hodin|hodinu|hours|hour|hrs|hr)")

/** English only: `for an hour`, `for two hours`. Czech needs a digit or *pul*. */
private val writtenHours =
    wordPattern("for\\s+(${englishNumbers.keys.joinToString("|")})\\s+(?:hours|hour)")

/**
 * A length, in minutes. Lengths claim no day and no time: `psat na 2 hodiny` says how long, not
 * when, so [Candidate.date] and [Candidate.minute] stay null and `zitra ve 3 porada na hodinu a
 * pul` keeps both the clock and the length.
 */
internal fun durationCandidates(folded: String): List<Candidate> =
    hourAndAHalf.candidates(folded) { 90 } +
        halfAnHour.candidates(folded) { 30 } +
        numberedMinutes.candidates(folded) { groups -> groups[1].toIntOrNull()?.takeIf { it > 0 } } +
        numberedHours.candidates(folded) { groups ->
            groups[1].toIntOrNull()?.takeIf { it > 0 }?.times(60)
        } +
        writtenHours.candidates(folded) { groups -> englishNumbers[groups[1]]?.times(60) }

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
