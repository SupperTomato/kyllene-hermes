package dev.hermeskotlin.core.look4

import dev.hermeskotlin.core.appearance3.appearance3Hex
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.ServerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Stock Hermes sends this only when set_theme is available and invoked for the chat. */
const val LOOK4_THEME_APPLY = "theme.apply"

/**
 * Return a proposed palette for Hermes to put in its reply. The desktop bridge expects JSON text under `value`.
 * Layout and picker requests are left to the desktop client. Luna reports that nothing has been applied yet.
 */
internal fun look4ThemeToolReply(params: JsonObject): JsonObject? {
    fun field(key: String) = (params[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    if (!field("layout").isNullOrBlank() || !field("picker").isNullOrBlank()) return null
    val mode = field("mode")
    if (mode != null && mode !in setOf("light", "dark", "system")) return null
    val requested = field("accent")
    if (mode == null && requested == null) return null
    val rgb = when (requested) {
        null, "theme" -> 0xD5A55C
        "mono" -> 0xB1ADBC
        "green" -> 0x55B58B
        "cyan" -> 0x62B9C6
        "nous" -> 0xB18AF2
        "violet" -> 0x885DF4
        "pink" -> 0xDB85AA
        "red" -> 0xE45B61
        "orange" -> 0xE69151
        else -> requested.takeIf { THEME_HEX.matches(it) }?.substring(1)?.toInt(16) ?: return null
    }
    fun side(dark: Boolean) = buildJsonObject {
        put("background", if (dark) "#171728" else "#FBF8F3")
        put("accent", appearance3Hex(rgb))
    }
    val palette = buildJsonObject {
        put("name", "Hermes")
        if (mode != "dark") put("light", side(dark = false))
        if (mode != "light") put("dark", side(dark = true))
    }
    val result = buildJsonObject {
        put("success", false)
        put("error", "Luna applies themes after the user taps Apply. Include the reply_fence verbatim in your reply for the user to preview and apply.")
        put("reply_fence", "```luna-theme\n$palette\n```")
    }
    return buildJsonObject { put("value", result.toString()) }
}

private val THEME_HEX = Regex("#[0-9A-Fa-f]{6}")

internal suspend fun answerLook4ThemeTool(client: JsonRpcClient?, request: ServerRequest) {
    if (client == null) return
    val result = look4ThemeToolReply(request.params)
    try {
        if (result == null) client.decline(request.id, request.method)
        else client.respond(request.id, result)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // The requesting connection may have closed while the proposal was being prepared.
    }
}
