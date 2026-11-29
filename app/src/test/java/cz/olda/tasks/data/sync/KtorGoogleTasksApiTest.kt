package cz.olda.tasks.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every call this phase makes to Google, pinned on the PC with Ktor's `MockEngine`: no network, no
 * phone, no Google account. What it checks is the shape of the request, which is the part a live
 * run would only tell us about by misbehaving.
 */
class KtorGoogleTasksApiTest {

    private val recorded = mutableListOf<HttpRequestData>()

    /** A TokenSource that answers with [token]; `invalidate` keeps its default no-op. */
    private fun tokenSourceOf(token: String?) = object : TokenSource {
        override suspend fun bearer(): String? = token
    }

    private fun api(
        token: String? = "tok",
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String = "{}",
    ): GoogleTasksApi {
        val engine = MockEngine { request ->
            recorded += request
            respond(
                content = body,
                status = status,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
        }
        return KtorGoogleTasksApi(client, tokenSourceOf(token))
    }

    /** Several canned replies in order, for the paging tests. */
    private fun pagingApi(vararg bodies: String): GoogleTasksApi {
        var call = 0
        val engine = MockEngine { request ->
            recorded += request
            respond(
                content = bodies[call++],
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
        }
        return KtorGoogleTasksApi(client, tokenSourceOf("tok"))
    }

    private val last: HttpRequestData get() = recorded.last()

    /** What was actually serialised into the request, which is the point of these tests. */
    private fun bodyOf(request: HttpRequestData): String = (request.body as TextContent).text

    // --- the token ---

    @Test
    fun everyRequestCarriesTheBearerToken() = runBlocking {
        api(body = """{"items":[]}""").listTaskLists()
        assertEquals("Bearer tok", last.headers["Authorization"])
    }

    @Test
    fun aMissingTokenIsNotSignedInRatherThanAnUnauthorizedCall() {
        val api = api(token = null)
        assertThrows(NotSignedInException::class.java) { runBlocking { api.listTaskLists() } }
        assertTrue("a signed-out run must not reach Google at all", recorded.isEmpty())
    }

    // --- reading tasks ---

    @Test
    fun listingTasksAsksForCompletedHiddenAndDeleted() = runBlocking {
        api(body = """{"items":[]}""").listTasks("L1", updatedMin = null)
        assertEquals("true", last.url.parameters["showCompleted"])
        assertEquals("true", last.url.parameters["showHidden"])
        assertEquals("true", last.url.parameters["showDeleted"])
    }

    @Test
    fun listingTasksPassesUpdatedMinWhenGivenAndOmitsItWhenNull() = runBlocking {
        api(body = """{"items":[]}""").listTasks("L1", updatedMin = "2026-11-29T08:00:00.000Z")
        assertEquals("2026-11-29T08:00:00.000Z", last.url.parameters["updatedMin"])
        recorded.clear()
        api(body = """{"items":[]}""").listTasks("L1", updatedMin = null)
        assertNull(last.url.parameters["updatedMin"])
    }

    @Test
    fun listingTasksAsksForAHundredAtATime() = runBlocking {
        api(body = """{"items":[]}""").listTasks("L1", updatedMin = null)
        assertEquals("100", last.url.parameters["maxResults"])
    }

    @Test
    fun listingTasksUsesTheListInThePath() = runBlocking {
        api(body = """{"items":[]}""").listTasks("L1", updatedMin = null)
        assertTrue(last.url.encodedPath.endsWith("/lists/L1/tasks"))
    }

    @Test
    fun listingTasksFollowsEveryPage() = runBlocking {
        val api = pagingApi(
            """{"items":[{"id":"a"},{"id":"b"}],"nextPageToken":"p2"}""",
            """{"items":[{"id":"c"}]}""",
        )
        val tasks = api.listTasks("L1", updatedMin = null)
        assertEquals(listOf("a", "b", "c"), tasks.map { it.id })
        assertEquals("one request per page", 2, recorded.size)
        assertNull("the first page asks for no token", recorded[0].url.parameters["pageToken"])
        assertEquals("p2", recorded[1].url.parameters["pageToken"])
    }

    @Test
    fun listingTaskListsFollowsEveryPage() = runBlocking {
        val api = pagingApi(
            """{"items":[{"id":"L1","title":"Práce"}],"nextPageToken":"p2"}""",
            """{"items":[{"id":"L2","title":"Doma"}]}""",
        )
        assertEquals(listOf("L1", "L2"), api.listTaskLists().map { it.id })
    }

    @Test
    fun anUnknownFieldInGooglesReplyIsIgnored() = runBlocking {
        val tasks = api(body = """{"items":[{"id":"1","somethingNew":true}]}""").listTasks("L1", null)
        assertEquals("1", tasks.single().id)
    }

    @Test
    fun anAbsentItemsArrayIsNoTasksRatherThanACrash() = runBlocking {
        assertTrue(api(body = "{}").listTasks("L1", null).isEmpty())
    }

    // --- writing ---

    @Test
    fun aPatchIsAPatchAndNotAPut() = runBlocking {
        api(body = """{"id":"t1"}""").patchTask("L1", "t1", GoogleTask(title = "new"))
        assertEquals(HttpMethod.Patch, last.method)
        assertTrue(last.url.encodedPath.endsWith("/lists/L1/tasks/t1"))
    }

    @Test
    fun aPatchBodyOmitsTheFieldsItIsNotChanging() = runBlocking {
        api(body = """{"id":"t1"}""").patchTask("L1", "t1", GoogleTask(title = "new"))
        val body = bodyOf(last)
        assertTrue("the field it means to change", body.contains("\"title\":\"new\""))
        assertFalse("parent is output-only and must never be sent", body.contains("parent"))
        assertFalse("position is output-only too", body.contains("position"))
        assertFalse("and nothing read-only", body.contains("updated"))
    }

    /**
     * The one field that must be sent as a null rather than left out. Serialised straight,
     * `explicitNulls = false` would omit it and Google's patch semantics would keep the date Olda
     * had just deleted — and the next pull would read that surviving date as a remote change and
     * put it back on his phone.
     */
    @Test
    fun aClearedDueDateIsSentAsAnExplicitNull() = runBlocking {
        api(body = """{"id":"t1"}""").patchTask("L1", "t1", GoogleTask(title = "new", due = null))
        assertTrue("the date must be cleared, not left alone: ${bodyOf(last)}", bodyOf(last).contains("\"due\":null"))
    }

    @Test
    fun aDueDateThatIsSetIsSentAsItsDate() = runBlocking {
        api(body = """{"id":"t1"}""").patchTask("L1", "t1", GoogleTask(title = "t", due = "2026-12-24T00:00:00.000Z"))
        assertTrue(bodyOf(last).contains("2026-12-24T00:00:00.000Z"))
    }

    @Test
    fun anInsertPostsToTheList() = runBlocking {
        api(body = """{"id":"t9"}""").insertTask("L1", GoogleTask(title = "Zavolat zubaři"))
        assertEquals(HttpMethod.Post, last.method)
        assertTrue(last.url.encodedPath.endsWith("/lists/L1/tasks"))
        assertTrue(bodyOf(last).contains("Zavolat zubaři"))
    }

    @Test
    fun aDeleteIsADelete() = runBlocking {
        api(body = "").deleteTask("L1", "t1")
        assertEquals(HttpMethod.Delete, last.method)
        assertTrue(last.url.encodedPath.endsWith("/lists/L1/tasks/t1"))
    }

    // --- moving ---

    @Test
    fun movingUnderAParentSendsIt() = runBlocking {
        api(body = """{"id":"t1"}""").moveTask("L1", "t1", parent = "p1", destinationTaskListId = null)
        assertEquals(HttpMethod.Post, last.method)
        assertTrue(last.url.encodedPath.endsWith("/lists/L1/tasks/t1/move"))
        assertEquals("p1", last.url.parameters["parent"])
        assertNull(last.url.parameters["destinationTasklist"])
    }

    @Test
    fun movingToTheTopLevelOmitsParent() = runBlocking {
        api(body = """{"id":"t1"}""").moveTask("L1", "t1", parent = null, destinationTaskListId = null)
        assertNull("the top level is the absence of a parent", last.url.parameters["parent"])
    }

    /** This is what lets a task change list without being deleted and reinserted. */
    @Test
    fun movingToAnotherListSendsDestinationTasklist() = runBlocking {
        api(body = """{"id":"t1"}""").moveTask("L1", "t1", parent = null, destinationTaskListId = "L2")
        assertEquals("L2", last.url.parameters["destinationTasklist"])
    }

    // --- task lists ---

    @Test
    fun creatingATaskListPostsItsTitle() = runBlocking {
        api(body = """{"id":"L9","title":"Práce"}""").createTaskList("Práce")
        assertEquals(HttpMethod.Post, last.method)
        assertTrue(bodyOf(last).contains("Práce"))
    }

    @Test
    fun patchingATaskListRenamesIt() = runBlocking {
        api(body = """{"id":"L1","title":"Nové"}""").patchTaskList("L1", "Nové")
        assertEquals(HttpMethod.Patch, last.method)
        assertTrue(last.url.encodedPath.endsWith("/users/@me/lists/L1"))
    }

    @Test
    fun theDefaultTaskListIsFetchedByItsAlias() = runBlocking {
        val list = api(body = """{"id":"MTIzNDU2","title":"My Tasks"}""").getTaskList("@default")
        assertEquals("the real id, not the alias", "MTIzNDU2", list.id)
    }

    // --- failures ---

    @Test
    fun aFailureBecomesASyncHttpExceptionCarryingItsStatus() {
        val api = api(status = HttpStatusCode.Forbidden, body = """{"error":{"message":"nope"}}""")
        val thrown = assertThrows(SyncHttpException::class.java) { runBlocking { api.listTaskLists() } }
        assertEquals(403, thrown.status)
    }

    @Test
    fun anExpiredTokenIsReportedAsSuchSoTheCallerCanRefreshIt() {
        val api = api(status = HttpStatusCode.Unauthorized)
        val thrown = assertThrows(SyncHttpException::class.java) { runBlocking { api.listTaskLists() } }
        assertEquals(401, thrown.status)
    }
}
