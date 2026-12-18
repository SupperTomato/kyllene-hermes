package dev.hermeskotlin.core.apiserver

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The API server (:8642) as the gateway's api_server*.py speaks it: probe, Runs, Responses, chats, jobs. */
class ApiServerClientTest {

    private val url = GatewayUrl.parse("http://api.fixture.example:8642")
    private val access = ApiServerAccess(url, "fixture-key-0123456789")
    private val seen: MutableList<HttpRequestData> = Collections.synchronizedList(mutableListOf())
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val sse = headersOf(HttpHeaders.ContentType, "text/event-stream")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest fun tearDown() = scope.cancel()

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        ApiServerClient(createHttpClient(MockEngine { request -> seen += request; handler(request) }))

    private fun HttpRequestData.body(): JsonObject =
        HermesJson.parseToJsonElement((body as OutgoingContent.ByteArrayContent).bytes().decodeToString()) as JsonObject

    private fun frames(vararg events: String) = events.joinToString("") { "data: $it\n\n" }

    @Test
    fun theSseReaderJoinsDataLinesAndSkipsComments() {
        val reader = SseReader()
        assertNull(reader.line(": keep-alive"))
        assertNull(reader.line("event: response.output_text.delta"))
        assertNull(reader.line("id: 3"))
        assertNull(reader.line("data: {\"a\":"))
        assertNull(reader.line("data:1}"))
        assertEquals(SseFrame("response.output_text.delta", "{\"a\":\n1}", "3"), reader.line(""))
        assertNull(reader.line(""))
        assertNull(reader.flush())
    }

    @Test
    fun aServerThatTakesTheKeyIsReadyAndRunsAreItsBestWay(): Unit = runBlocking {
        val api = client { request ->
            when (request.url.encodedPath) {
                "/health" -> respond("""{"status":"ok","platform":"hermes-agent","version":"0.50.0"}""", HttpStatusCode.OK, json)
                else -> respond(
                    """{"model":"hermes-agent","features":{"run_submission":true,"run_events_sse":true,"responses_api":true,"audio_api":false,"runs_idempotency":{"supported":true}}}""",
                    HttpStatusCode.OK, json,
                )
            }
        }
        val ok = assertIs<ApiServerProbe.Ok>(api.probe(access))
        assertEquals("0.50.0", ok.version)
        assertEquals(ApiServerTransport.Runs, apiServerTransport(ok.features))
        assertFalse(ok.audio)
        // /health takes no key; the capabilities do.
        assertNull(seen[0].headers[HttpHeaders.Authorization])
        assertEquals("Bearer fixture-key-0123456789", seen[1].headers[HttpHeaders.Authorization])
    }

