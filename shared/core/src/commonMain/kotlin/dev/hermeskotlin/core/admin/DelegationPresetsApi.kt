package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The advanced-delegation plugin's saved route presets: their names and the one in use. Contents never cross. */
@Serializable
data class DelegationPresets(val names: List<String> = emptyList(), val active: String? = null)

/**
 * The official advanced-delegation plugin's presets (`/api/plugins/advanced-delegation/presets`, its dashboard
 * api.py): a preset is a saved copy of the profile's `delegation:` setup (which model or profile each subagent
 * route uses). Use one, save the current setup under a name, rename or delete one. Only names are sent; the
 * plugin keeps what's in them (keys included) on the gateway.
 */
class DelegationPresetsApi(client: HttpClient) : AdminRest(client) {

    suspend fun list(url: GatewayUrl, profile: String?): ApiResult<DelegationPresets> = getJson(url, PATH, profile)

    suspend fun use(url: GatewayUrl, profile: String?, name: String) = change(url, profile, body("use", name))

    /** Saves the current delegation setup as [name]; [overwrite] replaces a preset of that name. */
    suspend fun save(url: GatewayUrl, profile: String?, name: String, overwrite: Boolean) = change(url, profile, body("save", name, overwrite = overwrite))

    suspend fun rename(url: GatewayUrl, profile: String?, name: String, newName: String) = change(url, profile, body("rename", name, newName))

    suspend fun delete(url: GatewayUrl, profile: String?, name: String) = change(url, profile, body("delete", name))

    private suspend fun change(url: GatewayUrl, profile: String?, body: JsonObject): ApiResult<DelegationPresets> =
        sendJson<JsonObject, DelegationPresets>(url, Verb.Post, PATH, profile, body)

    companion object {
        const val PLUGIN = "advanced-delegation"
        private const val PATH = "api/plugins/$PLUGIN/presets"

        internal fun body(action: String, name: String, newName: String = "", overwrite: Boolean = false): JsonObject = buildJsonObject {
            put("action", action)
            put("name", name.trim())
            if (action == "rename") put("new_name", newName.trim())
            if (overwrite) put("overwrite", true)
        }
    }
}
