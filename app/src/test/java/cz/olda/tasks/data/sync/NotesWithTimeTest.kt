package cz.olda.tasks.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one place a due time crosses into Google and back, because Google's `due` is a date and
 * discards the time of day outright.
 *
 * [composingThenParsingIsTheIdentity] is the test that matters most here: if composing and parsing
 * are not inverses, his notes come back subtly different every time Google's copy changes.
 */
class NotesWithTimeTest {

    // --- composing, on the way up ---

    @Test
    fun aTimeBecomesTheFirstLine() =
        assertEquals("⏰ 15:30\n\nPtát se na tu fakturu.", composeNotes("Ptát se na tu fakturu.", 930))

    @Test
    fun noTimeLeavesTheNotesAlone() =
        assertEquals("Ptát se na tu fakturu.", composeNotes("Ptát se na tu fakturu.", null))

    @Test
    fun aTimeWithNoNotesIsJustTheLine() = assertEquals("⏰ 15:30", composeNotes("", 930))

    @Test
    fun noTimeAndNoNotesIsEmpty() = assertEquals("", composeNotes("", null))

    /** Always two digits, so the line it writes is the line it can read back. */
    @Test
    fun theHourIsAlwaysTwoDigits() = assertEquals("⏰ 08:05", composeNotes("", 485))

    @Test
    fun midnightComposesAsARealTime() = assertEquals("⏰ 00:00", composeNotes("", 0))

    /** Blank is not empty: whitespace he typed is notes, and must survive the trip. */
    @Test
    fun whitespaceNotesAreStillNotes() = assertEquals("⏰ 15:30\n\n  ", composeNotes("  ", 930))

    // --- parsing, on the way down ---

    @Test
    fun theLineIsReadBackOut() =
        assertEquals(
            NotesAndTime("Ptát se na tu fakturu.", 930),
            parseNotes("⏰ 15:30\n\nPtát se na tu fakturu."),
        )

    /** Midnight is a time Olda can have set, not a missing one. */
    @Test
    fun midnightIsATimeAndNotAMissingOne() = assertEquals(NotesAndTime("", 0), parseNotes("⏰ 00:00"))

    @Test
    fun aSingleDigitHourTypedByHandIsAccepted() = assertEquals(NotesAndTime("", 570), parseNotes("⏰ 9:30"))

    @Test
    fun theLastMinuteOfTheDayIsATime() = assertEquals(NotesAndTime("", 1439), parseNotes("⏰ 23:59"))

    /** A typo in his notes must never silently move a reminder. */
    @Test
    fun anUnparseableLineStaysInTheNotes() =
        assertEquals(NotesAndTime("⏰ 25:99\n\nabc", null), parseNotes("⏰ 25:99\n\nabc"))

    /**
     * The other half of that promise, and the half [anUnparseableLineStaysInTheNotes] cannot make:
     * a null `dueMinute` is also what "no time line at all" returns, so the caller cannot tell a
     * typo from a deliberate clearing without being told. It must be able to, or mistyping the
     * line in Gmail deletes the reminder.
     */
    @Test
    fun anUnreadableMarkIsReportedSoTheTimeCanBeLeftAlone() {
        assertTrue(hasUnreadableTimeLine("⏰ 25:99\n\nabc"))
        assertTrue(hasUnreadableTimeLine("⏰ tomorrow"))
        assertTrue(hasUnreadableTimeLine("⏰"))
    }

    @Test
    fun ordinaryNotesHaveNoUnreadableMark() {
        assertFalse(hasUnreadableTimeLine("abc"))
        assertFalse(hasUnreadableTimeLine(""))
        assertFalse(hasUnreadableTimeLine(null))
        assertFalse("a readable line is not an unreadable one", hasUnreadableTimeLine("⏰ 15:30\n\nabc"))
        assertFalse("and one further down is just notes", hasUnreadableTimeLine("abc\n⏰ nope"))
    }

    @Test
    fun anHourPastTwentyThreeIsNotATime() = assertEquals(NotesAndTime("⏰ 24:00", null), parseNotes("⏰ 24:00"))

    @Test
    fun wordsAfterTheMarkStayInTheNotes() = assertEquals(NotesAndTime("⏰ tomorrow", null), parseNotes("⏰ tomorrow"))

    @Test
    fun onlyTheFirstLineCounts() =
        assertEquals(NotesAndTime("abc\n\n⏰ 15:30", null), parseNotes("abc\n\n⏰ 15:30"))

    @Test
    fun aSecondLineFurtherDownIsLeftWhereItIs() =
        assertEquals(NotesAndTime("abc\n⏰ 09:00", 930), parseNotes("⏰ 15:30\n\nabc\n⏰ 09:00"))

    @Test
    fun nullNotesAreEmptyNotes() = assertEquals(NotesAndTime("", null), parseNotes(null))

    @Test
    fun emptyNotesAreEmptyNotes() = assertEquals(NotesAndTime("", null), parseNotes(""))

    /** Exactly one blank line is consumed, so notes that begin with blank lines keep them. */
    @Test
    fun onlyOneBlankLineBelongsToTheTimeLine() =
        assertEquals(NotesAndTime("\n\nabc", 930), parseNotes("⏰ 15:30\n\n\n\nabc"))

    // --- the property that matters more than any other in this phase ---

    @Test
    fun composingThenParsingIsTheIdentity() {
        val notes = listOf("", "abc", "a\nb", "\n\nabc", "abc\n", "  ", "abc\n\n⏰ 09:00", "⏰ nope", "Ptát se…")
        val minutes = listOf(null, 0, 1, 485, 930, 1439)
        for (n in notes) {
            for (m in minutes) {
                assertEquals(
                    "notes=${n.replace("\n", "\\n")} minute=$m",
                    NotesAndTime(n, m),
                    parseNotes(composeNotes(n, m)),
                )
            }
        }
    }

    /**
     * The one input the identity above excludes, and it is deliberate rather than a gap.
     *
     * If Olda types a `⏰ HH:MM` line as the first line of his own notes and the task has no time,
     * the trip adopts it as the time. That is the same affordance the spec gives him on the
     * computer — "editing that line moves the time" — so doing it on the phone too is consistent,
     * and the shadow stops it from causing a rewrite loop: Google's copy matches what was pushed,
     * so no later sync sees a change.
     */
    @Test
    fun aTimeLineHeTypedHimselfIsAdoptedAsTheTime() =
        assertEquals(NotesAndTime("", 540), parseNotes(composeNotes("⏰ 09:00", null)))

    // --- Google's 8192-character ceiling ---

    @Test
    fun theLineSurvivesAndTheNotesAreCutAtTheLimit() {
        val composed = composeNotes("x".repeat(GOOGLE_NOTES_LIMIT), 930)
        assertEquals(GOOGLE_NOTES_LIMIT, composed.length)
        assertTrue("the time line must be what survives", composed.startsWith("⏰ 15:30\n\n"))
        assertEquals(930, parseNotes(composed).dueMinute)
    }

    @Test
    fun notesAloneAreCutAtTheLimit() =
        assertEquals(GOOGLE_NOTES_LIMIT, composeNotes("x".repeat(GOOGLE_NOTES_LIMIT + 10), null).length)

    @Test
    fun notesThatAlreadyFitAreNotTouched() {
        val fits = "x".repeat(GOOGLE_NOTES_LIMIT - 9)
        assertEquals(GOOGLE_NOTES_LIMIT, composeNotes(fits, 930).length)
        assertEquals(fits, parseNotes(composeNotes(fits, 930)).notes)
    }
}
