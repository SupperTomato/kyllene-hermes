package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.admin.AdminAck
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A memory the agent may not rewrite or remove: its text (or the part of an entry it matches) and which file. */
@Serializable
data class MemoryPin(
    val id: String = "",
    val text: String = "",
    val target: String = "memory",
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("expires_at") val expiresAt: Double? = null,
)

/** Where a memory came from: the chat whose turn saved it, and when. */
@Serializable
data class MemoryProvenance(
    val text: String = "",
    val target: String = "memory",
    val action: String = "add",
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("session_title") val sessionTitle: String? = null,
    val profile: String? = null,
    val at: Double = 0.0,
)

/** A chat marked incognito: the agent's memory tool is refused there. */
@Serializable
data class IncognitoMark(
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("expires_at") val expiresAt: Double? = null,
)

/** Everything the memory guard plugin keeps for a profile. */
@Serializable
data class MemoryGuardStatus(
    val version: String = "",
    val pins: List<MemoryPin> = emptyList(),
    val provenance: List<MemoryProvenance> = emptyList(),
    val incognito: List<IncognitoMark> = emptyList(),
    /** Days a pin, an incognito mark or a provenance row lasts. */
    @SerialName("mark_days") val markDays: Int = 30,
) {
    /** The pin covering [entry]: its text is the entry's, or part of it. */
    fun pinFor(entry: String): MemoryPin? {
        val e = entry.normalized()
        return pins.firstOrNull { pin -> pin.text.normalized().let { it.isNotEmpty() && (e == it || e.contains(it)) } }
    }

    /** The newest provenance row for [entry]: what was saved is the entry, or the entry grew out of it. */
    fun provenanceFor(entry: String): MemoryProvenance? {
        val e = entry.normalized()
        if (e.isEmpty()) return null
        return provenance.filter { row -> row.text.normalized().let { it.isNotEmpty() && (it == e || e.contains(it) || it.contains(e)) } }
            .maxByOrNull { it.at }
    }

    fun isIncognito(sessionId: String?): Boolean = sessionId != null && incognito.any { it.sessionId == sessionId }

    private fun String.normalized() = replace(Regex("""<!--.*?-->"""), " ").replace(Regex("""\s+"""), " ").trim()
}

/**
 * Pins, provenance and incognito chats through the `kyllene-memory-guard` gateway plugin
 * (server-patches/port3-memory-bots): a `pre_tool_call` hook refuses the memory tool's replace or remove of a pinned
 * memory and every memory write in an incognito chat, and a `post_tool_call` hook notes which chat saved what. Without
 * the plugin every call here is a 404, which the app reads as "not installed".
 */
class MemoryGuardApi(client: HttpClient) : AdminRest(client) {

    suspend fun status(url: GatewayUrl, profile: String?): ApiResult<MemoryGuardStatus> = getJson(url, "$BASE/status", profile)

    suspend fun pin(url: GatewayUrl, profile: String?, text: String, target: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "$BASE/pins", profile, buildJsonObject {
            put("text", text)
            put("target", target)
        })

    suspend fun unpin(url: GatewayUrl, profile: String?, id: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "$BASE/pins/${id.encodeURLPathPart()}", profile, null)

    /** Marks the stored chat [sessionId] incognito, or not. */
    suspend fun setIncognito(url: GatewayUrl, profile: String?, sessionId: String, on: Boolean): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "$BASE/incognito", profile, buildJsonObject {
            put("session_id", sessionId)
            put("on", on)
        })

    companion object {
        const val PLUGIN = "kyllene-memory-guard"
        private const val BASE = "api/plugins/$PLUGIN"

        /** The answer means the plugin isn't on the gateway (or not enabled). */
        fun missing(result: ApiResult<*>): Boolean = result is ApiResult.Failed && (result.status == 404 || result.status == 405)
    }
}
