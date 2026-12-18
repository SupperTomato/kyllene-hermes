package dev.hermeskotlin.core.kanban4

import dev.hermeskotlin.core.admin.AdminJson
import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.admin.KanbanBoards
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The kanban plugin's board routes (`/api/plugins/kanban/…`, plugins/kanban/dashboard/plugin_api.py): the board and
 * one task read, and the changes the native board makes — create, move, assign, comment, and boards made, renamed
 * and archived. Every call names its board, so the app never moves the gateway's current one by reading another.
 */
class Kanban4Api(client: HttpClient) : AdminRest(client) {

    suspend fun boards(url: GatewayUrl, profile: String?): ApiResult<KanbanBoards> = getJson(url, path("boards"), profile)

    suspend fun board(url: GatewayUrl, profile: String?, board: String?): ApiResult<Kanban4BoardView> =
        getJson(url, path("board"), profile) { board(board) }

    suspend fun task(url: GatewayUrl, profile: String?, board: String?, id: String): ApiResult<Kanban4TaskDetail> =
        getJson(url, path("tasks/${id.encodeURLPathPart()}"), profile) { board(board) }

    /** Creates a task; [triage] puts it in Triage for the orchestrator to specify. Answers with the new task. */
    suspend fun create(url: GatewayUrl, profile: String?, board: String?, title: String, body: String?, assignee: String?, triage: Boolean = false): ApiResult<Kanban4Task?> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, path("tasks"), profile, buildJsonObject {
            put("title", title.trim())
            body?.trim()?.takeIf { it.isNotEmpty() }?.let { put("body", it) }
            assignee?.trim()?.takeIf { it.isNotEmpty() }?.let { put("assignee", it) }
            if (triage) put("triage", true)
        }) { board(board) }.map { reply -> reply["task"]?.let { runCatching { AdminJson.decodeFromJsonElement(Kanban4Task.serializer(), it) }.getOrNull() } }

    /** Moves a task to [status] (one of [Kanban4Workflow.movesFrom] its lane). */
    suspend fun move(url: GatewayUrl, profile: String?, board: String?, id: String, status: String): ApiResult<Unit> =
        patch(url, profile, board, "tasks/${id.encodeURLPathPart()}", buildJsonObject { put("status", status) })

    /** Gives a task to [assignee]; blank takes it from whoever has it. */
    suspend fun assign(url: GatewayUrl, profile: String?, board: String?, id: String, assignee: String): ApiResult<Unit> =
        patch(url, profile, board, "tasks/${id.encodeURLPathPart()}", buildJsonObject { put("assignee", assignee.trim()) })

    suspend fun comment(url: GatewayUrl, profile: String?, board: String?, id: String, body: String): ApiResult<Unit> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, path("tasks/${id.encodeURLPathPart()}/comments"), profile, buildJsonObject { put("body", body.trim()) }) {
            board(board)
        }.map { }

    /** Makes a board; [switch] also makes it the gateway's current one. */
    suspend fun createBoard(url: GatewayUrl, profile: String?, slug: String, name: String, switch: Boolean = false): ApiResult<Unit> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, path("boards"), profile, buildJsonObject {
            put("slug", slug)
            put("name", name.trim())
            if (switch) put("switch", true)
        }).map { }

    /** Renames a board (its slug stays). */
    suspend fun renameBoard(url: GatewayUrl, profile: String?, slug: String, name: String): ApiResult<Unit> =
        patch(url, profile, null, "boards/${slug.encodeURLPathPart()}", buildJsonObject { put("name", name.trim()) })

    /** Archives a board: the plugin's default delete, which keeps its tasks on disk. */
    suspend fun archiveBoard(url: GatewayUrl, profile: String?, slug: String): ApiResult<Unit> =
        sendJson<JsonObject, JsonObject>(url, Verb.Delete, path("boards/${slug.encodeURLPathPart()}"), profile, null).map { }

    private suspend fun patch(url: GatewayUrl, profile: String?, board: String?, route: String, body: JsonObject): ApiResult<Unit> = apiCall {
        client.patch(url.resolve(path(route))) {
            profile(profile)
            board(board)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }.map { it.bodyAsText(); Unit }

    private fun HttpRequestBuilder.board(board: String?) {
        board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) }
    }

    companion object {
        private fun path(route: String) = "api/plugins/kanban/$route"
    }
}

/** The board's live tail: what changed on it, as it happens, while the board is open. */
fun interface Kanban4Events {
    /**
     * The `/events` socket of [board] from the event after [since]; it ends when the socket closes (the caller decides
     * whether to open it again) and throws when it can't be opened.
     */
    fun tail(url: GatewayUrl, profile: String?, board: String?, since: Long?): Flow<Kanban4EventBatch>
}

/**
 * [Kanban4Events] over the gateway: a single-use ticket (`/api/auth/ws-ticket`, 30 s) opens the plugin's socket. Plugin
 * sockets take a native client's ticket only as `?ticket=` (the scoped subprotocol ticket is for browsers), so it rides
 * in the address; being single-use, a logged copy opens nothing.
 */
class GatewayKanban4Events(private val client: HttpClient, private val auth: AuthApi) : Kanban4Events {
    override fun tail(url: GatewayUrl, profile: String?, board: String?, since: Long?): Flow<Kanban4EventBatch> = flow {
        val ticket = when (val minted = auth.mintWsTicket(url)) {
            is ApiResult.Success -> minted.value.ticket
            else -> error("no socket ticket")
        }
        val session = client.webSocketSession(url.siblingSocketUrl("api/plugins/kanban/events")) {
            parameter("ticket", ticket)
            profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) }
            board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) }
            since?.let { parameter("since", it) }
        }
        try {
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                val batch = runCatching { AdminJson.decodeFromString(Kanban4EventBatch.serializer(), frame.readText()) }.getOrNull() ?: continue
                emit(batch)
            }
        } finally {
            runCatching { session.close() }
        }
    }
}
