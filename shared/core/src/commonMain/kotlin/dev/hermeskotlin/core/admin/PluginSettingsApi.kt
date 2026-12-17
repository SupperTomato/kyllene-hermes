package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * One setting a plugin's manifest declares in its `config_schema`, as `plugins.manage list` renders it
 * (hermes_cli/plugins_settings/fields.py): [type] is `string`, `number`, `boolean`, `enum` (with [choices]),
 * `json` (a list or an object) or `secret`. A secret never carries its value: only the `.env` name it's kept
 * under ([env]) and whether it's set ([hasValue]).
 */
@Serializable
data class PluginSettingField(
    val key: String,
    val type: String = "string",
    val label: String = key,
    val description: String = "",
    val required: Boolean = false,
    val env: String? = null,
    @SerialName("has_value") val hasValue: Boolean = false,
    val choices: List<String> = emptyList(),
    val default: JsonElement? = null,
    val value: JsonElement? = null,
) {
    val secret: Boolean get() = type == "secret"
}

/** An installed plugin that declares settings: its canonical registry [key] (what saving names) and its [name]. */
data class PluginSettingsEntry(val key: String, val name: String, val fields: List<PluginSettingField>)

/** Why a typed value can't be saved as its field's type. */
enum class PluginSettingProblem { NotANumber, NotJson, NotAChoice, Required }

/**
 * What one field of the settings form holds while it's edited, as text (a switch as `true`/`false`), and the
 * value it saves as. A secret's text is a new value to store; empty leaves the stored one as it is.
 */
object PluginSettingValues {

    /** The text a field starts with: its current value, else its default; a secret starts empty. */
    fun initialText(field: PluginSettingField): String {
        if (field.secret) return ""
        val value = field.value?.takeUnless { it is JsonNull } ?: field.default?.takeUnless { it is JsonNull } ?: return ""
        return when {
            field.type == "json" -> HermesJson.encodeToString(JsonElement.serializer(), value)
            value is JsonPrimitive -> value.contentOrNull.orEmpty()
            else -> HermesJson.encodeToString(JsonElement.serializer(), value)
        }
    }

    /** [text] as the value [field] saves, or the problem with it. A secret isn't parsed here: it goes to `.env` as typed. */
    fun parse(field: PluginSettingField, text: String): Result<JsonElement> {
        val trimmed = text.trim()
        return when (field.type) {
            "boolean" -> success(JsonPrimitive(trimmed.equals("true", ignoreCase = true)))
            "number" -> {
                val number = trimmed.toLongOrNull()?.let(::JsonPrimitive) ?: trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::JsonPrimitive)
                number?.let(::success) ?: problem(PluginSettingProblem.NotANumber)
            }
            "json" -> runCatching { HermesJson.parseToJsonElement(trimmed) }.getOrNull()
                ?.takeIf { it is JsonArray || it is JsonObject }?.let(::success)
                ?: problem(PluginSettingProblem.NotJson)
            "enum" -> if (trimmed in field.choices) success(JsonPrimitive(trimmed)) else problem(PluginSettingProblem.NotAChoice)
            else -> success(JsonPrimitive(text))
        }
    }

    /** Whether [text] is the same value [field] already has, so it isn't sent again. */
    fun unchanged(field: PluginSettingField, text: String): Boolean {
        if (field.secret) return text.isEmpty()
        val now = parse(field, text).getOrNull() ?: return false
        val current = field.value?.takeUnless { it is JsonNull } ?: field.default?.takeUnless { it is JsonNull }
        return current != null && sameValue(current, now)
    }

    private fun sameValue(a: JsonElement, b: JsonElement): Boolean {
        if (a is JsonPrimitive && b is JsonPrimitive && !a.isString && !b.isString) {
            a.booleanOrNull?.let { return it == b.booleanOrNull }
            val x = a.doubleOrNull
            val y = b.doubleOrNull
            if (x != null && y != null) return x == y
        }
        return a == b
    }

    private fun success(value: JsonElement): Result<JsonElement> = Result.success(value)

    private fun problem(problem: PluginSettingProblem): Result<JsonElement> = Result.failure(PluginSettingException(problem))
}

