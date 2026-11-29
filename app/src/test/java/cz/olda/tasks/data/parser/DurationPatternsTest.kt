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

    /**
     * The quantified spellings of the same phrase. Without these, `na 1 hodinu` matched on its own
     * and left `a pul` stranded in the title — "psat a pul".
     */
    @Test
    fun anHourAndAHalfCanBeWrittenWithTheOne() {
        listOf("psat na 1 hodinu a pul", "psat na jednu hodinu a pul").forEach { line ->
            val parsed = parse(line)
            assertEquals(line, 90, parsed.durationMinutes)
            assertEquals(line, "psat", parsed.title)
        }
    }

    /**
     * Only the 2-4 forms, which is all the spec's table lists. `na 5 hodin` and up take the
     * genitive plural *hodin*, which is also how Czech says a clock time, so it is one of the
     * vague ones Olda dropped — `ParserNegativeCasesTest` guards it.
     */
    @Test
    fun onlyTheCzechFormsThatCannotMeanAClockTime() {
        assertEquals(120, lengthOf("psat na 2 hodiny"))
        assertEquals(240, lengthOf("psat na 4 hodiny"))
        assertEquals(null, lengthOf("psat na 5 hodin"))
        assertEquals(null, lengthOf("psat na 10 hodin"))
    }

    /** English has no such collision, so a digit and *hours* is a length at any size. */
    @Test
    fun englishHoursTakeAnyNumber() {
        assertEquals(300, lengthOf("write for 5 hours"))
        assertEquals(600, lengthOf("write for 10 hours"))
    }

    /**
     * **Only 2, 3 and 4, exactly like the spelled-out form.** Written Czech says a clock time this
     * way too — `Objednat se na 10 h`, `Sraz na 18 h` — so an abbreviation that took any number
     * would eat the same words `na 10 hodin` was barred for eating.
     */
    @Test
    fun theHourAbbreviation() {
        assertEquals(120, lengthOf("psat na 2 h"))
        assertEquals(120, lengthOf("psat na 2h"))
        assertEquals(180, lengthOf("psat na 3 h"))
        assertEquals(240, lengthOf("psat na 4 h"))
        assertEquals("no quantity, so not a length", null, lengthOf("psat na h"))
        assertEquals("a clock time, not a length", null, lengthOf("objednat se na 10 h"))
        assertEquals("nor this one", null, lengthOf("sraz na 18 h"))
        assertEquals("nor one o'clock", null, lengthOf("zavolat na 1 h"))
    }

    @Test
    fun halfAnHourAsOneWord() {
        assertEquals(30, lengthOf("psat na pulhodinu"))
        assertEquals(30, lengthOf("psát na půlhodinu"))
    }

    /** Review Focus 4: each language's own separator, and neither accepts the other's. */
    @Test
    fun decimalsUseEachLanguagesOwnSeparator() {
        assertEquals(90, lengthOf("psat na 1,5 hodiny"))
        assertEquals(150, lengthOf("psat na 2,5 hodiny"))
        assertEquals(90, lengthOf("write for 1.5 hours"))
        assertEquals(150, lengthOf("write for 2.5 hours"))
        assertEquals("a point is not a Czech decimal", null, lengthOf("psat na 1.5 hodiny"))
        assertEquals("a comma is not an English one", null, lengthOf("write for 1,5 hours"))
    }

    @Test
    fun aNumberAndAHalf() {
        assertEquals(150, lengthOf("psat na 2 a pul hodiny"))
        assertEquals(210, lengthOf("psat na 3 a pul hodiny"))
        assertEquals(150, lengthOf("psát na 2 a půl hodiny"))
    }

    /** Review Focus 3: the longest form wins, as it already does for `na hodinu a pul`. */
    @Test
    fun theLongestFormStillWins() {
        assertEquals("not `na 2 h` inside it", 120, lengthOf("psat na 2 hodiny"))
        assertEquals("psat", parse("psat na 2 a pul hodiny").title)
        assertEquals("still two words, not pulhodinu", 30, lengthOf("psat na pul hodiny"))
        assertEquals("psat", parse("psat na pulhodinu").title)
    }

    @Test
    fun theNewFormsRespectTheDayCeiling() {
        assertEquals(null, lengthOf("psat na 25 h"))
        assertEquals(null, lengthOf("write for 25.5 hours"))
    }

    /** Nothing longer than a day: a block that cannot fit in one is a misread, not a plan. */
    @Test
    fun aLengthLongerThanADayIsNotALength() {
        assertEquals(24 * 60, lengthOf("write for 24 hours"))
        assertEquals(null, lengthOf("write for 25 hours"))
        assertEquals(null, lengthOf("write for 99 hours"))
        assertEquals(null, lengthOf("zavolat na 9999 minut"))
        assertEquals("the phrase stays where he can see it", "write for 99 hours", parse("write for 99 hours").title)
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
