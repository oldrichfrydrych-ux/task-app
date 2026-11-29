package cz.olda.tasks.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.ContentType

/** Where the Google Tasks REST API lives. */
private const val BASE = "https://tasks.googleapis.com/tasks/v1"

/** Google's own ceiling on a page of results. */
private const val PAGE_SIZE = 100

/**
 * [GoogleTasksApi] over Ktor.
 *
 * Takes an [HttpClient] and builds none: the engine is Android-specific and is constructed in
 * `platform/`, so this file — and the whole of `data/` with it — stays free of platform APIs for
 * Phase 8. `DataLayerIsPlatformFreeTest` holds that line.
 *
 * The token is read from [tokenSource] on **every** request rather than cached here, because it
 * expires and the one place that knows how to get another is behind that interface.
 */
class KtorGoogleTasksApi(
    private val client: HttpClient,
    private val tokenSource: TokenSource,
) : GoogleTasksApi {

    override suspend fun listTaskLists(): List<GoogleTaskList> = buildList {
        var pageToken: String? = null
        do {
            val page: GoogleTaskListPage = request {
                client.get("$BASE/users/@me/lists") {
                    bearer()
                    parameter("maxResults", PAGE_SIZE)
                    pageToken?.let { parameter("pageToken", it) }
                }
            }
            addAll(page.items)
            pageToken = page.nextPageToken
        } while (pageToken != null)
    }

    override suspend fun getTaskList(id: String): GoogleTaskList =
        request { client.get("$BASE/users/@me/lists/$id") { bearer() } }

    override suspend fun createTaskList(title: String): GoogleTaskList = request {
        client.post("$BASE/users/@me/lists") {
            bearer()
            contentType(ContentType.Application.Json)
            setBody(GoogleTaskList(title = title))
        }
    }

    override suspend fun patchTaskList(id: String, title: String): GoogleTaskList = request {
        client.patch("$BASE/users/@me/lists/$id") {
            bearer()
            contentType(ContentType.Application.Json)
            setBody(GoogleTaskList(title = title))
        }
    }

    override suspend fun deleteTaskList(id: String) {
        requestUnit { client.delete("$BASE/users/@me/lists/$id") { bearer() } }
    }

    override suspend fun listTasks(taskListId: String, updatedMin: String?): List<GoogleTask> = buildList {
        var pageToken: String? = null
        do {
            val page: GoogleTaskPage = request {
                client.get("$BASE/lists/$taskListId/tasks") {
                    bearer()
                    parameter("maxResults", PAGE_SIZE)
                    // All three, always. showCompleted alone does not show a task ticked in Gmail,
                    // because Google's own clients hide it; showDeleted is how a deletion travels.
                    parameter("showCompleted", true)
                    parameter("showHidden", true)
                    parameter("showDeleted", true)
                    updatedMin?.let { parameter("updatedMin", it) }
                    pageToken?.let { parameter("pageToken", it) }
                }
            }
            addAll(page.items)
            pageToken = page.nextPageToken
        } while (pageToken != null)
    }

    // Both write calls send writeBodyOf(task) rather than the object itself, so a cleared due date
    // goes up as an explicit null. Serialised straight, `explicitNulls = false` would leave the key
    // out and Google's patch semantics would keep the date Olda had just deleted.

    override suspend fun insertTask(taskListId: String, task: GoogleTask): GoogleTask = request {
        client.post("$BASE/lists/$taskListId/tasks") {
            bearer()
            contentType(ContentType.Application.Json)
            setBody(writeBodyOf(task))
        }
    }

    override suspend fun patchTask(taskListId: String, taskId: String, task: GoogleTask): GoogleTask = request {
        client.patch("$BASE/lists/$taskListId/tasks/$taskId") {
            bearer()
            contentType(ContentType.Application.Json)
            setBody(writeBodyOf(task))
        }
    }

    override suspend fun moveTask(
        taskListId: String,
        taskId: String,
        parent: String?,
        destinationTaskListId: String?,
    ): GoogleTask = request {
        client.post("$BASE/lists/$taskListId/tasks/$taskId/move") {
            bearer()
            // Both are omitted rather than sent empty: an absent parent means the top level, and an
            // absent destination means stay where you are.
            parent?.let { parameter("parent", it) }
            destinationTaskListId?.let { parameter("destinationTasklist", it) }
        }
    }

    override suspend fun deleteTask(taskListId: String, taskId: String) {
        requestUnit { client.delete("$BASE/lists/$taskListId/tasks/$taskId") { bearer() } }
    }

    /**
     * Adds the bearer header, or **throws before the request is made** when nobody is signed in —
     * so a signed-out run never reaches Google at all.
     */
    private suspend fun io.ktor.client.request.HttpRequestBuilder.bearer() {
        val token = tokenSource.bearer() ?: throw NotSignedInException()
        header("Authorization", "Bearer $token")
    }

    private suspend inline fun <reified T> request(call: suspend () -> HttpResponse): T {
        val response = call()
        response.failIfNotOk()
        return response.body()
    }

    private suspend fun requestUnit(call: suspend () -> HttpResponse) {
        call().failIfNotOk()
    }

    private suspend fun HttpResponse.failIfNotOk() {
        if (status.isSuccess()) return
        // A 401 means the token this app was holding is no longer good. Dropping it here is what
        // makes the next call fetch a fresh one; without it the same stale token is handed to
        // every call for the rest of its cached life and one 401 becomes an hour of failures.
        if (status.value == 401) tokenSource.invalidate()
        throw SyncHttpException(status.value, "${status.value}: ${runCatching { bodyAsText() }.getOrDefault("")}")
    }

    private fun HttpStatusCode.isSuccess(): Boolean = value in 200..299
}
