package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One mixture-of-agents slot: a provider and model, and whether it takes part. */
data class MoaSlot(val provider: String, val model: String, val enabled: Boolean = true)

/** One mixture-of-agents preset: the models asked and the one that merges their answers. */
data class MoaPreset(val name: String, val references: List<MoaSlot>, val aggregator: MoaSlot, val enabled: Boolean = true)

/**
 * `GET /api/model/moa`, kept whole ([raw]) so a save sends back every field it didn't change; [presets] and
 * [defaultPreset] are what the page shows and edits.
 */
data class MoaConfig(val raw: JsonObject, val presets: List<MoaPreset>, val defaultPreset: String) {

    /** This config with [preset] in place of the one of its name, as `PUT /api/model/moa` takes it. */
    fun with(preset: MoaPreset, makeDefault: Boolean = false): MoaConfig {
        val presetsRaw = (raw["presets"] as? JsonObject).orEmpty()
        val old = (presetsRaw[preset.name] as? JsonObject).orEmpty()
        val updated = JsonObject(
            old + mapOf(
                "reference_models" to JsonArray(preset.references.mapIndexed { i, slot -> slot.toJson((old["reference_models"] as? JsonArray)?.getOrNull(i) as? JsonObject) }),
                "aggregator" to preset.aggregator.toJson(old["aggregator"] as? JsonObject),
                "enabled" to JsonPrimitive(preset.enabled),
            ),
        )
        val nextRaw = JsonObject(
            raw + mapOf("presets" to JsonObject(presetsRaw + (preset.name to updated))) +
                (if (makeDefault) mapOf("default_preset" to JsonPrimitive(preset.name)) else emptyMap()),
        )
        return parseMoa(nextRaw)
    }

    companion object {
        fun parseMoa(raw: JsonObject): MoaConfig {
            val presets = (raw["presets"] as? JsonObject).orEmpty().mapNotNull { (name, value) ->
                val preset = value as? JsonObject ?: return@mapNotNull null
                MoaPreset(
                    name = name,
                    references = (preset["reference_models"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toSlot() },
                    aggregator = (preset["aggregator"] as? JsonObject)?.toSlot() ?: MoaSlot("", ""),
                    enabled = (preset["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
                )
            }
            return MoaConfig(raw, presets, (raw["default_preset"] as? JsonPrimitive)?.contentOrNull ?: presets.firstOrNull()?.name.orEmpty())
        }
    }
}

private fun JsonObject.toSlot() = MoaSlot(
    provider = (this["provider"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
    model = (this["model"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
    enabled = (this["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
)

/** The slot as JSON, keeping what [old] had beside it (a reasoning effort). */
private fun MoaSlot.toJson(old: JsonObject?) = JsonObject(
    old.orEmpty() + mapOf("provider" to JsonPrimitive(provider), "model" to JsonPrimitive(model), "enabled" to JsonPrimitive(enabled)),
)

/** What the user declared a model can do (`model_overrides.<provider>.<model>`); null where Hermes's catalog decides. */
data class ModelCapabilityOverride(
    val provider: String,
    val model: String,
    val vision: Boolean? = null,
    val tools: Boolean? = null,
    val reasoning: Boolean? = null,
)

/** The capability keys Hermes reads from `model_overrides` (agent/models_dev.py `_override_to_catalog_shape`). */
enum class ModelCapability(val key: String) { Vision("supports_vision"), Tools("supports_tools"), Reasoning("supports_reasoning") }

/** Every declared override in `model_overrides` (a provider's `_default` left out). */
fun modelOverrides(config: JsonObject): List<ModelCapabilityOverride> =
    (config["model_overrides"] as? JsonObject).orEmpty().flatMap { (provider, models) ->
        (models as? JsonObject).orEmpty().filterKeys { it != "_default" }.mapNotNull { (model, entry) ->
            val e = entry as? JsonObject ?: return@mapNotNull null
            fun flag(c: ModelCapability) = (e[c.key] as? JsonPrimitive)?.booleanOrNull
            ModelCapabilityOverride(provider, model, flag(ModelCapability.Vision), flag(ModelCapability.Tools), flag(ModelCapability.Reasoning))
        }
    }

/** The mixture-of-agents setup and the per-model capability overrides, on the gateway's dashboard routes. */
class ModelsAdminApi(client: HttpClient) : AdminRest(client) {

    suspend fun moa(url: GatewayUrl, profile: String?): ApiResult<MoaConfig> =
        when (val r = getJson<JsonObject>(url, "api/model/moa", profile)) {
            is ApiResult.Success -> ApiResult.Success(MoaConfig.parseMoa(r.value))
            else -> @Suppress("UNCHECKED_CAST") (r as ApiResult<MoaConfig>)
        }

    /** Saves [config] whole; the gateway refuses (422) a preset with a half-filled slot rather than repair it. */
    suspend fun saveMoa(url: GatewayUrl, profile: String?, config: MoaConfig): ApiResult<JsonObject> =
        sendJson<JsonObject, JsonObject>(url, Verb.Put, "api/model/moa", profile, JsonObject(config.raw - "profile"))

    /** The config as saved (no defaults filled in), for the overrides. */
    suspend fun savedConfig(url: GatewayUrl, profile: String?): ApiResult<JsonObject> =
        getJson(url, "api/config", profile) { parameter("include_defaults", false) }

    /**
     * Declares [capability] of [model] on [provider] as [value], merged into the config (`PUT /api/config` deep-merges,
     * so nothing else changes). An override can be changed but not removed this way.
     */
    suspend fun setCapability(url: GatewayUrl, profile: String?, provider: String, model: String, capability: ModelCapability, value: Boolean): ApiResult<JsonObject> =
        sendJson<JsonObject, JsonObject>(
            url, Verb.Put, "api/config", profile,
            buildJsonObject {
                putJsonObject("config") {
                    putJsonObject("model_overrides") {
                        putJsonObject(provider) {
                            putJsonObject(model) { put(capability.key, value) }
                        }
                    }
                }
                profile?.let { put("profile", it) }
            },
        )
}

private fun JsonObject?.orEmpty(): JsonObject = this ?: JsonObject(emptyMap())