    @Test
    fun aRefusedKeyAndTheDashboardAreToldApart(): Unit = runBlocking {
        val refused = client { request ->
            if (request.url.encodedPath == "/health") respond("""{"status":"ok","platform":"hermes-agent"}""", HttpStatusCode.OK, json)
            else respond("""{"error":{"message":"Invalid API key"}}""", HttpStatusCode.Unauthorized, json)
        }
        assertEquals(ApiServerProbe.BadKey, refused.probe(access))

        val dashboard = client { respond("<html></html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html")) }
        assertIs<ApiServerProbe.NotApiServer>(dashboard.probe(access))
    }

    @Test
    fun capabilitiesPickTheTransport() {
        assertEquals(ApiServerTransport.Runs, apiServerTransport(setOf("run_submission", "run_events_sse", "responses_api")))
        assertEquals(ApiServerTransport.Responses, apiServerTransport(setOf("responses_api", "responses_streaming")))
        assertEquals(ApiServerTransport.ChatCompletions, apiServerTransport(emptySet()))
    }

    @Test
    fun aRunStreamsItsReplyAndToolsThenEnds(): Unit = runBlocking {
        val api = client { request ->
            when {
                request.method == HttpMethod.Post && request.url.encodedPath == "/v1/runs" ->
                    respond("""{"run_id":"run_1","status":"started"}""", HttpStatusCode.Accepted, json)
                else -> respond(
                    frames(
                        """{"event":"tool.started","run_id":"run_1","tool":"terminal","preview":"ls","tool_call_id":"c1"}""",
                        """{"event":"tool.completed","run_id":"run_1","tool":"terminal","tool_call_id":"c1","is_error":false}""",
                        """{"event":"message.delta","run_id":"run_1","delta":"Hel"}""",
                        """{"event":"message.delta","run_id":"run_1","delta":"lo"}""",
                        """{"event":"run.completed","run_id":"run_1","output":"Hello"}""",
                    ),
                    HttpStatusCode.OK, sse,
                )
            }
        }
        var run: String? = null
        val events = api.run(access, "hi", sessionId = "sess_1") { run = it }.toList()
        assertEquals("run_1", run)
        assertEquals(
            listOf(
                ApiServerEvent.ToolStarted("c1", "terminal", "ls"),
                ApiServerEvent.ToolDone("c1", "terminal"),
                ApiServerEvent.Text("Hel"),
                ApiServerEvent.Text("lo"),
                ApiServerEvent.Done(output = "Hello"),
            ),
            events,
        )
        val start = seen.first { it.url.encodedPath == "/v1/runs" }.body()
        assertEquals("hi", start["input"]?.jsonPrimitive?.content)
        assertEquals("sess_1", start["session_id"]?.jsonPrimitive?.content)
        assertTrue(seen.all { it.headers[HttpHeaders.Authorization] == "Bearer fixture-key-0123456789" })
    }

    @Test
    fun responsesChainEachTurnToTheLast(): Unit = runBlocking {
        val api = client {
            respond(
                "event: response.created\ndata: {\"type\":\"response.created\",\"response\":{\"id\":\"resp_1\"}}\n\n" +
                    "event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\",\"delta\":\"Hi\"}\n\n" +
                    "event: hermes.status\ndata: {\"kind\":\"wait\",\"text\":\"Waiting for the provider\"}\n\n" +
                    "event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":{\"id\":\"resp_1\",\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Hi there\"}]}]}}\n\n",
                HttpStatusCode.OK, sse,
            )
        }
        val chat = ApiServerChat(api, access, ApiServerTransport.Responses, scope)
        chat.send("one")
        val first = withTimeout(10_000) { chat.state.first { !it.busy } }
        assertEquals("Hi there", first.lines.last().text)
        chat.send("two")
        withTimeout(10_000) { chat.state.first { !it.busy && it.lines.size == 4 } }
        assertNull(seen[0].body()["previous_response_id"])
        assertEquals("resp_1", seen[1].body()["previous_response_id"]?.jsonPrimitive?.content)
        assertEquals(true, seen[1].body()["stream"]?.jsonPrimitive?.content?.toBoolean())
    }

    @Test
    fun aRunWaitsOnItsApprovalAndTheChoiceGoesBack(): Unit = runBlocking {
        val answered = CompletableDeferred<JsonObject>()
        val api = client { request ->
            when (request.url.encodedPath) {
                "/v1/runs" -> respond("""{"run_id":"run_7"}""", HttpStatusCode.Accepted, json)
                "/v1/runs/run_7/approval" -> {
                    answered.complete(request.body())
                    respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
                "/v1/runs/run_7" -> respond("""{"run_id":"run_7","session_id":"sess_9"}""", HttpStatusCode.OK, json)
                else -> {
                    val channel = ByteChannel(autoFlush = true)
                    scope.launch {
                        channel.writeStringUtf8(frames("""{"event":"approval.request","run_id":"run_7","request_id":"req_1","command":"rm -rf build","description":"Delete the build folder","choices":["once","session","deny"]}"""))
                        answered.await()
                        channel.writeStringUtf8(frames("""{"event":"message.delta","run_id":"run_7","delta":"Done."}""", """{"event":"run.completed","run_id":"run_7","output":"Done."}"""))
                        channel.flushAndClose()
                    }
                    respond(channel, HttpStatusCode.OK, sse)
                }
            }
        }
        val chat = ApiServerChat(api, access, ApiServerTransport.Runs, scope)
        chat.send("clean up")
        val waiting = withTimeout(10_000) { chat.state.first { it.approval != null } }
        assertEquals(listOf("once", "session", "deny"), waiting.approval?.choices)
        assertEquals("rm -rf build", waiting.approval?.command)
        chat.answer("once")
        val done = withTimeout(10_000) { chat.state.first { !it.busy && it.sessionId != null } }
        assertEquals("once", answered.await()["choice"]?.jsonPrimitive?.content)
        assertEquals("req_1", answered.await()["request_id"]?.jsonPrimitive?.content)
        assertEquals("Done.", done.lines.last().text)
        // The next turn continues the session the first one started.
        assertEquals("sess_9", done.sessionId)
    }

    @Test
    fun aFailedTurnSaysWhyAndLeavesNoEmptyReply(): Unit = runBlocking {
        val api = client { respond("""{"error":{"message":"Too many concurrent runs"}}""", HttpStatusCode.TooManyRequests, json) }
        val chat = ApiServerChat(api, access, ApiServerTransport.Runs, scope)
        chat.send("hi")
        val failed = withTimeout(10_000) { chat.state.first { !it.busy } }
        assertEquals("Too many concurrent runs", failed.error)
        assertEquals(listOf(ApiServerLine.Role.User), failed.lines.map { it.role })
    }

    @Test
    fun chatCompletionsSendTheWholeChat(): Unit = runBlocking {
        val api = client {
            respond(frames("""{"choices":[{"delta":{"content":"Yes"}}]}""") + "data: [DONE]\n\n", HttpStatusCode.OK, sse)
        }
        val chat = ApiServerChat(api, access, ApiServerTransport.ChatCompletions, scope)
        chat.send("first")
        withTimeout(10_000) { chat.state.first { !it.busy } }
        chat.send("second")
        val state = withTimeout(10_000) { chat.state.first { !it.busy && it.lines.size == 4 } }
        assertEquals("Yes", state.lines.last().text)
        assertEquals(3, (seen[1].body()["messages"] as kotlinx.serialization.json.JsonArray).size)
    }

    @Test
    fun keptChatsAndTheirMessagesAreRead(): Unit = runBlocking {
        val api = client { request ->
            if (request.url.encodedPath == "/api/sessions") {
                respond("""{"object":"list","data":[{"id":"s1","title":"Fixture plans","message_count":4,"last_active":1.5}]}""", HttpStatusCode.OK, json)
            } else {
                respond(
                    """{"object":"list","data":[{"role":"user","content":"hello"},{"role":"tool","content":"{}"},{"role":"assistant","content":[{"type":"text","text":"hi"}]}]}""",
                    HttpStatusCode.OK, json,
                )
            }
        }
        assertEquals(listOf(ApiServerSession("s1", "Fixture plans", null, 1.5, 4)), api.sessions(access))
        assertEquals(listOf(ApiServerMessage("user", "hello"), ApiServerMessage("assistant", "hi")), api.messages(access, "s1"))
    }

    @Test
    fun jobsAreListedAndRunPausedOrResumed(): Unit = runBlocking {
        val api = client { request ->
            if (request.method == HttpMethod.Get) {
                respond(
                    """{"jobs":[{"id":"abc123","name":"Morning brief","schedule_display":"every day at 08:00","enabled":true,"state":"scheduled","next_run_at":"2026-12-19T08:00:00+00:00"}]}""",
                    HttpStatusCode.OK, json,
                )
            } else respond("""{"job":{}}""", HttpStatusCode.OK, json)
        }
        val job = api.jobs(access).single()
        assertEquals("Morning brief", job.name)
        assertEquals("every day at 08:00", job.schedule)
        assertTrue(job.enabled)
        api.jobAction(access, job.id, ApiServerJobAction.Pause)
        assertEquals("/api/jobs/abc123/pause", seen.last().url.encodedPath)
        assertEquals("true", seen.first().url.parameters["include_disabled"])
    }

    @Test
    fun theStoreKeepsKeysApartFromTheList(): Unit = runBlocking {
        val kv = InMemoryKeyValueStore()
        val store = ApiServerStore(kv)
        val entry = store.add(url, " fixture-key-0123456789 ", "Lab")
        assertEquals("fixture-key-0123456789", store.key(entry.id))
        assertEquals(listOf(entry), ApiServerStore(kv).all())
        assertFalse("fixture-key" in kv.get("endpoints4.api_servers.v1").orEmpty())
        assertEquals("Lab", entry.label)
        // Adding the same address again replaces its key, not the entry.
        store.add(url, "fixture-key-new-0123456789")
        assertEquals(1, store.all().size)
        assertEquals("fixture-key-new-0123456789", store.key(entry.id))
        store.remove(entry.id)
        assertNull(store.key(entry.id))
        assertTrue(store.all().isEmpty())
        assertFalse("fixture-key" in access.toString())
    }
}
