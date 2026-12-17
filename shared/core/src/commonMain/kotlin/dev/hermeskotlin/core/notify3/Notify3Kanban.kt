package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A Kanban card as the gateway's kanban plugin lists it (`GET /api/plugins/kanban/board`, `plugin_api.py` `_task_dict`). */
@Serializable
data class Notify3Card(
    val id: String,
    val title: String = "",
    val status: String = "",
    val assignee: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    /** Why it's blocked: `needs_input` when a bot asks the user something, else `dependency`, `capability`, `transient`. */
    @SerialName("block_kind") val blockKind: String? = null,
    @SerialName("latest_summary") val latestSummary: String? = null,
    @SerialName("last_failure_error") val lastFailureError: String? = null,
    @SerialName("completed_at") val completedAt: Long? = null,
    @SerialName("session_id") val sessionId: String? = null,
)

@Serializable
private data class BoardColumn(val name: String = "", val tasks: List<Notify3Card> = emptyList())

@Serializable
private data class Board(val columns: List<BoardColumn> = emptyList())

@Serializable
private data class CardReply(val task: Notify3Card? = null)

/**
 * The few Kanban plugin routes the alerts use: the board, one card, a comment, and moving a card back to `ready`.
 * Every gateway from the plugin's first dashboard version has them (`plugins/kanban/dashboard/plugin_api.py`).
 */
class Notify3KanbanApi(private val client: HttpClient) {
    /** The board's cards (the active board, or [board]); [ApiResult.Failed] 404 when the gateway has no Kanban. */
    suspend fun cards(url: GatewayUrl, board: String? = null): ApiResult<List<Notify3Card>> = apiCall {
        client.get(url.resolve("api/plugins/kanban/board")) { board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) } }
    }.map { response -> lenient.decodeFromString<Board>(response.bodyAsText()).columns.flatMap { it.tasks } }

    /** One card as it is now. */
    suspend fun card(url: GatewayUrl, id: String, board: String? = null): ApiResult<Notify3Card?> = apiCall {
        client.get(url.resolve("api/plugins/kanban/tasks/${id.encodeURLPathPart()}")) { board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) } }
    }.map { response ->
        val obj = lenient.parseToJsonElement(response.bodyAsText()) as? JsonObject
        // `{task: {...}, ...}` on current gateways; a bare card on older ones.
        val task = obj?.get("task") as? JsonObject ?: obj
        task?.let { runCatching { lenient.decodeFromJsonElement(Notify3Card.serializer(), it) }.getOrNull() }
    }

    suspend fun comment(url: GatewayUrl, id: String, body: String, board: String? = null): ApiResult<Unit> = apiCall {
        client.post(url.resolve("api/plugins/kanban/tasks/${id.encodeURLPathPart()}/comments")) {
            board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("body", body) }.toString())
        }
    }.map { }

    suspend fun move(url: GatewayUrl, id: String, status: String, board: String? = null): ApiResult<Unit> = apiCall {
        client.patch(url.resolve("api/plugins/kanban/tasks/${id.encodeURLPathPart()}")) {
            board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("status", status) }.toString())
        }
    }.map { }

    /**
     * Answers card [id]'s question with [text], once: only while the card is still blocked on the same question
     * ([asked], the [notify3CardMark] the notification showed), the answer goes as a comment and the card back to
     * `ready`. A retry after the card moved on does nothing and says [Notify3Answer.MovedOn].
     */
    suspend fun answerOnce(url: GatewayUrl, id: String, asked: String, text: String, board: String? = null): Notify3Answer {
        val now = when (val read = card(url, id, board)) {
            is ApiResult.Success -> read.value ?: return Notify3Answer.MovedOn
            is ApiResult.Failed -> return if (read.status == 404) Notify3Answer.MovedOn else Notify3Answer.Failed
            else -> return Notify3Answer.Failed
        }
        if (notify3CardMark(now) != asked) return Notify3Answer.MovedOn
        if (comment(url, id, text, board) !is ApiResult.Success) return Notify3Answer.Failed
        return if (move(url, id, "ready", board) is ApiResult.Success) Notify3Answer.Sent else Notify3Answer.Failed
    }

    private companion object {
        val lenient = Json(HermesJson) { coerceInputValues = true; ignoreUnknownKeys = true; isLenient = true }
    }
}

enum class Notify3Answer { Sent, MovedOn, Failed }

/** What a card's alert is about. */
enum class Notify3CardAlert { Asks, Stopped, Finished }

/**
 * What tells one blocked state of a card from another: its status, why it's blocked, and the start of what the bot
 * last said. A card blocked again on a new question marks differently, so it's told again.
 */
fun notify3CardMark(card: Notify3Card): String =
    listOf(card.status, card.blockKind.orEmpty(), (card.latestSummary ?: card.lastFailureError).orEmpty().take(100)).joinToString("|")

/**
 * The alerts between the board last seen ([before], card id → [notify3CardMark]) and [now]: a bot asking the user
 * (blocked, `needs_input`), a card stopping (blocked for another reason), a bot finishing one (done, with an assignee,
 * not one the user marked done here: [mine]). [before] null is the first look: it only records, so old news isn't
 * told after a restart or a reconnect.
 */
fun notify3KanbanAlerts(before: Map<String, String>?, now: List<Notify3Card>, mine: Set<String> = emptySet()): List<Pair<Notify3Card, Notify3CardAlert>> {
    before ?: return emptyList()
    return now.mapNotNull { card ->
        val mark = notify3CardMark(card)
        if (before[card.id] == mark) return@mapNotNull null
        val alert = when (card.status) {
            "blocked" -> if (card.blockKind == "needs_input") Notify3CardAlert.Asks else Notify3CardAlert.Stopped
            "done" -> Notify3CardAlert.Finished.takeIf { !card.assignee.isNullOrBlank() && card.id !in mine && before[card.id]?.startsWith("done|") != true }
            else -> null
        } ?: return@mapNotNull null
        card to alert
    }
}

/** The marks of [cards], what the next look compares with. */
fun notify3KanbanMarks(cards: List<Notify3Card>): Map<String, String> = cards.associate { it.id to notify3CardMark(it) }
