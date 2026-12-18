package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.auth.secureRandomBytes
import dev.hermeskotlin.core.auth.sha256
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * `GET`/`DELETE /pair`'s answer from the official `hermes-mobile-app-connector` plugin (`push/pairing.py`,
 * `pairing_status`): whether the profile pushes to a relay, the install it pushes as (the SHA-256 of its install key,
 * never the key), the relay, and where the pairing came from (`plugin`, `config` or `environment`).
 */
@Serializable
data class Push4PairStatus(
    val paired: Boolean = false,
    @SerialName("install_id") val installId: String? = null,
    @SerialName("relay_url") val relayUrl: String? = null,
    val source: String? = null,
    @SerialName("notifications_ready") val ready: Boolean = false,
) {
    /** Paired by the operator (config.yaml or the environment): Luna can't replace it, only the operator can. */
    val operatorSet: Boolean get() = source == "config" || source == "environment"
}

/** `POST /pair`'s answer (`PushPairResult`). The keys are secrets: never shown, logged or put in a URL. */
@Serializable
data class Push4PairResult(
    @SerialName("install_key") val installKey: String,
    @SerialName("install_id") val installId: String,
    @SerialName("preview_key") val previewKey: String,
    @SerialName("relay_url") val relayUrl: String? = null,
    val source: String? = null,
    @SerialName("notifications_ready") val ready: Boolean = false,
) {
    override fun toString(): String = "Push4PairResult(installId=$installId, relayUrl=$relayUrl, source=$source, ready=$ready)"
}

/** What a `/pair` route answered, as pairing needs to tell it apart. */
sealed interface Push4PairReply<out T> {
    data class Ok<T>(val value: T) : Push4PairReply<T>

    /** 404: the connector isn't there (or no such profile). */
    data object Missing : Push4PairReply<Nothing>

    /** 409: the profile is paired with another install key; replacing it means unpairing first. */
    data object Conflict : Push4PairReply<Nothing>

    /** 400, 415, 503 or anything else: the gateway's own words. */
    data class Failed(val reason: String) : Push4PairReply<Nothing>
}

/** The connector's pairing routes, over the signed-in dashboard connection, one profile at a time. */
class Push4ConnectorPairApi(private val client: HttpClient) {

    suspend fun status(gateway: GatewayUrl, profile: String): Push4PairReply<Push4PairStatus> = reply {
        apiCall { client.get(gateway.resolve(PATH)) { parameter("profile", profile) } }
            .map { decode(Push4PairStatus.serializer(), it.bodyAsText()) }
    }

