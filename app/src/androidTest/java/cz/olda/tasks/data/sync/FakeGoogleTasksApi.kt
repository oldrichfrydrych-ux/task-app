package cz.olda.tasks.data.sync

/**
 * Google Tasks in memory, so the engine can be exercised without a network, a Google account, or
 * anything that could lose Olda's real tasks.
 *
 * It is deliberately a little strict about Google's own rules — `parent` and `position` are
 * output-only, so [insertTask] ignores them and only [moveTask] sets a parent — because an engine
 * that passes against a lenient fake and fails against Google has learnt nothing.
 *
 * [log] records every call, which is how the tests assert the *absence* of writes: a second run
 * with nothing changed must send nothing, and that is the quiet guard that the shadow is right.
 */
class FakeGoogleTasksApi : GoogleTasksApi {

    val taskLists = linkedMapOf<String, GoogleTaskList>()
    val tasks = linkedMapOf<String, MutableList<GoogleTask>>()
    val log = mutableListOf<String>()

    /** Thrown by the next call, then cleared. */
    var failNextWith: Exception? = null

    /**
     * Fails once this many writes have gone through, standing in for the phone's network dropping
     * mid-run. Null disables it; it fires once and then disables itself, so the next run proceeds.
     */
    var failAfterWrites: Int? = null

    /**
     * Thrown by the next `moveTask` or `patchTask`, **after** any insert before it has succeeded.
     *
     * The write budget can only fail a call before it happens, which is the safe half; these two
     * are how a run is made to die in the dangerous half — after Google has accepted something and
     * before the phone has recorded it.
     */
    var failNextMoveWith: Exception? = null
    var failNextPatchWith: Exception? = null

    /** Stands in for Google's clock; every write stamps `updated` with this and then advances it. */
    var now: Long = 1_700_000_000_000

    private var nextId = 1

    /** Which calls changed something. A read-only run must leave this empty. */
    val writes: List<String> get() = log.filterNot { it.startsWith("list") || it.startsWith("getTaskList") }

    private fun checkFailure() {
        failNextWith?.let { failNextWith = null; throw it }
    }

    /** Called by every write BEFORE it happens, so the count is of writes that actually completed. */
    private fun checkWriteBudget() {
        val budget = failAfterWrites ?: return
        if (writes.size < budget) return
        failAfterWrites = null
        throw SyncHttpException(503, "the network went away")
    }

    private fun stamp(): String {
        now += 1000
        return rfc3339Of(now)
    }

    private fun mintId(prefix: String) = "$prefix${nextId++}"

    /** Seeds a task list as if it already existed in Google, without logging a write. */
    fun seedTaskList(id: String, title: String): GoogleTaskList {
        val list = GoogleTaskList(id = id, title = title, updated = rfc3339Of(now))
        taskLists[id] = list
        tasks[id] = mutableListOf()
        return list
    }

    /** Seeds a task, likewise. Returns it with the id it was given. */
    fun seedTask(taskListId: String, task: GoogleTask): GoogleTask {
        val id = task.id ?: mintId("t")
        val seeded = task.copy(id = id, updated = task.updated ?: rfc3339Of(now))
        tasks.getOrPut(taskListId) { mutableListOf() } += seeded
        return seeded
    }

    /** Every task of a list as the fake holds it, for assertions. */
    fun tasksIn(taskListId: String): List<GoogleTask> = tasks[taskListId].orEmpty().toList()

    override suspend fun listTaskLists(): List<GoogleTaskList> {
        checkFailure()
        log += "listTaskLists"
        return taskLists.values.toList()
    }

    override suspend fun getTaskList(id: String): GoogleTaskList {
        checkFailure()
        log += "getTaskList($id)"
        if (id == "@default") {
            val existing = taskLists.values.firstOrNull()
            if (existing != null) return existing
            return seedTaskList(mintId("L"), "My Tasks")
        }
        return taskLists[id] ?: throw SyncHttpException(404, "no such list: $id")
    }

