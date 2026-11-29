package cz.olda.tasks.data.parser

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * How long a task takes, typed into the line: `zavolat na urad na 30 minut`.
 *
 * Every Czech form here carries an explicit quantity — a number or *pul* — because Olda dropped
 * the vague ones on 29 November. `ParserNegativeCasesTest` guards that decision from the other
 * side; this class only checks that what stayed works.
 */
class DurationPatternsTest {

    private val lists = listOf("Inbox", "☀️Osobní", "🌊Práce", "🎓Škola", "🧊Someday")

    /** A Friday, 16:30 — nothing here depends on it, but the parser needs a clock. */
    private val now = LocalDateTime.of(2026, 11, 27, 16, 30)

    private fun lengthOf(input: String) = parseQuickAdd(input, now, lists).durationMinutes

    private fun parse(input: String) = parseQuickAdd(input, now, lists)

    @Test
    fun minutesInCzech() {
        assertEquals(45, lengthOf("zavolat na 45 minut"))
        assertEquals(45, lengthOf("zavolat na 45 min"))
        assertEquals(20, lengthOf("zavolat na 20 minut"))
        assertEquals(5, lengthOf("zavolat na 5 minut"))
        assertEquals(90, lengthOf("zavolat na 90 minut"))
    }

    @Test
    fun hoursInCzech() {
        assertEquals(120, lengthOf("psat na 2 hodiny"))
        assertEquals(180, lengthOf("psat na 3 hodiny"))
        assertEquals(240, lengthOf("psat na 4 hodiny"))
    }

    @Test
    fun halvesInCzech() {
        assertEquals(30, lengthOf("psat na pul hodiny"))
        assertEquals(90, lengthOf("psat na hodinu a pul"))
    }

    @Test
    fun withoutDiacritics() {
        assertEquals(lengthOf("psat na pul hodiny"), lengthOf("psát na půl hodiny"))
        assertEquals(lengthOf("psat na hodinu a pul"), lengthOf("psát na hodinu a půl"))
        assertEquals(45, lengthOf("psát na 45 minut"))
    }

    /**
     * `na hodinu a pul` has to beat the shorter reading. Were it matched as `na hodinu` first, the
     * length would be 60 and `a pul` would be left stranded in the title — and bare `na hodinu`
     * is not a length at all, so the whole phrase would be lost.
     */
    @Test
    fun theLongestFormWins() {
        val parsed = parse("psat na hodinu a pul")
        assertEquals(90, parsed.durationMinutes)
        assertEquals("psat", parsed.title)
    }

    @Test
    fun minutesInEnglish() {
        assertEquals(45, lengthOf("call the office for 45 minutes"))
        assertEquals(45, lengthOf("call the office for 45 min"))
        assertEquals(15, lengthOf("call the office for 15 minutes"))
    }

    @Test
    fun hoursInEnglish() {
        assertEquals(60, lengthOf("write for an hour"))
        assertEquals(120, lengthOf("write for two hours"))
        assertEquals(120, lengthOf("write for 2 hours"))
        assertEquals(180, lengthOf("write for three hours"))
    }

    @Test
    fun halfAnHourInEnglish() {
        assertEquals(30, lengthOf("write for half an hour"))
    }

    @Test
    fun theLengthIsTakenOutOfTheTitle() {
        assertEquals("Zavolat na úřad", parse("Zavolat na úřad na 30 minut").title)
        assertEquals("Call the office", parse("Call the office for 30 minutes").title)
    }

    /** The length is a token like every other, so the field can highlight it. */
    @Test
    fun theLengthIsAToken() {
        val parsed = parse("Zavolat na úřad na 30 minut")
        val token = parsed.tokens.single { it.kind == TokenKind.DURATION }
        assertEquals("na 30 minut", token.text)
    }

    /** A length says nothing about the day, so it must not quietly set one. */
    @Test
    fun aLengthAloneSetsNoDayAndNoTime() {
        val parsed = parse("psat na 2 hodiny")
        assertEquals(null, parsed.dueDate)
        assertEquals(null, parsed.dueMinute)
    }

    /** The one line that has to carry both: the time wins the clock, the length stays a length. */
    @Test
    fun aTimeAndALengthLiveTogether() {
        val parsed = parse("zitra ve 3 porada na hodinu a pul")
        assertEquals(15 * 60, parsed.dueMinute)
        assertEquals(90, parsed.durationMinutes)
        assertEquals("porada", parsed.title)
    }
}