    /** Pairs [profile] with [relayUrl] under [installKey]; the plugin answers 409 rather than replace another key. */
    suspend fun pair(gateway: GatewayUrl, profile: String, relayUrl: String, installKey: String): Push4PairReply<Push4PairResult> = reply {
        apiCall {
            client.post(gateway.resolve(PATH)) {
                parameter("profile", profile)
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("relay_url", relayUrl)
                    put("install_key", installKey)
                })
            }
        }.map { decode(Push4PairResult.serializer(), it.bodyAsText()) }
    }

    /** Removes the plugin's stored pairing of [profile] (never the operator's, nor the preview key). */
    suspend fun unpair(gateway: GatewayUrl, profile: String): Push4PairReply<Push4PairStatus> = reply {
        apiCall { client.delete(gateway.resolve(PATH)) { parameter("profile", profile) } }
            .map { decode(Push4PairStatus.serializer(), it.bodyAsText()) }
    }

    /** An answer that isn't the plugin's JSON (a page the dashboard serves for any unknown path) is no plugin. */
    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T? =
        runCatching { lenient.decodeFromString(serializer, text) }.getOrNull()

    private suspend fun <T> reply(call: suspend () -> ApiResult<T?>): Push4PairReply<T> = when (val result = call()) {
        is ApiResult.Success -> result.value?.let { Push4PairReply.Ok(it) } ?: Push4PairReply.Missing
        is ApiResult.Failed -> when (result.status) {
            404 -> Push4PairReply.Missing
            409 -> Push4PairReply.Conflict
            else -> Push4PairReply.Failed(result.message)
        }
        is ApiResult.Unavailable -> Push4PairReply.Failed(result.message)
        else -> Push4PairReply.Failed(result.toString())
    }

    companion object {
        const val PATH = "api/plugins/hermes-mobile-app-connector/pair"
        private val lenient = Json(HermesJson) {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}

/**
 * This phone's pairing with one gateway's connector: the install key it made (the relay's bearer token, sent to the
 * gateway only), the preview key the gateway answered with (AES-256-GCM, decrypts previews), the relay it gave, and
 * the profiles paired. Kept in the app's credential store, as the gateway's own credentials are; never in settings or
 * a backup.
 */
@Serializable
data class Push4ConnectorKeys(
    @SerialName("install_key") val installKey: String,
    @SerialName("preview_key") val previewKey: String? = null,
    @SerialName("relay_url") val relayUrl: String = "",
    val profiles: List<String> = emptyList(),
) {
    val installId: String get() = push4InstallId(installKey)

    override fun toString(): String = "Push4ConnectorKeys(installId=$installId, relayUrl=$relayUrl, profiles=$profiles)"
}

/** The SHA-256 of [installKey] in lowercase hex: the connector's and the relay's name for an install. */
fun push4InstallId(installKey: String): String = sha256(installKey.encodeToByteArray()).joinToString("") {
    (it.toInt() and 0xff).toString(16).padStart(2, '0')
}

/** A fresh install key: 32 random bytes, URL-safe, as `secrets.token_urlsafe(32)` makes them (43 characters). */
@OptIn(ExperimentalEncodingApi::class)
fun push4NewInstallKey(): String = Base64.UrlSafe.encode(secureRandomBytes(32)).trimEnd('=')

/**
 * Per-gateway connector keys in the app's credential store (encrypted on Android), with an index from install id to
 * gateway, so a push names its gateway without saying it.
 */
class Push4ConnectorStore(private val store: KeyValueStore) {

    suspend fun get(gateway: String): Push4ConnectorKeys? =
        store.get(KEY + gateway)?.let { runCatching { HermesJson.decodeFromString(Push4ConnectorKeys.serializer(), it) }.getOrNull() }

    suspend fun put(gateway: String, keys: Push4ConnectorKeys) {
        store.put(KEY + gateway, HermesJson.encodeToString(Push4ConnectorKeys.serializer(), keys))
        saveIndex(index() + (keys.installId to gateway))
    }

    suspend fun forget(gateway: String) {
        store.remove(KEY + gateway)
        saveIndex(index().filterValues { it != gateway })
    }

    /** The gateway whose install [installId] names, with its keys; null when this phone never paired it. */
    suspend fun byInstallId(installId: String): Pair<String, Push4ConnectorKeys>? {
        val gateway = index()[installId] ?: return null
        val keys = get(gateway)?.takeIf { it.installId == installId } ?: return null
        return gateway to keys
    }

    private suspend fun index(): Map<String, String> = store.get(INDEX)?.let {
        runCatching { HermesJson.decodeFromString(INDEX_SERIALIZER, it) }.getOrNull()
    }.orEmpty()

    private suspend fun saveIndex(index: Map<String, String>) {
        if (index.isEmpty()) store.remove(INDEX) else store.put(INDEX, HermesJson.encodeToString(INDEX_SERIALIZER, index))
    }

    private companion object {
        const val KEY = "push4.connector.keys."
        const val INDEX = "push4.connector.index"
        val INDEX_SERIALIZER = MapSerializer(String.serializer(), String.serializer())
    }
}

/** Why a relay URL can't be paired, as the connector's `relay_url_problem` would say; null when it can. */
fun push4RelayUrlProblem(url: String): String? {
    val trimmed = url.trim().trimEnd('/')
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code >= 0x7f }) return RELAY_RULE
    if ('?' in trimmed || '#' in trimmed) return "The push relay URL must not carry a query string (?) or fragment (#)."
    val match = Regex("^(https?)://([^/@]+)(/.*)?$").matchEntire(trimmed) ?: return if ('@' in trimmed) {
        "The push relay URL must not carry a user name or password (user:pass@)."
    } else {
        RELAY_RULE
    }
    val (scheme, authority) = match.destructured
    val host = if (authority.startsWith("[")) authority.substringBefore("]") + "]" else authority.substringBefore(':')
    val port = if (authority.startsWith("[")) authority.substringAfter("]", "").removePrefix(":") else authority.substringAfter(':', "")
    if (authority.endsWith(":") || (port.isNotEmpty() && (port.toIntOrNull() ?: 0) !in 1..65535)) return "The push relay URL's port must be a number from 1 to 65535."
    if (host.isEmpty()) return RELAY_RULE
    if (scheme == "http" && host.lowercase() !in setOf("127.0.0.1", "localhost", "[::1]")) return RELAY_RULE
    return null
}

private const val RELAY_RULE = "The push relay URL must start with https:// (http:// only for localhost)."

/** Where Luna's relay listens by default: on the gateway's own computer. */
const val PUSH4_DEFAULT_RELAY = "http://127.0.0.1:8789"