    override suspend fun createTaskList(title: String): GoogleTaskList {
        checkFailure()
        log += "createTaskList($title)"
        val list = GoogleTaskList(id = mintId("L"), title = title, updated = stamp())
        taskLists[list.id!!] = list
        tasks[list.id] = mutableListOf()
        return list
    }

    override suspend fun patchTaskList(id: String, title: String): GoogleTaskList {
        checkFailure()
        log += "patchTaskList($id,$title)"
        val updated = (taskLists[id] ?: throw SyncHttpException(404, id)).copy(title = title, updated = stamp())
        taskLists[id] = updated
        return updated
    }

    override suspend fun deleteTaskList(id: String) {
        checkFailure()
        log += "deleteTaskList($id)"
        taskLists.remove(id)
        tasks.remove(id)
    }

    override suspend fun listTasks(taskListId: String, updatedMin: String?): List<GoogleTask> {
        checkFailure()
        log += "listTasks($taskListId,$updatedMin)"
        val floor = millisOf(updatedMin)
        // Completed, hidden and deleted tasks are always included, because the real client always
        // asks for all three.
        return tasks[taskListId].orEmpty().filter { task ->
            floor == null || (millisOf(task.updated) ?: 0) >= floor
        }
    }

    override suspend fun insertTask(taskListId: String, task: GoogleTask): GoogleTask {
        checkFailure()
        checkWriteBudget()
        log += "insertTask($taskListId,${task.title})"
        // parent and position are output-only in Google: an insert cannot set them, which is why
        // making a subtask takes an insert and then a move.
        val inserted = task.copy(id = mintId("t"), parent = null, position = null, updated = stamp())
        tasks.getOrPut(taskListId) { mutableListOf() } += inserted
        return inserted
    }

    override suspend fun patchTask(taskListId: String, taskId: String, task: GoogleTask): GoogleTask {
        checkFailure()
        failNextPatchWith?.let { failNextPatchWith = null; throw it }
        checkWriteBudget()
        log += "patchTask($taskListId,$taskId)"
        val list = tasks.getOrPut(taskListId) { mutableListOf() }
        val index = list.indexOfFirst { it.id == taskId }
        if (index == -1) throw SyncHttpException(404, taskId)
        // Patch semantics, modelling what this app actually sends: writeBodyOf always carries
        // title, notes, status and due — `due` explicitly null when the task has no date — so all
        // four are applied, and a cleared date really clears. Anything else keeps its value.
        val existing = list[index]
        val patched = existing.copy(
            title = task.title ?: existing.title,
            notes = task.notes ?: existing.notes,
            status = task.status ?: existing.status,
            due = task.due,
            deleted = task.deleted ?: existing.deleted,
            updated = stamp(),
        )
        list[index] = patched
        return patched
    }

    override suspend fun moveTask(
        taskListId: String,
        taskId: String,
        parent: String?,
        destinationTaskListId: String?,
    ): GoogleTask {
        checkFailure()
        failNextMoveWith?.let { failNextMoveWith = null; throw it }
        log += "moveTask($taskListId,$taskId,parent=$parent,to=$destinationTaskListId)"
        val from = tasks.getOrPut(taskListId) { mutableListOf() }
        val index = from.indexOfFirst { it.id == taskId }
        if (index == -1) throw SyncHttpException(404, taskId)
        val task = from.removeAt(index)
        // The id survives a move, which is the whole reason a move is used instead of a delete and
        // an insert: the task keeps its identity, and so its tags and priority on the phone.
        val moved = task.copy(parent = parent, updated = stamp())
        tasks.getOrPut(destinationTaskListId ?: taskListId) { mutableListOf() } += moved
        return moved
    }

    override suspend fun deleteTask(taskListId: String, taskId: String) {
        checkFailure()
        checkWriteBudget()
        log += "deleteTask($taskListId,$taskId)"
        tasks[taskListId]?.removeAll { it.id == taskId }
    }
}
