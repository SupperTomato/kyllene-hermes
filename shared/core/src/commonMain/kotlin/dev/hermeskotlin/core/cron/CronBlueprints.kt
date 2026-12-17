package dev.hermeskotlin.core.cron

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * A ready-made automation (`GET /api/cron/blueprints`, cron/blueprint_catalog.py): a form whose [fields] fill a
 * prompt and a schedule on the gateway.
 */
@Serializable
data class CronBlueprint(
    val key: String = "",
    val title: String = "",
    val description: String = "",
    val category: String = "",
    val fields: List<BlueprintField> = emptyList(),
)

/** One slot of a blueprint's form: [type] `text`, `time` (`HH:MM`), or `enum`/`weekdays`, picked from [options]. */
@Serializable
data class BlueprintField(
    val name: String = "",
    val type: String = "text",
    val label: String = "",
    val default: JsonElement? = null,
    val options: List<String> = emptyList(),
    val optional: Boolean = false,
    val help: String? = null,
) {
    /** The default as the text its field starts with. */
    val defaultText: String get() = (default as? JsonPrimitive)?.content.orEmpty()

    /** Picked from [options] rather than typed. */
    val isChoice: Boolean get() = options.isNotEmpty()
}

/** What `POST /api/cron/jobs/{id}/cancel` answers: whether a run was going and was stopped. */
@Serializable
data class CronCancel(val cancelled: Boolean = false)

/**
 * Starting a scheduled job from a blueprint, and stopping a job's run that's going now (cron.py). Creating, editing
 * and the rest are [CronApi]'s.
 */
class CronBlueprintsApi(private val client: HttpClient) {

    suspend fun blueprints(url: GatewayUrl, profile: String?): ApiResult<List<CronBlueprint>> = apiCall {
        client.get(url.resolve("api/cron/blueprints")) { parameter("profile", profile) }
    }.map { lenient.decodeFromString<Blueprints>(it.bodyAsText()).blueprints }

    /** Fills [key]'s slots with [values] and makes the job; a slot the gateway rejects is a 422 with the reason. */
    suspend fun instantiate(url: GatewayUrl, profile: String?, key: String, values: Map<String, String>): ApiResult<CronJob> = apiCall {
        client.post(url.resolve("api/cron/blueprints/instantiate")) {
            // The route's own default is the `default` profile, so the one the chats use is always named.
            parameter("profile", profile ?: "default")
            contentType(ContentType.Application.Json)
            setBody(instantiateBody(key, values))
        }
    }.map { lenient.decodeFromString<CronJob>(it.bodyAsText()) }

    /** Stops the job's run in progress; its schedule stays. [CronCancel.cancelled] is false when none was running. */
    suspend fun cancelRun(url: GatewayUrl, jobId: String, profile: String?): ApiResult<CronCancel> = apiCall {
        client.post(url.resolve("api/cron/jobs/${jobId.encodeURLPathPart()}/cancel")) { parameter("profile", profile) }
    }.map { lenient.decodeFromString<CronCancel>(it.bodyAsText()) }

    @Serializable
    private data class Blueprints(val blueprints: List<CronBlueprint> = emptyList())

    companion object {
        private val lenient = Json(HermesJson) { coerceInputValues = true }

        /** Blank slots are left out, so the blueprint's own default applies. */
        internal fun instantiateBody(key: String, values: Map<String, String>): JsonObject = buildJsonObject {
            put("blueprint", key)
            putJsonObject("values") {
                values.filterValues { it.isNotBlank() }.forEach { (k, v) -> put(k, v.trim()) }
            }
        }
    }
}
