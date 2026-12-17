package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** `GET /api/sessions/stats`: how many chats the profile keeps, archived and by where they came from. */
@Serializable
data class SessionStats(
    val total: Int = 0,
    @SerialName("active_store") val active: Int = 0,
    val archived: Int = 0,
    val messages: Long = 0,
    @SerialName("by_source") val bySource: Map<String, Int> = emptyMap(),
)

/** What a prune matched (a dry run) or removed; open chats are never pruned and are counted apart. */
@Serializable
data class PruneResult(
    val ok: Boolean = false,
    val removed: Int = 0,
    val matched: Int? = null,
    @SerialName("skipped_open") val skippedOpen: Int = 0,
)

/**
 * Tidying a profile's chats on the gateway (sessions.py): counts, deleting the empty ones, and pruning old ones
 * (always previewed first with a dry run). Picking several chats to delete is the sidebar's own selection.
 */
class HousekeepingApi(client: HttpClient) : AdminRest(client) {

    suspend fun stats(url: GatewayUrl, profile: String?): ApiResult<SessionStats> = getJson(url, "api/sessions/stats", profile)

    /** Chats with no messages at all that have ended and aren't archived: what [deleteEmpty] removes. */
    suspend fun emptyCount(url: GatewayUrl, profile: String?): ApiResult<Int> =
        getJson<JsonObject>(url, "api/sessions/empty/count", profile).map { it["count"]?.jsonPrimitive?.int ?: 0 }

    suspend fun deleteEmpty(url: GatewayUrl, profile: String?): ApiResult<Int> =
        sendJson<JsonObject, JsonObject>(url, Verb.Delete, "api/sessions/empty", profile, null)
            .map { (it["deleted"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0 }

    /** Ended chats last active more than [olderThanDays] ago; [dryRun] only counts them. */
    suspend fun prune(url: GatewayUrl, profile: String?, olderThanDays: Int, dryRun: Boolean): ApiResult<PruneResult> =
        sendJson<JsonObject, PruneResult>(url, Verb.Post, "api/sessions/prune", null, buildJsonObject {
            put("older_than_days", olderThanDays)
            put("dry_run", dryRun)
            profile?.let { put("profile", it) }
        }) { slow() }

    companion object {
        val PRUNE_DAYS = listOf(30, 90, 180, 365)
    }
}
