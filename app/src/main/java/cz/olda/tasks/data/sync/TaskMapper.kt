package cz.olda.tasks.data.sync

import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.normalise
import java.time.LocalDate

/**
 * The five fields of a task that Google holds, and **the only five this phase ever writes on
 * either side**.
 *
 * Everything else a task has — priority, tags, heading, duration, the goal link, the repeat rule,
 * the snooze, the order — exists only on the phone. Google has never heard of any of it, so a pull
 * that let Google "win" a whole task would clear things Google cannot have an opinion about. That
 * is why resolution works over this type and `applyTo` writes only these columns.
 *
 * [notes] is the notes **as Google holds them**, with the `⏰ HH:MM` line already in place, so two
 * sides can be compared as Google sees them rather than as the phone stores them.
 */
data class SyncedFields(
    val title: String,
    val notes: String,
    val due: LocalDate?,
    val done: Boolean,
    val parentGoogleId: String?,
)

/** The five fields of a local task, as Google would hold them. */
fun syncedFieldsOf(task: TaskEntity, parentGoogleId: String?): SyncedFields = SyncedFields(
    title = task.title,
    notes = composeNotes(task.notes, task.dueMinute),
    due = task.dueDate?.let(LocalDate::ofEpochDay),
    done = task.done,
    parentGoogleId = parentGoogleId,
)

/** The five fields of a task Google sent. */
fun syncedFieldsOf(remote: GoogleTask): SyncedFields = SyncedFields(
    title = remote.title.orEmpty(),
    notes = remote.notes.orEmpty(),
    due = dueDateOf(remote.due),
    done = remote.status == STATUS_DONE,
    parentGoogleId = remote.parent,
)

/**
 * A body for an insert or a patch.
 *
 * Carries no `id`, no `parent`, no `position` and none of the output-only fields: `parent` and
 * `position` are set by `move`, and sending a read-only field is how a `PATCH` turns into an
 * argument with Google.
 */
fun toGoogleTask(fields: SyncedFields): GoogleTask = GoogleTask(
    title = fields.title.take(GOOGLE_TITLE_LIMIT),
    notes = fields.notes,
    status = if (fields.done) STATUS_DONE else STATUS_OPEN,
    due = fields.due?.let { "${it}T00:00:00.000Z" },
)

/**
 * [task] with [fields] applied, and **nothing else touched**.
 *
 * The normalised columns are rewritten from the incoming text, or search would stop finding a task
 * that arrived from Google. [now] becomes `updatedAt`, because from the phone's point of view this
 * row did just change.
 *
 * The due time of day comes out of the notes: a `⏰` line Olda edited on the computer moves the
 * time here, and deleting the line clears it.
 */
fun applyTo(task: TaskEntity, fields: SyncedFields, parentTaskId: Long?, now: Long): TaskEntity {
    val split = parseNotes(fields.notes)
    return task.copy(
        title = fields.title,
        titleNormalised = normalise(fields.title),
        notes = split.notes,
        notesNormalised = normalise(split.notes),
        dueDate = fields.due?.toEpochDay(),
        dueMinute = split.dueMinute,
        done = fields.done,
        parentTaskId = parentTaskId,
        updatedAt = now,
    )
}

/**
 * Google's `due` as a plain local date.
 *
 * **The first ten characters, parsed as a date — never as an instant.** Google returns a due date
 * as `2026-12-24T00:00:00.000Z`, and Prague is always ahead of UTC, so reading that as a moment in
 * time and asking which local day it falls on gives the 23rd. Returns null for anything that is not
 * a date, because this is handed whatever is in his Google account.
 */
private fun dueDateOf(due: String?): LocalDate? {
    val text = due?.takeIf { it.length >= 10 } ?: return null
    return runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
}
