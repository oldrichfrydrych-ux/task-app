package cz.olda.tasks.data.sync

/** Nobody is signed in, so there is nothing to ask Google. Not an error: the run simply does nothing. */
class NotSignedInException : Exception("not signed in to Google")

/** Google answered with a status this app cannot use. [status] decides whether a retry is worth it. */
class SyncHttpException(val status: Int, message: String) : Exception(message)

/**
 * The calls Phase 4 makes to Google Tasks, and no others.
 *
 * An interface so the sync engine can be tested on the PC against an in-memory fake: every
 * interesting case — a conflict, a delete racing an edit, a tick on a repeat — is then a JVM test
 * that runs in seconds instead of one needing the phone, the network and Olda's Google account.
 *
 * Nothing here mentions HTTP, so `data/` keeps no opinion about which client fetches it; Phase 8
 * swaps only the implementation.
 */
interface GoogleTasksApi {

    suspend fun listTaskLists(): List<GoogleTaskList>

    /** One task list by id. `@default` is an alias for the signed-in user's own default list. */
    suspend fun getTaskList(id: String): GoogleTaskList

    suspend fun createTaskList(title: String): GoogleTaskList

    suspend fun patchTaskList(id: String, title: String): GoogleTaskList

    suspend fun deleteTaskList(id: String)

    /**
     * Every task of a list, following every page.
     *
     * [updatedMin] is the high-water mark this app keeps itself, there being no sync token in this
     * API. Completed, hidden and deleted tasks are always included: a tick made in Gmail, a list
     * Google has tidied, and a deletion are all things the phone has to hear about.
     */
    suspend fun listTasks(taskListId: String, updatedMin: String?): List<GoogleTask>

    suspend fun insertTask(taskListId: String, task: GoogleTask): GoogleTask

    /** A partial update. Never `tasks.update`, which is a PUT and drops whatever it omits. */
    suspend fun patchTask(taskListId: String, taskId: String, task: GoogleTask): GoogleTask

    /**
     * Changes a task's parent, its list, or both — **keeping its id**, which is what lets a task
     * move between lists without being deleted and reinserted, and so without losing the tags,
     * priority and heading that live only on the phone.
     *
     * A null [parent] means the top level. A null [destinationTaskListId] means stay in this list.
     */
    suspend fun moveTask(
        taskListId: String,
        taskId: String,
        parent: String?,
        destinationTaskListId: String?,
    ): GoogleTask

    suspend fun deleteTask(taskListId: String, taskId: String)
}