class PluginSettingException(val problem: PluginSettingProblem) : Exception(problem.name)

/**
 * What a save sends: the changed plain settings (one `plugins.manage settings` call) and the new secrets, each
 * written to the profile's `.env` through `PUT /api/env` first, as Hermes Desktop and Conduit do. Fields typed
 * wrongly are [problems], by key, and nothing is sent while there are any.
 */
data class PluginSettingsSave(
    val values: Map<String, JsonElement>,
    val secrets: Map<String, String>,
    val problems: Map<String, PluginSettingProblem>,
) {
    val empty: Boolean get() = values.isEmpty() && secrets.isEmpty()

    companion object {
        /** The save for [texts] (by field key) over [fields]: only what changed. */
        fun of(fields: List<PluginSettingField>, texts: Map<String, String>): PluginSettingsSave {
            val values = LinkedHashMap<String, JsonElement>()
            val secrets = LinkedHashMap<String, String>()
            val problems = LinkedHashMap<String, PluginSettingProblem>()
            for (field in fields) {
                val text = texts[field.key] ?: continue
                if (PluginSettingValues.unchanged(field, text)) continue
                if (field.secret) {
                    val env = field.env?.takeIf { it.isNotBlank() } ?: continue
                    secrets[env] = text.trim()
                    continue
                }
                if (text.isBlank() && field.type != "string") {
                    if (field.required) problems[field.key] = PluginSettingProblem.Required
                    continue
                }
                PluginSettingValues.parse(field, text)
                    .onSuccess { values[field.key] = it }
                    .onFailure { problems[field.key] = (it as? PluginSettingException)?.problem ?: PluginSettingProblem.NotJson }
            }
            return PluginSettingsSave(values, secrets, problems)
        }
    }
}

/**
 * Plugin settings forms (`plugins.manage` `list` and `settings`, tui_gateway/methods_tools.py): the installed
 * plugins whose manifests declare a `config_schema`, and saving changed values back to the profile's
 * `config.yaml` (`plugins.entries.<key>.settings`). Secrets aren't taken there; they go through
 * [ProvidersApi.setEnvKey]. An older gateway's rows have no `settings_schema`: then no plugin has a form.
 */
class PluginSettingsApi(private val connection: GatewayConnection) {

    suspend fun list(gateway: GatewayUrl, profile: String?): List<PluginSettingsEntry> {
        val reply = connection.clientFor(gateway).request("plugins.manage", buildJsonObject {
            put("action", "list")
            profile?.let { put("profile", it) }
        }) as? JsonObject
        return parseEntries(reply)
    }

    /** Writes [values] (plain settings only) for the plugin [key]; answers the keys the gateway wrote. */
    suspend fun save(gateway: GatewayUrl, profile: String?, key: String, values: Map<String, JsonElement>): List<String> {
        val reply = connection.clientFor(gateway).request("plugins.manage", buildJsonObject {
            put("action", "settings")
            put("key", key)
            put("values", JsonObject(values))
            profile?.let { put("profile", it) }
        }) as? JsonObject
        return (reply?.get("written") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }

    companion object {
        internal fun parseEntries(reply: JsonObject?): List<PluginSettingsEntry> =
            (reply?.get("plugins") as? JsonArray).orEmpty().mapNotNull { row ->
                val item = row as? JsonObject ?: return@mapNotNull null
                val fields = (item["settings_schema"] as? JsonArray).orEmpty().mapNotNull { field ->
                    runCatching { HermesJson.decodeFromJsonElement<PluginSettingField>(field) }.getOrNull()
                }
                val key = (item["key"] as? JsonPrimitive)?.contentOrNull ?: (item["name"] as? JsonPrimitive)?.contentOrNull
                if (fields.isEmpty() || key.isNullOrBlank()) return@mapNotNull null
                PluginSettingsEntry(key, (item["name"] as? JsonPrimitive)?.contentOrNull ?: key, fields)
            }
    }
}
