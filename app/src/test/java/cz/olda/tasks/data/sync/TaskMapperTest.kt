package cz.olda.tasks.data.sync

import cz.olda.tasks.data.entity.TaskEntity
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The translation between a task row and a Google task, and the five fields that are the only ones
 * this phase ever writes on either side.
 *
 * The date tests are the sharp ones: Google returns a due date as an RFC 3339 timestamp at
 * midnight UTC, and Prague is always ahead of UTC, so reading it as an instant lands a day early.
 */
class TaskMapperTest {

    private val base = TaskEntity(id = 1, title = "t", titleNormalised = "t", notesNormalised = "", listId = 1)

    private fun fields(
        title: String = "t",
        notes: String = "",
        due: LocalDate? = null,
        done: Boolean = false,
        parentGoogleId: String? = null,
    ) = SyncedFields(title, notes, due, done, parentGoogleId)

    // --- the date, both ways ---

    @Test
    fun googlesDueDateIsALocalDateAndNeverAnInstant() =
        assertEquals(
            LocalDate.of(2026, 12, 24),
            syncedFieldsOf(GoogleTask(due = "2026-12-24T00:00:00.000Z")).due,
        )

    @Test
    fun ourDueDateGoesUpAsMidnightUtc() =
        assertEquals("2026-12-24T00:00:00.000Z", toGoogleTask(fields(due = LocalDate.of(2026, 12, 24))).due)

    @Test
    fun noDateIsNoDate() = assertNull(syncedFieldsOf(GoogleTask(due = null)).due)

    @Test
    fun aMalformedDueDateIsNoDateRatherThanACrash() = assertNull(syncedFieldsOf(GoogleTask(due = "soon")).due)

    @Test
    fun aDateRoundTripsThroughGoogleUnchanged() {
        val day = LocalDate.of(2026, 12, 24)
        assertEquals(day, syncedFieldsOf(toGoogleTask(fields(due = day))).due)
    }

    // --- the time of day, which lives in the notes ---

    @Test
    fun theTimeOfDayRidesInTheNotes() =
        assertEquals(
            "⏰ 15:30\n\nabc",
            syncedFieldsOf(base.copy(notes = "abc", dueMinute = 930), parentGoogleId = null).notes,
        )

    @Test
    fun theTimeOfDayComesBackOutOfTheNotes() {
        val applied = applyTo(base, syncedFieldsOf(GoogleTask(title = "t", notes = "⏰ 15:30\n\nabc")), null, now = 5)
        assertEquals(930, applied.dueMinute)
        assertEquals("abc", applied.notes)
    }

    /**
     * A typo in a `⏰` line he edited in Gmail must not delete the reminder. The spec is explicit:
     * an unparseable line stays in the notes and the time **is not touched**.
     */
    @Test
    fun anUnreadableTimeLineLeavesTheTimeAlone() {
        val applied = applyTo(
            base.copy(dueMinute = 930),
            syncedFieldsOf(GoogleTask(title = "t", notes = "⏰ 25:99\n\nabc")),
            null,
            now = 5,
        )
        assertEquals("the reminder must survive his typo", 930, applied.dueMinute)
        assertEquals("⏰ 25:99\n\nabc", applied.notes)
    }

    /** A task with no time and a typo'd line is still a task with no time. */
    @Test
    fun anUnreadableTimeLineOnATaskWithNoTimeChangesNothing() =
        assertNull(applyTo(base, syncedFieldsOf(GoogleTask(title = "t", notes = "⏰ nope")), null, now = 5).dueMinute)

    /** Clearing the line deliberately still clears the time — that is the desktop's only way. */
    @Test
    fun applyingAClearedNotesLineClearsTheTime() {
        val applied = applyTo(base.copy(dueMinute = 930), syncedFieldsOf(GoogleTask(title = "t", notes = "")), null, now = 5)
        assertNull(applied.dueMinute)
    }

    // --- done ---

    @Test
    fun doneMapsBothWays() {
        assertTrue(syncedFieldsOf(GoogleTask(status = STATUS_DONE)).done)
        assertFalse(syncedFieldsOf(GoogleTask(status = STATUS_OPEN)).done)
        assertEquals(STATUS_DONE, toGoogleTask(fields(done = true)).status)
        assertEquals(STATUS_OPEN, toGoogleTask(fields(done = false)).status)
    }

    @Test
    fun anAbsentStatusIsOpen() = assertFalse(syncedFieldsOf(GoogleTask(status = null)).done)

    // --- Google's ceilings ---

    @Test
    fun aLongTitleIsCutForGoogle() =
        assertEquals(
            GOOGLE_TITLE_LIMIT,
            toGoogleTask(fields(title = "x".repeat(GOOGLE_TITLE_LIMIT + 10))).title!!.length,
        )

    @Test
    fun anOrdinaryTitleIsNotTouched() = assertEquals("Zavolat zubaři", toGoogleTask(fields(title = "Zavolat zubaři")).title)

