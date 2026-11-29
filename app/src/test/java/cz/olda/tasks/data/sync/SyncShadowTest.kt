package cz.olda.tasks.data.sync

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shadow: the last version of a task that the phone and Google agreed on, and the three-way
 * merge it makes possible.
 *
 * [aRetitleHereAndATickThereBothSurvive] and [raisingAPriorityHereIsNotAChangeAtAll] are the two
 * that this whole mechanism exists for. An earlier design detected "changed here" from the row's
 * `updatedAt`, which moves for priority, heading, recurrence and snooze — none of which Google has
 * heard of — so raising a priority on the phone would have pushed `needsAction` back up and
 * un-ticked a task Olda ticked in Gmail.
 */
class SyncShadowTest {

    private fun f(
        title: String = "t",
        notes: String = "",
        due: LocalDate? = null,
        done: Boolean = false,
        parent: String? = null,
    ) = SyncedFields(title, notes, due, done, parent)

    // --- storing it ---

    @Test
    fun aShadowSurvivesEncoding() {
        val x = f("t", "n", LocalDate.of(2026, 12, 24), true, "p")
        assertEquals(x, decodeShadow(encodeShadow(x)))
    }

    @Test
    fun aShadowWithNothingInItSurvivesEncoding() {
        val x = f()
        assertEquals(x, decodeShadow(encodeShadow(x)))
    }

    @Test
    fun czechTextSurvivesEncoding() {
        val x = f(title = "Číst při Týdenním resetu (pondělí).", notes = "⏰ 15:30\n\nPtát se…")
        assertEquals(x, decodeShadow(encodeShadow(x)))
    }

    /** A null shadow means "never agreed on", which is true of all 31 of his tasks before Task 15. */
    @Test
    fun noShadowDecodesToNothing() = assertNull(decodeShadow(null))

    @Test
    fun junkDecodesToNothingRatherThanThrowing() = assertNull(decodeShadow("{not json"))

    @Test
    fun anEmptyShadowDecodesToNothing() = assertNull(decodeShadow(""))

    // --- comparing ---

    @Test
    fun diffNamesOnlyWhatMoved() {
        val d = diff(f(title = "a", done = false), f(title = "b", done = true))
        assertTrue(d.title)
        assertTrue(d.done)
        assertFalse(d.notes)
        assertFalse(d.due)
        assertFalse(d.parent)
        assertTrue(d.any)
    }

    @Test
    fun identicalFieldsDifferInNothing() = assertFalse(diff(f(), f()).any)

    @Test
    fun aChangedDateIsANoticedChange() =
        assertTrue(diff(f(due = null), f(due = LocalDate.of(2026, 12, 24))).due)

    @Test
    fun aChangedParentIsANoticedChange() = assertTrue(diff(f(parent = null), f(parent = "p")).parent)

    // --- resolving, field by field ---

    @Test
    fun aChangeOnlyHereWins() =
        assertEquals("mine", merge(f(title = "mine"), f(title = "shadow"), f(title = "shadow"), localIsNewer = false).title)

    @Test
    fun aChangeOnlyThereWins() =
        assertEquals("theirs", merge(f(title = "shadow"), f(title = "theirs"), f(title = "shadow"), localIsNewer = true).title)

    @Test
    fun aChangeOnBothSidesGoesToTheNewer() {
        assertEquals("mine", merge(f(title = "mine"), f(title = "theirs"), f(title = "shadow"), localIsNewer = true).title)
        assertEquals("theirs", merge(f(title = "mine"), f(title = "theirs"), f(title = "shadow"), localIsNewer = false).title)
    }

    @Test
    fun nothingChangedOnEitherSideStaysAsItIs() =
        assertEquals(f(title = "same"), merge(f(title = "same"), f(title = "same"), f(title = "same"), localIsNewer = true))

    @Test
    fun withNoShadowTheNewerSideWinsOutright() {
        assertEquals("theirs", merge(f(title = "mine"), f(title = "theirs"), null, localIsNewer = false).title)
        assertEquals("mine", merge(f(title = "mine"), f(title = "theirs"), null, localIsNewer = true).title)
    }

    /**
     * Review Focus 2. He retitles a task on the phone and ticks it off in Gmail. Whole-task
     * resolution throws one of those away; per field keeps both.
     */
    @Test
    fun aRetitleHereAndATickThereBothSurvive() {
        val shadow = f(title = "old", done = false)
        val merged = merge(f(title = "new", done = false), f(title = "old", done = true), shadow, localIsNewer = true)
        assertEquals("new", merged.title)
        assertTrue("the tick from Gmail must survive a local retitle", merged.done)
    }

    /**
     * Review Focus 2, the other half. A priority change does not move any of the five fields, so
     * the shadow still matches on both sides and the tick simply comes down. This is the case the
     * timestamp design got wrong.
     */
    @Test
    fun raisingAPriorityHereIsNotAChangeAtAll() {
        val agreed = f(title = "Zavolat zubaři", done = false)
        // Priority lives nowhere in SyncedFields, so "local" is unchanged from the shadow.
        assertFalse("a priority change must not look like a local change", diff(agreed, agreed).any)
        val merged = merge(agreed, f(title = "Zavolat zubaři", done = true), agreed, localIsNewer = true)
        assertTrue("so the tick wins even though the phone changed more recently", merged.done)
    }

    @Test
    fun eachFieldIsResolvedOnItsOwn() {
        val shadow = f(title = "ot", notes = "on", due = null, done = false)
        val local = f(title = "nt", notes = "on", due = LocalDate.of(2026, 12, 24), done = false)
        val remote = f(title = "ot", notes = "nn", due = null, done = true)
        val merged = merge(local, remote, shadow, localIsNewer = false)
        assertEquals("changed here only", "nt", merged.title)
        assertEquals("changed there only", "nn", merged.notes)
        assertEquals("changed here only", LocalDate.of(2026, 12, 24), merged.due)
        assertTrue("changed there only", merged.done)
    }
}
