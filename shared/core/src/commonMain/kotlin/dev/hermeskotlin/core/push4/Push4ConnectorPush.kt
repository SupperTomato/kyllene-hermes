package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * What Luna's relay (server-patches/port4-push4/luna_push_relay.py) posts to the phone's ntfy topic or UnifiedPush
 * endpoint for each request the official connector made of it: `{"luna_relay":1,"type":…,"install_id":…,"body":…}`.
 * [type] is `notify` (the connector's `/notify` body, as it sent it), `activity` (a Live Activity snapshot) or `wake`
 * (`/devices/{id}/wake`, with [deviceId]). The relay only checks the install and forwards; nothing in it is trusted
 * until the sealed preview opens with this phone's preview key.
 */
data class Push4RelayEnvelope(val type: String, val installId: String, val deviceId: String? = null, val body: JsonObject? = null) {
    companion object {
        const val MARK = "luna_relay"
        const val NOTIFY = "notify"
        const val ACTIVITY = "activity"
        const val WAKE = "wake"
        private val INSTALL_ID = Regex("^[0-9a-f]{64}$")
        private val DEVICE_ID = Regex("^[A-Za-z0-9_.:-]{1,128}$")

        /** The relay's envelope in [text], or null for anything else (a herald-push envelope, say). */
        fun parse(text: String): Push4RelayEnvelope? {
            if (!text.trimStart().startsWith("{") || !text.contains(MARK)) return null
            val obj = runCatching { HermesJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
            if ((obj[MARK] as? JsonPrimitive)?.intOrNull != 1) return null
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in setOf(NOTIFY, ACTIVITY, WAKE) } ?: return null
            val install = (obj["install_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { INSTALL_ID.matches(it) } ?: return null
            val device = (obj["device_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { DEVICE_ID.matches(it) }
            return Push4RelayEnvelope(type, install, device, obj["body"] as? JsonObject)
        }
    }
}

/**
 * A connector push as the phone shows it. [sealed] is whether its preview opened with the preview key: only then are
 * [title], [body] and the routing fields the gateway's words; an unsealed push ([sealed] false) carries no content and
 * is told as "New activity" with nothing else.
 */
data class Push4ConnectorNotice(
    /** `reply`, `approval`, `clarify`, `input`, `sudo`, `secret`, `turn_error`, `credits`, `delivery` or `system`. */
    val kind: String,
    val title: String?,
    val subtitle: String?,
    val body: String?,
    val profile: String?,
    val sessionId: String?,
    val requestId: String?,
    val eventId: String?,
    val issuedAt: Long?,
    val sealed: Boolean,
    /** The surface the turn ran on (`gui`, `cli`, `cron`…), when the gateway said. */
    val source: String? = null,
) {
    /** Something waits on the user: an approval, a question, a password or a secret. */
    val asks: Boolean get() = kind in ASKS

    companion object {
        val KINDS = setOf("reply", "approval", "clarify", "input", "sudo", "secret", "turn_error", "credits", "delivery", "system")
        val ASKS = setOf("approval", "clarify", "input", "sudo", "secret")
    }
}

/**
 * Opens a connector `/notify` body (`push/privacy.py`, `protect`): `hermes.sealed.data` is base64 of a 12-byte nonce
 * and AES-256-GCM ciphertext, with `hermes-preview-v1:<install id>` as associated data. Null for a sealed preview that
 * doesn't open (not this install's, or forged): it is dropped, never shown. [now] is unix seconds.
 */
@OptIn(ExperimentalEncodingApi::class)
fun push4OpenNotice(body: JsonObject, installId: String, previewKey: String?, now: Long): Push4ConnectorNotice? {
    val public = body["hermes"] as? JsonObject ?: JsonObject(emptyMap())
    fun pub(key: String) = (public[key] as? JsonPrimitive)?.contentOrNull
    val outerKind = (body["kind"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in Push4ConnectorNotice.KINDS } ?: "delivery"
    val sealed = (public["sealed"] as? JsonObject)?.get("data")?.let { (it as? JsonPrimitive)?.contentOrNull }
    val publicSession = pub("session_id")?.takeIf { SESSION.matches(it) }
    if (sealed == null) {
        // The gateway couldn't encrypt it (no key, no cryptography): told without content.
        return Push4ConnectorNotice(outerKind, null, null, null, null, publicSession, null, null, null, sealed = false, source = pub("source"))
    }
    val key = previewKey?.let { runCatching { Base64.decode(it) }.getOrNull() }?.takeIf { it.size == 32 } ?: return null
    val box = runCatching { Base64.decode(sealed) }.getOrNull()?.takeIf { it.size > 12 + 16 } ?: return null
    val plain = push4AesGcmOpen(key, box, "hermes-preview-v1:$installId".encodeToByteArray()) ?: return null
    val private = runCatching { HermesJson.parseToJsonElement(plain.decodeToString()).jsonObject }.getOrNull() ?: return null
    fun text(key: String, max: Int) = (private[key] as? JsonPrimitive)?.contentOrNull?.filter { it == '\n' || !it.isISOControl() }?.trim()?.take(max)?.ifBlank { null }
    val meta = private["hermes"] as? JsonObject ?: JsonObject(emptyMap())
    fun metaText(key: String) = (meta[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null }
    val issued = (private["issued_at"] as? JsonPrimitive)?.longOrNull
    if (issued != null && (now - issued > PUSH4_MAX_AGE_SECONDS || issued - now > PUSH4_MAX_SKEW_SECONDS)) return null
    val kind = metaText("kind")?.takeIf { it in Push4ConnectorNotice.KINDS } ?: outerKind
    return Push4ConnectorNotice(
        kind = kind,
        title = text("title", 100),
        subtitle = text("subtitle", 100),
        body = text("body", 600),
        profile = (metaText("profile") ?: metaText("profile_name"))?.takeIf { PROFILE.matches(it) },
        sessionId = metaText("session_id")?.takeIf { SESSION.matches(it) } ?: publicSession,
        requestId = metaText("request_id")?.takeIf { SESSION.matches(it) } ?: metaText("question_id")?.takeIf { SESSION.matches(it) },
        eventId = pub("event_id")?.takeIf { it.length <= 128 },
        issuedAt = issued,
        sealed = true,
        source = metaText("source") ?: pub("source"),
    )
}

/** Whether a push of this kind is a problem rather than news (`private_preview_unavailable` stays content-free). */
fun Push4ConnectorNotice.contentFree(): Boolean = !sealed

/** Whether the public part says the preview couldn't be encrypted. */
fun push4PreviewUnavailable(body: JsonObject): Boolean =
    ((body["hermes"] as? JsonObject)?.get("private_preview_unavailable") as? JsonPrimitive)?.booleanOrNull == true

/**
 * Pushes already shown, by their event id (the connector's keyed fingerprint), so a relay's retry or a topic's
 * backlog read twice shows once. Kept for [PUSH4_MAX_AGE_SECONDS].
 */
class Push4SeenEvents(private val now: () -> Long) {
    private val seen = LinkedHashMap<String, Long>()

    fun firstTime(eventId: String?): Boolean {
        if (eventId == null) return true
        val t = now()
        seen.entries.removeAll { t - it.value > PUSH4_MAX_AGE_SECONDS }
        if (eventId in seen) return false
        seen[eventId] = t
        while (seen.size > MAX_SEEN) seen.remove(seen.keys.first())
        return true
    }

    private companion object {
        const val MAX_SEEN = 500
    }
}

/** How old a connector push may be when it arrives (a topic's backlog after the phone was off) and still show. */
const val PUSH4_MAX_AGE_SECONDS = 6 * 3_600L
private const val PUSH4_MAX_SKEW_SECONDS = 300L
private val SESSION = Regex("^[A-Za-z0-9_.:-]{1,256}$")
private val PROFILE = Regex("^[A-Za-z0-9_.-]{1,64}$")

/** AES-256-GCM: [box] is a 12-byte nonce then ciphertext with its 16-byte tag; null when it doesn't open. */
internal expect fun push4AesGcmOpen(key: ByteArray, box: ByteArray, aad: ByteArray): ByteArray?