    // --- what a pull may and may not change ---

    @Test
    fun applyingTouchesOnlyTheFiveSyncedColumns() {
        val rich = base.copy(
            notes = "old",
            priority = 1,
            headingId = 7,
            recurrence = "FREQ=DAILY",
            snoozedUntil = 99,
            durationMinutes = 30,
            goalId = 3,
            dueMinute = 600,
            position = 4,
        )
        val applied = applyTo(rich, syncedFieldsOf(GoogleTask(title = "new", notes = "fresh")), null, now = 5)
        assertEquals("new", applied.title)
        assertEquals("fresh", applied.notes)
        assertEquals("priority is ours", 1, applied.priority)
        assertEquals("the heading is ours", 7L, applied.headingId)
        assertEquals("the repeat rule is ours", "FREQ=DAILY", applied.recurrence)
        assertEquals("the snooze is ours", 99L, applied.snoozedUntil)
        assertEquals("the duration is ours", 30, applied.durationMinutes)
        assertEquals("the goal is ours", 3L, applied.goalId)
        assertEquals("the order is ours", 4, applied.position)
    }

    @Test
    fun applyingRewritesTheNormalisedColumnsSoSearchKeepsWorking() {
        val applied = applyTo(
            base,
            syncedFieldsOf(GoogleTask(title = "Zavolat Zubaři", notes = "Příští týden")),
            null,
            now = 5,
        )
        assertEquals("zavolat zubari", applied.titleNormalised)
        assertEquals("pristi tyden", applied.notesNormalised)
    }

    @Test
    fun applyingStampsTheChangeAsLocalSoTheRowLooksEdited() =
        assertEquals(5L, applyTo(base, syncedFieldsOf(GoogleTask(title = "new")), null, now = 5).updatedAt)

    @Test
    fun applyingSetsTheParentItIsGiven() =
        assertEquals(42L, applyTo(base, syncedFieldsOf(GoogleTask(title = "t", parent = "p1")), 42L, now = 5).parentTaskId)

    // --- the whole round trip ---

    @Test
    fun aTaskAndItsGoogleFormRoundTrip() {
        val task = base.copy(title = "Zavolat zubaři", notes = "abc", dueDate = 20785, dueMinute = 930, done = false)
        val up = syncedFieldsOf(task, parentGoogleId = "p1")
        assertEquals(up, syncedFieldsOf(toGoogleTask(up).copy(parent = "p1")))
    }

    @Test
    fun aTaskWithNothingSetRoundTrips() {
        val up = syncedFieldsOf(base, parentGoogleId = null)
        assertEquals(up, syncedFieldsOf(toGoogleTask(up)))
    }

    /** `parent` and `position` are output-only in Google, so a body must never carry them. */
    @Test
    fun aBodyNeverCarriesParentOrPosition() {
        val body = toGoogleTask(fields(parentGoogleId = "p1"))
        assertNull("parent is output-only; the move call sets it", body.parent)
        assertNull("position is output-only", body.position)
    }

    /**
     * Critical: the client serialises with `explicitNulls = false`, so a null `due` would be left
     * out of the body entirely and Google's patch semantics would keep the old date. Clearing a
     * date has to be an explicit null on the wire, or the date comes back on the next pull.
     */
    @Test
    fun clearingADateIsAnExplicitNullOnTheWireAndNotAnOmission() {
        val body = patchBodyFor(fields(due = null))
        assertTrue("the key must be present: $body", body.contains("\"due\""))
        assertTrue("and explicitly null: $body", body.contains("\"due\":null"))
    }

    @Test
    fun aDateThatIsSetIsSentAsItsDate() =
        assertTrue(patchBodyFor(fields(due = LocalDate.of(2026, 12, 24))).contains("2026-12-24T00:00:00.000Z"))

    @Test
    fun aPatchBodyStillOmitsTheFieldsItMustNotSend() {
        val body = patchBodyFor(fields(parentGoogleId = "p1"))
        assertFalse("parent is output-only", body.contains("parent"))
        assertFalse("position is output-only", body.contains("position"))
    }

    @Test
    fun aBodyNeverCarriesAnIdOrTheReadOnlyFlags() {
        val body = toGoogleTask(fields())
        assertNull(body.id)
        assertNull(body.updated)
        assertNull(body.hidden)
    }

    // --- the completion time, which the statistics screen counts by ---

    @Test
    fun aGoogleCompletionTimeBecomesMillis() {
        assertEquals(1796116463000L, completedAtMillis("2026-12-01T09:14:23.000Z"))
    }

    @Test
    fun anOffsetIsHonouredNotIgnored() {
        assertEquals(
            completedAtMillis("2026-12-01T09:14:23Z"),
            completedAtMillis("2026-12-01T10:14:23+01:00"),
        )
    }

    @Test
    fun nothingUsableIsNull() {
        assertNull(completedAtMillis(null))
        assertNull(completedAtMillis(""))
        assertNull(completedAtMillis("yesterday"))
    }
}
