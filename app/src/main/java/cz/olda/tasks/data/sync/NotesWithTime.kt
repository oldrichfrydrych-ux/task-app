package cz.olda.tasks.data.sync

/** Google's ceiling on a task's notes, from its own REST reference. */
const val GOOGLE_NOTES_LIMIT = 8192

/** The clock the time line is written with, so it is recognisable at a glance in Gmail. */
const val TIME_MARK = "⏰"

/** His own notes, and the time the first line carried, if it carried one. */
data class NotesAndTime(val notes: String, val dueMinute: Int?)

/**
 * The due time of day, carried in Google's notes field, because Google has nowhere else to put it:
 * its `due` is a date and "the time portion of the timestamp is discarded when setting this field".
 *
 * The line goes **first**, not last, because Calendar and Gmail's panel truncate notes and a time
 * he cannot see might as well not be there. It is also read back out, so editing it on the computer
 * moves the time on his phone — the only way to set a due time from a desktop before Phase 8.
 */

/**
 * The notes as Google should hold them: the time line, a blank line, then his own text.
 *
 * Returns [notes] unchanged when there is no time, and the line alone when there are no notes.
 * Cuts his text, never the line, to stay inside [limit] — the line is a handful of characters and
 * is the only way a time reaches the desktop, so losing it to fit the tail of a very long note
 * would be the wrong trade.
 */
fun composeNotes(notes: String, dueMinute: Int?, limit: Int = GOOGLE_NOTES_LIMIT): String {
    if (dueMinute == null) return notes.take(limit)
    val line = "$TIME_MARK " + "%02d:%02d".format(dueMinute / 60, dueMinute % 60)
    // isEmpty and not isBlank: whitespace he typed is notes, and dropping it would break the
    // round trip for a task whose notes are a couple of spaces.
    if (notes.isEmpty()) return line
    val head = "$line\n\n"
    return head + notes.take((limit - head.length).coerceAtLeast(0))
}

/**
 * Splits Google's notes into his own text and the time its first line carried.
 *
 * Only the **first** line counts, and only when it is the mark followed by a real time of day. A
 * line that does not parse — `⏰ 25:99`, `⏰ tomorrow` — stays in the notes untouched and the time
 * is left alone, because a typo in his notes must never silently move a reminder. Exactly one blank
 * line after the time line is consumed, so notes that begin with blank lines keep them.
 *
 * Never throws: it is handed whatever is in his Google account.
 */
fun parseNotes(googleNotes: String?): NotesAndTime {
    val text = googleNotes ?: return NotesAndTime("", null)
    val firstBreak = text.indexOf('\n')
    val firstLine = if (firstBreak == -1) text else text.substring(0, firstBreak)
    val minute = minuteOf(firstLine) ?: return NotesAndTime(text, null)
    val rest = if (firstBreak == -1) "" else text.substring(firstBreak + 1).removePrefix("\n")
    return NotesAndTime(rest, minute)
}

/**
 * Whether the first line begins with the mark but is **not** a time this app can read.
 *
 * [parseNotes] cannot say this on its own: it returns a null `dueMinute` both for "there was no
 * time line" and for "there was one and it was gibberish", and those two must be handled
 * differently. Deleting the line is how Olda clears a due time from the computer; mistyping it is
 * not, and a typo that silently deleted a reminder is exactly what the spec forbids.
 */
fun hasUnreadableTimeLine(googleNotes: String?): Boolean {
    val text = googleNotes ?: return false
    val firstLine = text.substringBefore('\n')
    return firstLine.startsWith(TIME_MARK) && minuteOf(firstLine) == null
}

/** The minute of the day this line names, or null when it is not one of our time lines. */
private fun minuteOf(line: String): Int? {
    val match = TIME_LINE.matchEntire(line) ?: return null
    val hour = match.groupValues[1].toInt()
    val minute = match.groupValues[2].toInt()
    if (hour > 23 || minute > 59) return null
    return hour * 60 + minute
}

private val TIME_LINE = Regex("^$TIME_MARK\\s*(\\d{1,2}):(\\d{2})\\s*$")
