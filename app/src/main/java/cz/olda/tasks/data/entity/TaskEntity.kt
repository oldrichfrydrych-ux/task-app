package cz.olda.tasks.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tasks",
    indices = [Index("listId"), Index("headingId"), Index("parentTaskId"), Index("dueDate"), Index(value = ["googleId"], unique = true)],
)
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val titleNormalised: String,
    val notesNormalised: String,
    val listId: Long,
    val headingId: Long? = null,
    val parentTaskId: Long? = null,
    /** Local epoch day, never an instant. */
    val dueDate: Long? = null,
    /** Minutes since local midnight. */
    val dueMinute: Int? = null,
    val priority: Int = 4,
    val done: Boolean = false,
    val completedAt: Long? = null,
    val position: Int = 0,
    val deletedAt: Long? = null,
    /**
     * An RRULE fragment such as `FREQ=DAILY` or `FREQ=WEEKLY;BYDAY=MO`, or null for a task that
     * does not repeat. Phase 2's parser writes it and task detail can clear it; **Phase 3 is
     * what acts on it** — creating the next task when one is ticked, the repeat icon on rows and
     * the "hide recurring" switch. The RRULE vocabulary is Google Tasks' own, so Phase 4 can
     * hand it over unchanged and Phase 3 can add UNTIL or COUNT without another migration.
     */
    val recurrence: String? = null,
    /**
     * When a snoozed reminder should ring, as epoch millis, or null when this task is not snoozed.
     *
     * Written only by the snooze path (`TaskRepository.snooze`) and deliberately **absent from
     * `TaskDao.updateEditable`'s column list**, so editing a task's title or date cannot silently
     * cancel a snooze Olda asked for. It moves the ring and never the task: `dueDate` and
     * `dueMinute` are what the task is due at, whatever this says. Phase 4 does not sync it.
     */
    val snoozedUntil: Long? = null,
    /**
     * **The last version of this task that the phone and Google agreed on**, as the JSON of its
     * five synced fields — or null when they never have, which is true of every task before the
     * first sync.
     *
     * Written only by the sync engine, and only after the call it describes has returned. It is
     * what answers both of sync's questions without comparing two clocks: the task changed here if
     * its five fields differ from this, and changed in Google if what Google holds differs from it.
     *
     * Why a shadow and not a timestamp: [updatedAt] moves when `priority`, `headingId`,
     * `recurrence` or [snoozedUntil] change, and Google has never heard of any of them. Detecting
     * local change by timestamp would let raising a priority here un-tick a task Olda ticked in
     * Gmail. See the design doc's "How one sync run works: the shadow".
     */
    val syncShadow: String? = null,
    /**
     * The id of the completion that created this occurrence, or null for a task Olda made himself.
     *
     * Phase 3 held this link in memory on `TaskRepository`, because only the on-screen undo
     * snackbar needed it. Phase 4's sync runs in another process, so it needs a column, and that
     * closes two ways of ending up with the same task twice: a completion replayed by the
     * one-minute pull overlap finds its occurrence already here and creates nothing, and un-ticking
     * a repeat in Gmail can find the occurrence to take back.
     */
    val rolledFromTaskId: Long? = null,
    /**
     * **Where this repeat's series would have been**, as a local epoch day, or null when
     * [dueDate] is the anchor — which is every task that does not repeat and every repeat that
     * has never been slipped.
     *
     * Olda's call on 4 December: a gesture moves **one occurrence** and an edit moves the series.
     * The rhythm is read off the due date (`nextOccurrence`), so without somewhere else to keep
     * the series' own day, pushing a Monday chore to Tuesday would make it a Tuesday chore for
     * good. A gesture writes this once — the day the task had before its first slip — and leaves
     * it alone on any later slip; setting a date on task detail clears it, because that is the
     * edit that decides. The occurrence a completion creates is on a true series day and so
     * carries none.
     *
     * Local only. Google Tasks has never heard of it, and neither has the shadow.
     */
    val seriesAnchor: Long? = null,
    /**
     * How long the task takes, in minutes, or null for no length. Added in version 1 against a
     * later phase and unwritten until the Day view's first half, which gives it three ways in: the
     * Length row on task detail, a typed `na 45 minut`, and the quick-add chip.
     */
    val durationMinutes: Int? = null,
    // Reserved for a later phase so it needs no migration; nothing writes this yet.
    val goalId: Long? = null,
    /**
     * **The day Olda's captured line mentioned**, as a local epoch day, or null when it mentioned
     * none — which is every task this app itself creates.
     *
     * A wish, not a commitment, and that is why it is not [dueDate]: Do-day's quick-add can
     * capture "zavolat Petrovi v pátek" into the Inbox without that becoming a dated task in
     * either app. It travels with an Inbox item through the shared contract (`wished_for_date`),
     * and **nothing in this app acts on it** — no screen, no reminder, no sync. It is here so the
     * day he typed is not quietly thrown away between the two apps.
     */
    val wishedForDate: Long? = null,
    /** Minutes since local midnight for [wishedForDate], or null for a day with no time. */
    val wishedForMinute: Int? = null,
    /** Which Google task this row is, once it has been to Google. Phase 4 writes it. */
    val googleId: String? = null,
    val updatedAt: Long = 0,
)
