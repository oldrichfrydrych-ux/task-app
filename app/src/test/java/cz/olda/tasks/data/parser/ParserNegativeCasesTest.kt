package cz.olda.tasks.data.parser

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Appendix A of the design doc: Olda's own live task titles, read from a database backup on
 * 27 Nov. None of them may gain a date, a time, a list, a tag, a priority or a repeat, and
 * none may lose a word. This is the backstop every pattern family is added against — an
 * over-eager pattern shows up here first.
 */
class ParserNegativeCasesTest {

    private val realTitles = listOf(
        "Číst při Týdenním resetu (pondělí).",
        "Koupit zimní kabát",
        "Napsat na ekonomku",
        "Odevzdat Martině dokumentaci AUI",
        "Opravit Fluxus automatizace",
        "Udělat auditní scrapper",
        "Vyzkoušet facebook MUSE",
        "Vyzkoušet speech stuff s ai",
        "Fluxus: export PDF reportu",
        "Aplikace na tvorbu formulářů.",
        "Alea, Více rolí?",
        "Penzijní spoření",
        "napsat katce Kobušové -",
        "Zastav se pro přítomný okamžik.",
        "- I have no enemies, even if the enemy is myself.",
    )

    private val lists = listOf("Inbox", "☀️Osobní", "🌊Práce", "🎓Škola", "🧊Someday")

    /** A Friday, 16:30 — late enough that a bare afternoon time has already gone. */
    private val now = LocalDateTime.of(2026, 11, 27, 16, 30)

    @Test
    fun hisRealTitlesComeOutUntouched() {
        realTitles.forEach { title ->
            assertEquals(title, ParsedInput(title = title), parseQuickAdd(title, now, lists))
        }
    }

    /**
     * Olda's call on 29 November: drop the vague forms. *Hodina* is two words in one — an hour and
     * a lesson — so a bare `na hodinu` would eat words out of ordinary Czech. Every Czech length
     * that stayed carries a number or *pul*.
     */
    @Test
    fun bareNaHodinuIsNotALength() {
        val parsed = parseQuickAdd("jít na hodinu klavíru", now, lists)
        assertNull(parsed.durationMinutes)
        assertEquals("jít na hodinu klavíru", parsed.title)
    }

    @Test
    fun naInsideAnOrdinaryTitleIsLeftAlone() {
        listOf(
            "Zavolat na úřad",
            "koupit na víkend",
            "přesunout na hodinu H",
            "pohlídat děti na hodinu",
            "jít na hodinu dřív",
            // "hodin" is the genitive plural Czech uses from five up, and it is exactly the
            // appointment form: "na 10 hodin" is "at ten o'clock", never "for ten hours".
            "Objednat se na 10 hodin",
            "Zubař na 8 hodin",
            "Zapsat se na 12 hodin",
            "přesunout na 9 hodin",
            // Ambiguous in the same way, and the spec's accepted table never lists it.
            "zapsat se na 1 hodinu",
            // The abbreviation and the decimals need `na` in front to be a length at all.
            "objednat 2 h masáž",
            // Written Czech says a clock time with `h` too, so the abbreviation is bound to the
            // same 2-4 as the spelled-out form.
            "Objednat se na 10 h",
            "Sraz na 18 h",
            "Schůzka na 14 h",
            "koupit 1,5 kg mouky",
            "přečíst 2 a půl kapitoly",
        ).forEach { line ->
            val parsed = parseQuickAdd(line, now, lists)
            assertNull(line, parsed.durationMinutes)
            assertEquals(line, parsed.title)
        }
    }

    /** A number on its own is a number. Only `na`/`for` in front of it makes it a length. */
    @Test
    fun aBareNumberIsNotALength() {
        assertNull(parseQuickAdd("koupit 2 rohlíky", now, lists).durationMinutes)
        assertNull(parseQuickAdd("45 minut cvicit", now, lists).durationMinutes)
    }

    @Test
    fun aLongPastedLineIsNotMangledOrSlow() {
        val pasted = realTitles.joinToString("\n").repeat(20)
        assertEquals(
            pasted.replace(Regex("\\s+"), " ").trim(),
            parseQuickAdd(pasted, now, lists).title,
        )
    }
}
