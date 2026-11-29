package cz.olda.tasks.data.sync

import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.dao.ListDao
import cz.olda.tasks.data.dao.TaskDao
import cz.olda.tasks.data.entity.ListEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.normalise
import java.time.Clock

/**
 * The tasks themselves: what Google changed comes down, what the phone changed goes up.
 *
 * Every decision that could lose or duplicate a task is here or in [SyncShadow], and neither
 * touches Android or the network.
 */
class TaskSync(
    private val api: GoogleTasksApi,
    private val taskDao: TaskDao,
    private val listDao: ListDao,
    private val taskRepository: TaskRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {

    private var pulled = 0
    private var deletedHere = 0

    /** Pulls every synced list, then reports what it did. */
    suspend fun pull(): PullResult {
        pulled = 0
        deletedHere = 0
        listDao.allLive().forEach { list ->
            list.googleListId?.let { pullList(list, it) }
        }
        return PullResult(pulled = pulled, deletedHere = deletedHere)
    }

    data class PullResult(val pulled: Int, val deletedHere: Int)

    private suspend fun pullList(list: ListEntity, googleListId: String) {
        val mark = settings.getString(SettingsRepository.syncMarkKey(googleListId))
        val remote = api.listTasks(googleListId, updatedMin = overlappedMark(mark))
        // Parents before children, so a subtask whose parent arrived in the same batch finds it.
        // Google does not promise an order, and a subtask that cannot find its parent would land at
        // the top level instead of under it.
        val (parents, children) = remote.partition { it.parent == null }
        (parents + children).forEach { apply(it, list) }
        advanceMark(googleListId, remote, mark)
    }

    /**
     * The mark, less a minute.
     *
     * A mark used exactly would lose a change written in the same second the last run read. The
     * overlap is only safe because applying a change twice is harmless — see
     * `TaskDao.completeAndCreateNext`, which is where it was not.
     */
    private fun overlappedMark(mark: String?): String? {
        val millis = millisOf(mark) ?: return null
        return rfc3339Of(millis - SYNC_OVERLAP_MILLIS)
    }

    private suspend fun advanceMark(googleListId: String, remote: List<GoogleTask>, previous: String?) {
        val latest = remote.mapNotNull { millisOf(it.updated) }.maxOrNull() ?: return
        val before = millisOf(previous) ?: 0
        if (latest <= before) return
        settings.setString(SettingsRepository.syncMarkKey(googleListId), rfc3339Of(latest))
    }

    private suspend fun apply(remote: GoogleTask, list: ListEntity) {
        val googleId = remote.id ?: return
        val local = taskDao.withGoogleId(googleId)
        if (local == null) {
            // A deletion for a task this app does not have is nothing to do — and in particular it
            // must not create one. This is also what happens for a task Olda has since restored,
            // which cleared its Google id: the push pass inserts it afresh instead.
            if (remote.deleted == true) return
            insertFromGoogle(remote, googleId, list)
            return
        }
        if (remote.deleted == true) {
            deleteLocally(local)
            return
        }
        resolve(local, remote, googleId, list)
    }

    private suspend fun insertFromGoogle(remote: GoogleTask, googleId: String, list: ListEntity) {
        val fields = syncedFieldsOf(remote)
        val split = parseNotes(fields.notes)
        val parentTaskId = fields.parentGoogleId?.let { taskDao.withGoogleId(it)?.id }
        val id = taskDao.insert(
            TaskEntity(
                title = fields.title,
                titleNormalised = normalise(fields.title),
                notes = split.notes,
                notesNormalised = normalise(split.notes),
                listId = list.id,
                parentTaskId = parentTaskId,
                dueDate = fields.due?.toEpochDay(),
                dueMinute = split.dueMinute,
                done = fields.done,
                completedAt = if (fields.done) clock.millis() else null,
                position = taskDao.nextPosition(list.id, null, parentTaskId),
                googleId = googleId,
                syncShadow = encodeShadow(fields),
                updatedAt = clock.millis(),
            ),
        )
        pulled++
        if (id == 0L) return
    }

    /**
     * A task deleted in Google is **soft**-deleted here, so Olda's undo still works and nothing
     * vanishes for good. `hidden` never comes through this path: it means completed and tidied
     * away, which `status` has already said.
     */
    private suspend fun deleteLocally(local: TaskEntity) {
        if (local.deletedAt != null) return
        taskRepository.softDelete(local.id)
        deletedHere++
    }

    private suspend fun resolve(local: TaskEntity, remote: GoogleTask, googleId: String, list: ListEntity) {
        // Which list a task is in is **not** one of the five synced fields, so a task dragged to
        // another list in Gmail looks identical to the merge below and would never move. It is
        // reconciled here, on its own: the task came in from this list's pull, so this list is
        // where Google now keeps it. Because Google's own move keeps the task's id, the row is the
        // same row and its tags, priority and heading are untouched.
        if (local.listId != list.id) {
            taskDao.moveToList(local.id, list.id, clock.millis())
            pulled++
        }
        val parentGoogleId = local.parentTaskId?.let { taskDao.getTask(it)?.googleId }
        val localFields = syncedFieldsOf(local, parentGoogleId)
        val remoteFields = syncedFieldsOf(remote)
        val shadow = decodeShadow(local.syncShadow)

        if (localFields == remoteFields) {
            // Already level. Record the agreement if it was not recorded, so the push pass does not
            // mistake a missing shadow for a local change and rewrite a task that is already right.
            if (shadow != localFields) taskDao.setSyncState(local.id, googleId, encodeShadow(localFields))
            return
        }

        val localIsNewer = (millisOf(remote.updated) ?: 0) <= local.updatedAt
        val merged = merge(localFields, remoteFields, shadow, localIsNewer)
        if (merged == localFields) {
            // Nothing Google said survived, so there is nothing to write here; the push pass will
            // tell Google. The shadow stays as it was, which is what makes that push happen.
            return
        }

        writeLocally(local, merged, list)
        pulled++
        // The shadow records an agreement only when there is one. If the phone won a field, Google
        // still holds the old value and the push pass is what settles it — and sets the shadow then.
        if (merged == remoteFields) taskDao.setSyncState(local.id, googleId, encodeShadow(merged))
    }

    private suspend fun writeLocally(local: TaskEntity, merged: SyncedFields, list: ListEntity) {
        val split = parseNotes(merged.notes)
        val parentTaskId = merged.parentGoogleId?.let { taskDao.withGoogleId(it)?.id }
        taskDao.applyFromGoogle(
            id = local.id,
            title = merged.title,
            titleNormalised = normalise(merged.title),
            notes = split.notes,
            notesNormalised = normalise(split.notes),
            listId = list.id,
            dueDate = merged.due?.toEpochDay(),
            dueMinute = split.dueMinute,
            parentTaskId = parentTaskId,
            now = clock.millis(),
        )
        // Completion last, and through the repository: it is the one door every completion in this
        // app goes through, so a repeat ticked in Gmail creates its next occurrence here. Writing
        // the column directly would silently break repeats for anything arriving from Google.
        if (merged.done != local.done) taskRepository.setDone(local.id, merged.done)
    }
}
