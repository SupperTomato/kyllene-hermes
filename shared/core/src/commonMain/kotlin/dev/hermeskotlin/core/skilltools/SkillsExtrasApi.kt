package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.AdminAck
import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A hub skill whose source moved on since it was installed (`GET /api/skills/hub/updates`). */
@Serializable
data class HubSkillUpdate(val name: String = "", val identifier: String = "", val source: String = "")

/** A skill's SKILL.md as `GET /api/skills/content` reads it. */
@Serializable
data class SkillContent(val name: String = "", val content: String = "", val path: String = "")

/**
 * The skill routes past the switch and the hub browser (hermes_cli/web_routers/skills.py): the hub's update check, and creating a skill the way the
 * dashboard's editor does (`POST /api/skills`, through `skill_manage`'s own write path).
 */
class SkillsExtrasApi(client: HttpClient) : AdminRest(client) {

    /** The installed hub skills with a newer version at their source; it reads every source, so it may be slow. */
    suspend fun hubUpdates(url: GatewayUrl, profile: String?): ApiResult<List<HubSkillUpdate>> =
        getJson<UpdatesResponse>(url, "api/skills/hub/updates", profile) { slow() }.map { it.updates }

    suspend fun create(url: GatewayUrl, profile: String?, name: String, content: String, category: String?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/skills", profile, buildJsonObject {
            put("name", name)
            put("content", content)
            category?.takeIf { it.isNotBlank() }?.let { put("category", it) }
            profile?.let { put("profile", it) }
        })

    suspend fun content(url: GatewayUrl, profile: String?, name: String): ApiResult<SkillContent> =
        getJson(url, "api/skills/content", profile) { parameter("name", name) }

    @Serializable
    private data class UpdatesResponse(val updates: List<HubSkillUpdate> = emptyList())
}
