package cz.olda.tasks.data.sync

import cz.olda.tasks.data.dao.ListDao
import cz.olda.tasks.data.dao.TaskDao
import cz.olda.tasks.data.entity.ListEntity
import java.time.Clock

/** Google's alias for the signed-in user's own default task list. */
// Shared with SyncEngine, which fetches it to fingerprint the account.
const val DEFAULT_TASK_LIST = "@default"

/**
 * One list per Google task list, lined up before any task can be placed.
 *
 * Runs first in every sync, because a task cannot be pushed until its list has an id — and it is
 * the one part of this phase that is **deliberately asymmetric**: a list that disappears on the
 * Google side does not take the local list with it. See [vanished].
 */
class ListSync(
    private val api: GoogleTasksApi,
    private val listDao: ListDao,
    private val taskDao: TaskDao,
    private val clock: Clock,
) {

    /**
     * Creates, adopts and renames. Lists created locally from Google's side, which
     * [SyncOutcome.listsCreated] reports.
     *
     * Deletions are **not** here: see [pushDeletions], which the engine runs last.
     */
    suspend fun reconcile(default: GoogleTaskList): Int {
        // The Inbox adopts @default **before** Google's lists are read, not after. Reading first
        // and adopting second leaves the adopted list out of that snapshot, and reconcileTitles
        // then sees the Inbox pointing at a list it cannot find and treats it as vanished - undoing
        // the adoption on every single run.
        adoptDefaultListForInbox(default)
        val remote = api.listTaskLists().filter { it.id != null }
        val created = createLocalListsFor(remote)
        reconcileTitles(remote)
        return created
    }

    /**
     * A list Olda deleted here is deleted in Google, then forgotten, so the deletion is not retried
     * on every run.
     *
     * **The engine runs this last, after the tasks have been pushed.** Deleting a Google task list
     * takes its tasks with it, and deleting a list here re-homes its tasks in the Inbox — so the
     * tasks have to be moved in Google first or they would be destroyed on the way out.
     */
    suspend fun pushDeletions() {
        listDao.deletedWithGoogleId().forEach { list ->
            val googleListId = list.googleListId ?: return@forEach
            api.deleteTaskList(googleListId)
            listDao.setSyncState(list.id, googleListId = null, shadow = null)
        }
    }

    /**
     * The Inbox takes Google's own default list rather than creating a list beside it, so Olda's
     * undated tasks land where Gmail's panel opens.
     *
     * **It stores the real id that comes back, never the `@default` alias** — otherwise the next
     * `listTaskLists()` would report that id as a list this app has never seen and create a
     * duplicate local list for it.
     */
    private suspend fun adoptDefaultListForInbox(default: GoogleTaskList) {
        val inboxId = listDao.inboxId()
        val inbox = listDao.getList(inboxId) ?: return
        if (inbox.googleListId != null) return
        val realId = default.id ?: return
        // The shadow is Google's title, not ours, so the next step sees the local name as the
        // changed side and pushes "Inbox" up. The phone is the source of truth for a name too.
        listDao.setSyncState(inboxId, googleListId = realId, shadow = default.title.orEmpty())
    }

    /** A Google task list this app has never seen becomes a local list, next preset colour, no group. */
    private suspend fun createLocalListsFor(remote: List<GoogleTaskList>): Int {
        var created = 0
        remote.forEach { list ->
            val id = list.id ?: return@forEach
            // anyClaims and not withGoogleListId: a list Olda deleted a moment ago still carries
            // its googleListId until the deletion is pushed at the end of this very run, and
            // treating it as unknown would recreate the list he had just deleted.
            if (listDao.anyClaims(id)) return@forEach
            val newId = listDao.create(list.title.orEmpty(), null, null, clock.millis())
            listDao.setSyncState(newId, googleListId = id, shadow = list.title.orEmpty())
            created++
        }
        return created
    }

    /** Creates what Google is missing, renames what has moved, and handles [vanished] lists. */
    private suspend fun reconcileTitles(remote: List<GoogleTaskList>) {
        val byId = remote.associateBy { it.id }
        listDao.allLive().forEach { list ->
            val googleListId = list.googleListId
            if (googleListId == null) {
                createInGoogle(list)
                return@forEach
            }
            val match = byId[googleListId] ?: return@forEach vanished(list)
            resolveTitle(list, match)
        }
    }

    private suspend fun createInGoogle(list: ListEntity) {
        val created = api.createTaskList(list.name)
        created.id?.let { listDao.setSyncState(list.id, googleListId = it, shadow = list.name) }
    }

    /**
     * A Google task list that is simply not there any more.
     *
     * The local list **keeps its tasks** and only forgets which Google list it was, so the next run
     * creates it again. Deliberately asymmetric: a list vanishing on Google's side — by accident, by
     * a stray tap in Gmail's panel, or because Google decided something — must not be able to delete
     * a group of Olda's tasks. The cost is that a list can only be deleted from the phone, which is
     * the right way round for an app whose phone is the source of truth.
     */
    private suspend fun vanished(list: ListEntity) {
        listDao.setSyncState(list.id, googleListId = null, shadow = null)
        // Its tasks went with it — deleting a Google task list deletes the tasks in it — so their
        // stored ids and the list named in their shadows are both dead. Left alone, the next run
        // would recreate the list and then try to move each task out of the list that no longer
        // exists: a 404 that aborts every run from then on. Forgetting the ids instead means the
        // tasks are simply sent up again with the recreated list.
        taskDao.forgetSyncStateIn(list.id)
    }

    /** The same three-way merge as a task's, over the one field a list has. */
    private suspend fun resolveTitle(list: ListEntity, match: GoogleTaskList) {
        val googleListId = match.id ?: return
        val remoteTitle = match.title.orEmpty()
        val shadow = list.syncShadow
        val changedHere = shadow == null || list.name != shadow
        val changedThere = shadow == null || remoteTitle != shadow
        val localIsNewer = (millisOf(match.updated) ?: 0) <= list.updatedAt
        val winner = when {
            changedHere && !changedThere -> list.name
            changedThere && !changedHere -> remoteTitle
            changedHere -> if (localIsNewer) list.name else remoteTitle
            else -> return
        }
        if (winner != remoteTitle) api.patchTaskList(googleListId, winner)
        if (winner != list.name) listDao.rename(list.id, winner, clock.millis())
        listDao.setSyncState(list.id, googleListId = googleListId, shadow = winner)
    }
}
