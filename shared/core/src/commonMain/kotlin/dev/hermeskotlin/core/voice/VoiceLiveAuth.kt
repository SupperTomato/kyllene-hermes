package dev.hermeskotlin.core.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/*
 * What the gateway says about the credential a live call runs on (speech/voice/live_auth.py). With
 * `voice.<engine>.auth: auto`, a call the sign-in or its quota refuses moves on to the API key (or Nous credits), and
 * the session answer says so (`auth_fallback`); a vendor that refuses the key comes back as
 * `{kind: api_key_rejected, message, key}`. Desktop: apps/desktop/src/lib/voice-live.ts parseAuthFallback,
 * voice-live-copy.ts authFallbackNotice, store/notifications.ts apiKeyRejection.
 */

/** A credential a live engine runs on (`live_auth.KIND_*`). */
enum class LiveCredentialKind(val wire: String) {
    ApiKey("api_key"),
    Nous("nous"),
    Subscription("subscription"),
    ;

    companion object {
        fun parse(raw: String?, otherwise: LiveCredentialKind): LiveCredentialKind = entries.firstOrNull { it.wire == raw } ?: otherwise
    }
}

/** A call moved off [from], which couldn't take it ([quota]: its allowance ran out; else refused), onto [to]. */
data class LiveAuthFallback(val from: LiveCredentialKind, val to: LiveCredentialKind, val quota: Boolean, val detail: String = "")

/** `auth_fallback` from a session answer; null when there's none. Unknown kinds read as Desktop reads them. */
fun parseLiveAuthFallback(raw: JsonElement?): LiveAuthFallback? {
    val record = raw as? JsonObject ?: return null
    fun text(key: String) = (record[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    return LiveAuthFallback(
        from = LiveCredentialKind.parse(text("from"), LiveCredentialKind.Subscription),
        to = LiveCredentialKind.parse(text("to"), LiveCredentialKind.ApiKey),
        quota = text("reason") == "quota",
        detail = text("detail").orEmpty(),
    )
}

/** Which notice a fallback gets: the words differ only by these. */
enum class LiveAuthFallbackNotice { Quota, Refused, ToNousFromKey, ToNousFromPlan }

/** The notice for [fallback] on [engine]; null for an engine without a sign-in, which has nothing to fall back from. */
fun liveAuthFallbackNotice(fallback: LiveAuthFallback, engine: String): LiveAuthFallbackNotice? {
    if (liveEngineSignIn(engine) == null) return null
    return when {
        fallback.to == LiveCredentialKind.Nous && fallback.from == LiveCredentialKind.ApiKey -> LiveAuthFallbackNotice.ToNousFromKey
        fallback.to == LiveCredentialKind.Nous -> LiveAuthFallbackNotice.ToNousFromPlan
        fallback.quota -> LiveAuthFallbackNotice.Quota
        else -> LiveAuthFallbackNotice.Refused
    }
}

/** The engine's name as a call names it (Desktop's short names). */
fun liveEngineName(engine: String): String = when (engine) {
    "grok-live" -> "Grok Voice"
    "gemini-live" -> "Gemini Live"
    "elevenlabs-live" -> "ElevenLabs"
    else -> "GPT-Live"
}

/** The plan an engine's sign-in is ([LIVE_ENGINE_SIGN_IN] in Desktop); null for one that has none. */
fun liveEngineSignIn(engine: String): String? = when (engine) {
    "gpt-live" -> "ChatGPT"
    else -> null
}

/** The vendor whose API key an engine falls back to. */
fun liveEngineVendor(engine: String): String = when (engine) {
    "grok-live" -> "xAI"
    "gemini-live" -> "Google"
    "elevenlabs-live" -> "ElevenLabs"
    else -> "OpenAI"
}

private val detailJson = Json { ignoreUnknownKeys = true }

/**
 * The gateway's sentence for a vendor that refused the key the call used (`detail: {kind: api_key_rejected, message,
 * key}`), with the key's name when the sentence doesn't already give it; null for any other failure.
 */
fun liveKeyRejection(body: String?): String? {
    if (body.isNullOrBlank()) return null
    val detail = runCatching { detailJson.parseToJsonElement(body).jsonObject["detail"] as? JsonObject }.getOrNull() ?: return null
    fun text(key: String) = (detail[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
    if (text("kind") != "api_key_rejected") return null
    val message = text("message")?.takeIf { it.isNotEmpty() } ?: return null
    val key = text("key")?.takeIf { KEY_NAME.matches(it) }
    return if (key == null || key in message) message else "$message ($key)"
}

/** An env var or a `voice.*` config path: what may be named as the key to fix. */
private val KEY_NAME = Regex("""[A-Za-z][A-Za-z0-9_.]*""")
