package dev.hermeskotlin.core.apiserver

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Where an API server and its key are, for one request. [toString] hides the key. */
class ApiServerAccess(val url: GatewayUrl, val key: String) {
    override fun toString(): String = "ApiServerAccess(${url.value}, key=<hidden>)"
}

/** What testing an API server found. */
sealed interface ApiServerProbe {
    /** It answered with its key accepted. [features]: `/v1/capabilities` features that are on. */
    data class Ok(val version: String?, val model: String?, val features: Set<String>, val audio: Boolean) : ApiServerProbe

    /** Something Hermes answered, but the key was turned down (401). */
    data object BadKey : ApiServerProbe

    /** Something answered that isn't a Hermes API server (no `/health` of its own); the dashboard, say. */
    data class NotApiServer(val status: Int?) : ApiServerProbe

    data class Unreachable(val reason: String) : ApiServerProbe
}

/** The API server said no, or never answered; [status] is its HTTP status when there was one. */
class ApiServerException(message: String, val status: Int? = null) : Exception(message)

data class ApiServerSession(val id: String, val title: String?, val preview: String?, val lastActive: Double?, val messageCount: Int?)

data class ApiServerMessage(val role: String, val text: String)

data class ApiServerJob(
    val id: String,
    val name: String,
    val schedule: String,
    val enabled: Boolean,
    val state: String?,
    val nextRunAt: String?,
    val lastRunAt: String?,
    val lastStatus: String?,
)

/** How a chat turn reaches the server: Runs (approvals and stop), Responses (chained), or plain chat completions. */
enum class ApiServerTransport { Runs, Responses, ChatCompletions }

/** The transport the capabilities allow, best first. */
fun apiServerTransport(features: Set<String>): ApiServerTransport = when {
    "run_submission" in features && "run_events_sse" in features -> ApiServerTransport.Runs
    "responses_streaming" in features || "responses_api" in features -> ApiServerTransport.Responses
    else -> ApiServerTransport.ChatCompletions
}

/**
 * Hermes's OpenAI-compatible API server (gateway/platforms/api_server*.py), spoken with its bearer key. The key goes
 * on each request to that server only, never through a client plugin, so no other host sees it. [client] is the
 * gateway client, so a client certificate, Cloudflare Access or Pangolin token and the reverse proxy's extra headers
 * reach this address as they reach the dashboard.
 */
class ApiServerClient(private val client: HttpClient) {

