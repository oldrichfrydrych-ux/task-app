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
    private var pushed = 0
    private var deletedThere = 0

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

    data class PushResult(val pushed: Int, val deletedThere: Int)

    /**
     * Sends what changed here: deletions first, then inserts and patches, parents before children.
     *
     * **Each row is its own unit of work and its shadow is written only after the call it describes
     * has returned.** That is the whole of Review Focus 3: a run that dies partway leaves the rows
     * it finished recorded as agreed and the rest untouched, so the next run sends exactly the
     * remainder rather than starting over or sending anything twice. Nothing is batched, and no
     * shadow ever claims an agreement that did not happen.
     */
    suspend fun push(): PushResult {
        pushed = 0
        deletedThere = 0
        pushDeletions()
        listDao.allLive().forEach { list ->
            list.googleListId?.let { pushList(list, it) }
        }
        return PushResult(pushed = pushed, deletedThere = deletedThere)
    }

    /**
     * A task Olda deleted here is deleted in Google, then forgotten so the deletion is not retried.
     *
     * A task Google never saw — soft-deleted before it was ever pushed — is not here at all, by the
     * `googleId IS NOT NULL` in the query: there is nothing to tell Google about.
     */
    private suspend fun pushDeletions() {
        taskDao.deletedWithGoogleId().forEach { task ->
            val googleId = task.googleId ?: return@forEach
            val googleListId = shadowListId(task.syncShadow)
                ?: listDao.getList(task.listId)?.googleListId
                ?: return@forEach
            // A delete that 404s has already happened — Google deletes a parent's subtasks with it,
            // and these rows come back in no particular order — so forgetIfGone clears the id and
            // the run carries on rather than stopping on work that is already done.
            forgetIfGone(task) {
                api.deleteTask(googleListId, googleId)
                taskDao.setSyncState(task.id, googleId = null, shadow = null)
                deletedThere++
            }
        }
    }

    private suspend fun pushList(list: ListEntity, googleListId: String) {
        // Parents before children: a subtask is an insert and then a move, and the move needs its
        // parent to have an id already.
        val rows = taskDao.liveIn(list.id)
        val (parents, children) = rows.partition { it.parentTaskId == null }
        (parents + children).forEach { task ->
            forgetIfGone(task) { pushTask(task, list, googleListId) }
        }
    }

    /**
     * Runs [write], and treats "Google does not have that any more" as **done rather than fatal**.
     *
     * Without this, one stale id stopped that list and every list after it, and the list deletions
     * never ran at all — so a single task Google had lost could stop all syncing indefinitely, on
     * every run, with no way out but reinstalling. A 404 or a 410 means the thing this row points
     * at is gone, so the row forgets it and the next run inserts it afresh: self-healing instead of
     * terminal. Any other failure still stops the run, because it may well be worth retrying.
     */
    private suspend fun forgetIfGone(task: TaskEntity, write: suspend () -> Unit) {
        try {
            write()
        } catch (failure: SyncHttpException) {
            if (failure.status != 404 && failure.status != 410) throw failure
            taskDao.setSyncState(task.id, googleId = null, shadow = null)
        }
    }

    private suspend fun pushTask(task: TaskEntity, list: ListEntity, googleListId: String) {
        val parentGoogleId = task.parentTaskId?.let { taskDao.getTask(it)?.googleId }
        val fields = syncedFieldsOf(task, parentGoogleId)
        if (task.googleId == null) {
            insertIntoGoogle(task, fields, googleListId, parentGoogleId)
            return
        }
        val shadow = decodeShadow(task.syncShadow)
        val agreedListId = shadowListId(task.syncShadow)
        val movedList = agreedListId != googleListId
        val movedParent = shadow != null && shadow.parentGoogleId != fields.parentGoogleId
        if (shadow == fields && !movedList) return

        if (movedList || movedParent) {
            // Google's own move, so the task keeps its id and therefore its tags, priority and
            // heading here. Never a delete and a reinsert, which would mint a new id and open a
            // window in which a crash leaves two copies. A parent change goes through here too,
            // because `parent` is output-only and a patch body cannot carry it — sending the patch
            // alone would record an agreement on a field that was never sent.
            api.moveTask(
                taskListId = agreedListId ?: googleListId,
                taskId = task.googleId,
                parent = fields.parentGoogleId,
                destinationTaskListId = googleListId,
            )
            // Recorded **before** the patch. The move and the patch are two calls, and a patch that
            // failed after a move that landed used to leave the shadow naming the old list — so the
            // next run moved the task out of a list it had already left, got a 404, and aborted
            // every run from then on.
            taskDao.setSyncState(task.id, task.googleId, encodeShadow(shadow ?: fields, googleListId))
        }
        if (shadow != fields) api.patchTask(googleListId, task.googleId, toGoogleTask(fields))
        taskDao.setSyncState(task.id, task.googleId, encodeShadow(fields, googleListId))
        pushed++
    }

    private suspend fun insertIntoGoogle(
        task: TaskEntity,
        fields: SyncedFields,
        googleListId: String,
        parentGoogleId: String?,
    ) {
        val created = api.insertTask(googleListId, toGoogleTask(fields))
        val googleId = created.id
        if (googleId == null) {
            // Google took it and would not say what it is called. Nothing can be done with it, and
            // pretending otherwise would be worse than saying so.
            throw SyncHttpException(500, "Google accepted a task without returning its id")
        }
        // **The id is recorded before anything else happens**, with no shadow yet. Google has had
        // this task since the call above returned, and a failure before this write left the row
        // with no id at all: the next run pulled the Google task down as a new local task and
        // pushed the local row up as a new Google task — two copies on each side, forever. A null
        // shadow beside a live id means "known task, no agreement yet", which resolves correctly.
        taskDao.setSyncState(task.id, googleId, shadow = null)
        // `parent` is output-only, so an insert cannot place a subtask: that takes a second call.
        if (parentGoogleId != null) {
            api.moveTask(googleListId, googleId, parent = parentGoogleId, destinationTaskListId = null)
        }
        taskDao.setSyncState(task.id, googleId, encodeShadow(fields, googleListId))
        pushed++
    }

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
                // Google's own completion time when it sent one: a task ticked in Gmail on Monday
                // and pulled on Wednesday belongs to Monday, or the statistics screen counts it on
                // the day the phone found out. The clock stays as the fallback.
                completedAt = if (fields.done) completedAtMillis(remote.completed) ?: clock.millis() else null,
                position = taskDao.nextPosition(list.id, null, parentTaskId),
                googleId = googleId,
                syncShadow = encodeShadow(fields, list.googleListId),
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
        // another list in Gmail looks identical to the merge below and would never move on its own.
        //
        // It cannot simply follow the list it arrived in, either: "locally in Práce, in Google's
        // Inbox list" is what a drag in Gmail looks like *and* what moving it on the phone looks
        // like, and following Google would silently undo Olda's own move on every run. The shadow
        // settles it exactly as it settles a field — it names the list both sides last agreed on.
        if (local.listId != list.id) {
            val agreed = shadowListId(local.syncShadow)
            val movedHere = agreed != null && listDao.getList(local.listId)?.googleListId != agreed
            if (!movedHere) {
                // Google moved it, or there is no agreement to reason from: follow Google. The row
                // keeps its id, so its tags, priority and heading are untouched.
                taskDao.moveToList(local.id, list.id, clock.millis())
                // The shadow's list is repaired **here**, not left to the field resolution below:
                // if the phone also wins a field in this run, that path returns without touching
                // the shadow, which would leave it naming the list Google has moved the task out
                // of — and the push would then move it from a list it has left, 404, and abort
                // every run from then on.
                decodeShadow(local.syncShadow)?.let { agreedFields ->
                    taskDao.setSyncState(local.id, googleId, encodeShadow(agreedFields, list.googleListId))
                }
                pulled++
            } else {
                // The phone moved it. Leave it alone; the push pass tells Google.
                return
            }
        }
        val parentGoogleId = local.parentTaskId?.let { taskDao.getTask(it)?.googleId }
        val localFields = syncedFieldsOf(local, parentGoogleId)
        val remoteFields = syncedFieldsOf(remote)
        val shadow = decodeShadow(local.syncShadow)

        if (localFields == remoteFields) {
            // Already level. Record the agreement if it was not recorded, so the push pass does not
            // mistake a missing shadow for a local change and rewrite a task that is already right.
            // The list is part of that record: after a drag in Gmail the shadow still names the old
            // list, and the push pass would then try to move the task out of a list it has left.
            if (shadow != localFields || shadowListId(local.syncShadow) != list.googleListId) {
                taskDao.setSyncState(local.id, googleId, encodeShadow(localFields, list.googleListId))
            }
            return
        }

        val localIsNewer = (millisOf(remote.updated) ?: 0) <= local.updatedAt
        val merged = merge(localFields, remoteFields, shadow, localIsNewer)
        if (merged == localFields) {
            // Nothing Google said survived, so there is nothing to write here; the push pass will
            // tell Google. The shadow stays as it was, which is what makes that push happen.
            return
        }

        writeLocally(local, merged, list, completedAtMillis(remote.completed))
        pulled++
        // The shadow records an agreement only when there is one. If the phone won a field, Google
        // still holds the old value and the push pass is what settles it — and sets the shadow then.
        if (merged == remoteFields) {
            taskDao.setSyncState(local.id, googleId, encodeShadow(merged, list.googleListId))
        }
    }

    /**
     * [remoteCompletedAt] is Google's own completion time, or null when it sent none. It is used
     * only if this write turns the task done, and in that case the tick can only have come from
     * Google — had the phone won `done`, `merged.done` would equal `local.done` and nothing below
     * would fire.
     */
    private suspend fun writeLocally(
        local: TaskEntity,
        merged: SyncedFields,
        list: ListEntity,
        remoteCompletedAt: Long?,
    ) {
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
        // The stamp is Google's own when it sent one, so a tick made on Monday is not recorded on
        // the day the phone happened to sync.
        if (merged.done != local.done) {
            taskRepository.setDone(local.id, merged.done, remoteCompletedAt)
        }
    }
}
