package cz.olda.tasks.data.sync

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The shadow on the wire: [SyncedFields] with the date as a plain ISO string.
 *
 * Its own type rather than serialising [SyncedFields] directly, so the shadow never depends on a
 * `LocalDate` serializer and the stored shape cannot drift when the domain type gains a field.
 */
@Serializable
private data class ShadowJson(
    val title: String,
    val notes: String,
    val due: String? = null,
    val done: Boolean,
    val parent: String? = null,
    /**
     * Which Google task list held this task at the last agreement.
     *
     * Not part of [SyncedFields], because it is not something the merge resolves — a task is in one
     * list and that is that. It is here because the push pass has to know which list to move a task
     * **from** when Olda moves it on the phone, and nothing else records that.
     */
    val listId: String? = null,
)

private val json = Json { ignoreUnknownKeys = true }

/**
 * [fields] as the text that goes in `tasks.syncShadow`, with the Google list that held it.
 *
 * [googleListId] defaults to null so a caller that only cares about the five fields — the tests,
 * and the list shadow — need not supply one.
 */
fun encodeShadow(fields: SyncedFields, googleListId: String? = null): String = json.encodeToString(
    ShadowJson(
        title = fields.title,
        notes = fields.notes,
        due = fields.due?.toString(),
        done = fields.done,
        parent = fields.parentGoogleId,
        listId = googleListId,
    ),
)

/**
 * The Google task list this task was in at the last agreement, or null when there is no shadow.
 *
 * The push pass moves a task **from** here to wherever the phone now keeps it. Reading it from the
 * shadow rather than a column of its own keeps the migration to three columns.
 */
fun shadowListId(shadow: String?): String? {
    val text = shadow?.takeIf { it.isNotBlank() } ?: return null
    return runCatching { json.decodeFromString<ShadowJson>(text) }.getOrNull()?.listId
}

/**
 * The shadow back out, or **null when there is not one to read**.
 *
 * Null means the phone and Google have never agreed on this task, which is true of every task
 * before the first sync — and it is also the answer for a value that cannot be read at all, since
 * an unreadable shadow is no agreement either. That keeps a corrupt row from throwing in the middle
 * of a sync run: the task is simply resolved as if it were new.
 */
fun decodeShadow(shadow: String?): SyncedFields? {
    val text = shadow?.takeIf { it.isNotBlank() } ?: return null
    val decoded = runCatching { json.decodeFromString<ShadowJson>(text) }.getOrNull() ?: return null
    return SyncedFields(
        title = decoded.title,
        notes = decoded.notes,
        due = decoded.due?.let { value -> runCatching { LocalDate.parse(value) }.getOrNull() },
        done = decoded.done,
        parentGoogleId = decoded.parent,
    )
}

/** Which of the five synced fields differ between two versions of a task. */
data class FieldDiff(
    val title: Boolean,
    val notes: Boolean,
    val due: Boolean,
    val done: Boolean,
    val parent: Boolean,
) {
    val any: Boolean get() = title || notes || due || done || parent
}

/** What moved between [a] and [b]. */
fun diff(a: SyncedFields, b: SyncedFields): FieldDiff = FieldDiff(
    title = a.title != b.title,
    notes = a.notes != b.notes,
    due = a.due != b.due,
    done = a.done != b.done,
    parent = a.parentGoogleId != b.parentGoogleId,
)

/**
 * A three-way merge of one task, **field by field**.
 *
 * [shadow] is what the two sides last agreed on, which is what makes "who changed what" answerable
 * without comparing the phone's clock to Google's. Per field:
 *
 * - changed here only → the local value
 * - changed in Google only → Google's value
 * - changed on both sides → [localIsNewer] decides, which is the rule `docs/design.md` asks for
 * - no shadow at all → [localIsNewer] decides, there being no baseline to reason from
 *
 * Per field and not per task because the collision that actually happens is not two people editing
 * one title: it is Olda retitling a task on the phone while ticking it off in Gmail, and whole-task
 * resolution would throw one of those away for no reason.
 *
 * The clocks are compared only in the both-changed case, so skew between the phone and Google can
 * at worst pick the wrong side of a genuine same-field conflict. It can no longer cause a storm of
 * phantom edits, which is the failure that matters.
 */
fun merge(
    local: SyncedFields,
    remote: SyncedFields,
    shadow: SyncedFields?,
    localIsNewer: Boolean,
): SyncedFields {
    if (shadow == null) return if (localIsNewer) local else remote
    val here = diff(local, shadow)
    val there = diff(remote, shadow)
    fun <T> pick(changedHere: Boolean, changedThere: Boolean, mine: T, theirs: T): T = when {
        changedHere && !changedThere -> mine
        changedThere && !changedHere -> theirs
        else -> if (localIsNewer) mine else theirs
    }
    return SyncedFields(
        title = pick(here.title, there.title, local.title, remote.title),
        notes = pick(here.notes, there.notes, local.notes, remote.notes),
        due = pick(here.due, there.due, local.due, remote.due),
        done = pick(here.done, there.done, local.done, remote.done),
        parentGoogleId = pick(here.parent, there.parent, local.parentGoogleId, remote.parentGoogleId),
    )
}