    /** `/health` (no key) for the version, then `/v1/capabilities` with the key. */
    suspend fun probe(access: ApiServerAccess): ApiServerProbe {
        val health = try {
            client.get(access.url.resolve("health")) { timeout { requestTimeoutMillis = PROBE_MS } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ApiServerProbe.Unreachable(e.message ?: e::class.simpleName.orEmpty())
        }
        val healthJson = health.jsonObjectOrNull()
        if (!health.status.isSuccess() || healthJson?.str("platform") != "hermes-agent") {
            return ApiServerProbe.NotApiServer(health.status.value)
        }
        val caps = try {
            client.get(access.url.resolve("v1/capabilities")) {
                bearer(access)
                timeout { requestTimeoutMillis = PROBE_MS }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ApiServerProbe.Unreachable(e.message ?: e::class.simpleName.orEmpty())
        }
        if (caps.status.value == 401 || caps.status.value == 403) return ApiServerProbe.BadKey
        val json = caps.jsonObjectOrNull()
        if (!caps.status.isSuccess() || json == null) return ApiServerProbe.NotApiServer(caps.status.value)
        val features = json.obj("features")?.filterValues { (it as? JsonPrimitive)?.booleanOrNull == true || it is JsonObject }?.keys.orEmpty()
        return ApiServerProbe.Ok(healthJson.str("version"), json.str("model"), features, audio = "audio_api" in features)
    }

    /**
     * One turn as `POST /v1/runs` and its event stream. [sessionId] continues a chat the server keeps (the first
     * turn's run starts it); the run id comes to [onRun] first, for [answer] and [stop].
     */
    fun run(access: ApiServerAccess, input: String, sessionId: String?, onRun: (String) -> Unit): Flow<ApiServerEvent> = flow {
        val body = buildJsonObject {
            put("input", input)
            if (sessionId != null) put("session_id", sessionId)
        }
        val started = client.post(access.url.resolve("v1/runs")) {
            bearer(access)
            json(body)
        }
        val startedJson = started.jsonObjectOrNull()
        if (!started.status.isSuccess()) throw failure(started, startedJson)
        val runId = startedJson?.str("run_id") ?: throw ApiServerException("The server started no run.")
        onRun(runId)
        client.prepareGet(access.url.resolve("v1/runs/$runId/events")) {
            bearer(access)
            header(HttpHeaders.Accept, "text/event-stream")
            streaming()
        }.execute { response ->
            if (!response.status.isSuccess()) throw failure(response, null)
            readSse(response) { frame ->
                val json = frame.json() ?: return@readSse false
                val event = runEvent(json) ?: return@readSse false
                emit(event)
                event is ApiServerEvent.Done || event is ApiServerEvent.Failed
            }
        }
    }

    /** The chat a run went into (`GET /v1/runs/{id}`: its `session_id`), for the next turn to continue. */
    suspend fun runSession(access: ApiServerAccess, runId: String): String? {
        val response = client.get(access.url.resolve("v1/runs/$runId")) { bearer(access) }
        if (!response.status.isSuccess()) return null
        return response.jsonObjectOrNull()?.str("session_id")
    }

    /** Answers the run's approval request with [choice] (`once`, `session`, `always` or `deny`). */
    suspend fun answer(access: ApiServerAccess, runId: String, requestId: String?, choice: String) {
        val response = client.post(access.url.resolve("v1/runs/$runId/approval")) {
            bearer(access)
            json(buildJsonObject {
                put("choice", choice)
                if (requestId != null) put("request_id", requestId)
            })
        }
        if (!response.status.isSuccess()) throw failure(response, response.jsonObjectOrNull())
    }

    suspend fun stop(access: ApiServerAccess, runId: String) {
        runCatching { client.post(access.url.resolve("v1/runs/$runId/stop")) { bearer(access); json(buildJsonObject { }) } }
    }

    /** One turn as `POST /v1/responses` with `stream: true`, chained to [previousResponseId]. */
    fun respond(access: ApiServerAccess, input: String, previousResponseId: String?): Flow<ApiServerEvent> = flow {
        client.preparePost(access.url.resolve("v1/responses")) {
            bearer(access)
            header(HttpHeaders.Accept, "text/event-stream")
            json(buildJsonObject {
                put("input", input)
                put("stream", true)
                if (previousResponseId != null) put("previous_response_id", previousResponseId)
            })
            streaming()
        }.execute { response ->
            if (!response.status.isSuccess()) throw failure(response, response.jsonObjectOrNull())
            readSse(response) { frame ->
                val event = frame.json()?.let { responsesEvent(frame, it) } ?: return@readSse false
                emit(event)
                event is ApiServerEvent.Done || event is ApiServerEvent.Failed
            }
        }
    }

    /** One turn as `POST /v1/chat/completions` with the whole chat in [history]; the server keeps nothing between. */
    fun complete(access: ApiServerAccess, history: List<ApiServerMessage>): Flow<ApiServerEvent> = flow {
        client.preparePost(access.url.resolve("v1/chat/completions")) {
            bearer(access)
            header(HttpHeaders.Accept, "text/event-stream")
            json(buildJsonObject {
                put("model", "hermes-agent")
                put("stream", true)
                put("messages", buildJsonArray {
                    history.forEach { m -> add(buildJsonObject { put("role", m.role); put("content", m.text) }) }
                })
            })
            streaming()
        }.execute { response ->
            if (!response.status.isSuccess()) throw failure(response, response.jsonObjectOrNull())
            var ended = false
            readSse(response) { frame ->
                val event = chatCompletionEvent(frame, frame.json()) ?: return@readSse false
                emit(event)
                ended = event is ApiServerEvent.Done || event is ApiServerEvent.Failed
                ended
            }
            if (!ended) emit(ApiServerEvent.Done())
        }
    }

    /** The chats the server keeps (`GET /api/sessions`), newest first as it lists them. */
    suspend fun sessions(access: ApiServerAccess, limit: Int = 50): List<ApiServerSession> {
        val response = client.get(access.url.resolve("api/sessions")) {
            bearer(access)
            parameter("limit", limit)
        }
        val json = response.jsonObjectOrNull()
        if (!response.status.isSuccess() || json == null) throw failure(response, json)
        val rows = (json["data"] as? JsonArray) ?: (json["sessions"] as? JsonArray) ?: JsonArray(emptyList())
        return rows.mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            ApiServerSession(
                id, o.str("title")?.takeIf { it.isNotBlank() }, o.str("preview")?.takeIf { it.isNotBlank() },
                (o["last_active"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
                (o["message_count"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull(),
            )
        }
    }

    /** What was said in a kept chat: the user's and the agent's words, tool traffic left out. */
    suspend fun messages(access: ApiServerAccess, sessionId: String): List<ApiServerMessage> {
        val response = client.get(access.url.resolve("api/sessions/$sessionId/messages")) { bearer(access) }
        val json = response.jsonObjectOrNull()
        if (!response.status.isSuccess() || json == null) throw failure(response, json)
        return (json["data"] as? JsonArray).orEmpty().mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            val role = o.str("role")?.takeIf { it == "user" || it == "assistant" } ?: return@mapNotNull null
            val text = o["content"].asText()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ApiServerMessage(role, text)
        }
    }

    /** The server's scheduled jobs (`GET /api/jobs`), paused ones too. */
    suspend fun jobs(access: ApiServerAccess): List<ApiServerJob> {
        val response = client.get(access.url.resolve("api/jobs")) {
            bearer(access)
            parameter("include_disabled", "true")
        }
        val json = response.jsonObjectOrNull()
        if (!response.status.isSuccess() || json == null) throw failure(response, json)
        return (json["jobs"] as? JsonArray).orEmpty().mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            ApiServerJob(
                id = id,
                name = o.str("name")?.takeIf { it.isNotBlank() } ?: id,
                schedule = o.str("schedule_display") ?: (o["schedule"] as? JsonPrimitive)?.contentOrNull
                    ?: o.obj("schedule")?.str("display").orEmpty(),
                enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull ?: (o.str("state") != "paused"),
                state = o.str("state"),
                nextRunAt = o.str("next_run_at"),
                lastRunAt = o.str("last_run_at"),
                lastStatus = o.str("last_status"),
            )
        }
    }

    /** Pauses, resumes or runs a job now. */
    suspend fun jobAction(access: ApiServerAccess, jobId: String, action: ApiServerJobAction) {
        val response = client.post(access.url.resolve("api/jobs/$jobId/${action.path}")) {
            bearer(access)
            json(buildJsonObject { })
        }
        if (!response.status.isSuccess()) throw failure(response, response.jsonObjectOrNull())
    }

    suspend fun deleteJob(access: ApiServerAccess, jobId: String) {
        val response = client.delete(access.url.resolve("api/jobs/$jobId")) { bearer(access) }
        if (!response.status.isSuccess()) throw failure(response, response.jsonObjectOrNull())
    }

    private fun HttpRequestBuilder.bearer(access: ApiServerAccess) {
        header(HttpHeaders.Authorization, "Bearer ${access.key}")
    }

    private fun HttpRequestBuilder.json(body: JsonObject) {
        contentType(ContentType.Application.Json)
        setBody(body.toString())
    }

    /** A turn can think for minutes between events: no overall limit, only a long silence ends it. */
    private fun HttpRequestBuilder.streaming() = timeout {
        requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
        socketTimeoutMillis = STREAM_SILENCE_MS
    }

    private suspend fun readSse(response: HttpResponse, onFrame: suspend (SseFrame) -> Boolean) {
        val channel = response.bodyAsChannel()
        val reader = SseReader()
        while (true) {
            val line = channel.readUTF8Line() ?: break
            val frame = reader.line(line) ?: continue
            if (onFrame(frame)) return
        }
        reader.flush()?.let { if (onFrame(it)) return }
        throw ApiServerException("The server ended the reply early.")
    }

    private suspend fun failure(response: HttpResponse, json: JsonObject?): ApiServerException {
        val body = json ?: response.jsonObjectOrNull()
        val message = body?.obj("error")?.str("message") ?: body?.str("error") ?: body?.str("detail")
        val status = response.status.value
        return ApiServerException(
            when {
                status == 401 -> "The API server turned the key down."
                message != null -> message
                else -> "The API server answered HTTP $status."
            },
            status,
        )
    }

    private companion object {
        const val PROBE_MS = 10_000L
        const val STREAM_SILENCE_MS = 10 * 60_000L
    }
}

enum class ApiServerJobAction(val path: String) { Pause("pause"), Resume("resume"), Run("run") }

private fun SseFrame.json(): JsonObject? = runCatching { HermesJson.parseToJsonElement(data) as? JsonObject }.getOrNull()

internal suspend fun HttpResponse.jsonObjectOrNull(): JsonObject? =
    runCatching { HermesJson.parseToJsonElement(bodyAsText()) as? JsonObject }.getOrNull()
