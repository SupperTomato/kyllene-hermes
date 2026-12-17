package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** What an "always allow" rule lets through, for the label beside it. */
enum class Approvals3RuleKind {
    /** One of Hermes's dangerous-command patterns, by its description ("recursive delete"): every command of that kind. */
    Pattern,

    /** A shell glob (`git push *`): every command it matches. */
    Glob,

    /** One exact command text. */
    Command,
}

/**
 * One entry of Hermes's `command_allowlist`, the list an "Always allow" answer adds to. [note] and [expiresAt] (epoch
 * seconds) are the kyllene-approval-rules plugin's, when the gateway has it.
 */
data class Approvals3Rule(
    val text: String,
    val note: String? = null,
    val expiresAt: Long? = null,
) {
    val kind: Approvals3RuleKind
        get() = when {
            Approvals3DangerZh.isKnownPattern(text) -> Approvals3RuleKind.Pattern
            text.any { it == '*' || it == '?' || it == '[' } -> Approvals3RuleKind.Glob
            // A pattern Hermes added since the table was made reads like words, not a command: no shell punctuation.
            !text.contains(' ') || text.any { it in "/|&;$<>=\"'`" } -> Approvals3RuleKind.Command
            else -> Approvals3RuleKind.Pattern
        }
}

/** The rules page's data: the list, and whether notes and expiry dates can be kept (the plugin answers). */
data class Approvals3RulesPage(val rules: List<Approvals3Rule>, val notesSupported: Boolean)

/**
 * The "always allow" rules: read from and written to `command_allowlist` in the profile's config (`GET` / `PUT
 * /api/config`; a list sent there replaces the old one, approval/gate.py syncs a removal on its next check). Notes and
 * expiry dates live in the optional kyllene-approval-rules gateway plugin (server-patches/port3-approvals-calls), which
 * also takes expired rules out of the list; without it the page says they need it.
 */
class Approvals3RulesApi(private val client: HttpClient, private val config: ConfigApi) {

    suspend fun load(url: GatewayUrl, profile: String?): ApiResult<Approvals3RulesPage> {
        val values = config.values(url, profile)
        if (values !is ApiResult.Success) {
            @Suppress("UNCHECKED_CAST")
            return values as ApiResult<Approvals3RulesPage>
        }
        val extras = notes(url, profile)
        val rules = allowlist(values.value).map { text ->
            val extra = extras?.get(text)
            Approvals3Rule(text, extra?.first, extra?.second)
        }
        return ApiResult.Success(Approvals3RulesPage(rules, notesSupported = extras != null))
    }

    /** Saves the list without [rule]; [current] is the list as last read, so a rule added elsewhere since is kept. */
    suspend fun remove(url: GatewayUrl, profile: String?, rule: String): ApiResult<List<String>> {
        val fresh = config.values(url, profile)
        if (fresh !is ApiResult.Success) {
            @Suppress("UNCHECKED_CAST")
            return fresh as ApiResult<List<String>>
        }
        val left = allowlist(fresh.value).filter { it != rule }
        return config.save(url, profile, Approvals3RulesLists.patch(left)).map { left }
    }

    /** Adds [rule] (trimmed) to the list, read fresh first; nothing happens to one that's already there. */
    suspend fun add(url: GatewayUrl, profile: String?, rule: String): ApiResult<List<String>> {
        val text = rule.trim()
        val fresh = config.values(url, profile)
        if (fresh !is ApiResult.Success) {
            @Suppress("UNCHECKED_CAST")
            return fresh as ApiResult<List<String>>
        }
        val now = allowlist(fresh.value)
        if (text.isEmpty() || text in now) return ApiResult.Success(now)
        val next = now + text
        return config.save(url, profile, Approvals3RulesLists.patch(next)).map { next }
    }

    /** Sets [rule]'s note and expiry (epoch seconds) in the plugin; fails where the gateway has no plugin. */
    suspend fun setExtras(url: GatewayUrl, profile: String?, rule: String, note: String?, expiresAt: Long?): ApiResult<Unit> = apiCall {
        client.put(url.resolve(PLUGIN_ROUTE)) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("rule", rule)
                    note?.trim()?.takeIf { it.isNotEmpty() }?.let { put("note", it) }
                    expiresAt?.let { put("expires_at", it) }
                }.toString(),
            )
        }
    }.map { }

    /** The plugin's notes and expiry dates by rule, or null when the gateway doesn't have it. */
    private suspend fun notes(url: GatewayUrl, profile: String?): Map<String, Pair<String?, Long?>>? {
        val result = apiCall { client.get(url.resolve(PLUGIN_ROUTE)) { profile?.let { parameter("profile", it) } } }
            .map { HermesJson.decodeFromString<JsonObject>(it.bodyAsText()) }
        val root = (result as? ApiResult.Success)?.value ?: return null
        return Approvals3RulesLists.extras(root)
    }

    private fun allowlist(root: JsonObject): List<String> = Approvals3RulesLists.allowlist(root)

    private companion object {
        const val PLUGIN_ROUTE = "api/plugins/kyllene-approval-rules/rules"
    }
}

/** The JSON shapes of the rules page, pure so tests read them without a gateway. */
object Approvals3RulesLists {
    /** `command_allowlist` from a config document, as Hermes reads it: a list of strings, or one string for one rule. */
    fun allowlist(root: JsonObject): List<String> = when (val raw = root["command_allowlist"]) {
        is JsonArray -> raw.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        is JsonPrimitive -> listOfNotNull(raw.contentOrNull?.trim()?.takeIf(String::isNotEmpty))
        else -> emptyList()
    }

    /** The `PUT /api/config` body for a list of [rules]: the list replaces the old one whole. */
    fun patch(rules: List<String>): JsonObject = buildJsonObject {
        put("command_allowlist", buildJsonArray { rules.forEach { add(JsonPrimitive(it)) } })
    }

    /** The plugin's `{"rules": {"<rule>": {"note": "...", "expires_at": 1767225600}}}`. */
    fun extras(root: JsonObject): Map<String, Pair<String?, Long?>> {
        val rules = root["rules"] as? JsonObject ?: return emptyMap()
        return rules.mapNotNull { (rule, value) ->
            val entry = value as? JsonObject ?: return@mapNotNull null
            val note = (entry["note"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val expires = (entry["expires_at"] as? JsonPrimitive)?.longOrNull
            rule to (note to expires)
        }.toMap()
    }
}
