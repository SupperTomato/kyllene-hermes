package dev.hermeskotlin.core.auth

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.encodedPath
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * A gateway's deployment session token (`HERMES_DASHBOARD_SESSION_TOKEN`), by gateway, kept in the encrypted
 * [KeyValueStore]. It is the credential Hermes Desktop's "Session token" connection presents: the gateway's
 * `session-token` sign-in provider checks it in the `X-Hermes-Session-Token` header, which leaves `Authorization` free
 * for a reverse proxy's own sign-in. A request belongs to the gateway with its host and port whose path prefix it falls
 * under, as with [NativeTokens].
 */
class SessionTokens(private val store: KeyValueStore) {

    private val mutex = Mutex()
    private var cache: Map<String, String>? = null

    suspend fun get(gateway: GatewayUrl): String? = mutex.withLock { load()[gateway.value] }

    /** The token for the gateway [request] goes to, if any: the longest matching prefix wins. */
    suspend fun forRequest(request: Url): String? = mutex.withLock {
        val authority = sessionTokenAuthority(request)
        val path = request.encodedPath
        load().entries
            .filter { (base, _) ->
                val url = runCatching { Url(base) }.getOrNull() ?: return@filter false
                val prefix = url.encodedPath.trimEnd('/')
                sessionTokenAuthority(url) == authority && (prefix.isEmpty() || path == prefix || path.startsWith("$prefix/"))
            }
            .maxByOrNull { it.key.length }
            ?.value
    }

    /** A null or blank [token] forgets the gateway's token. */
    suspend fun set(gateway: GatewayUrl, token: String?) = mutex.withLock {
        val tokens = load()
        val value = token?.trim()?.takeIf { it.isNotEmpty() }
        val next = if (value == null) tokens - gateway.value else tokens + (gateway.value to value)
        if (next == tokens) return@withLock
        if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
        cache = next
    }

    private suspend fun load(): Map<String, String> = cache
        ?: (store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() } ?: emptyMap())
            .also { cache = it }

    private companion object {
        const val KEY = "session_tokens.v1"
        val SERIALIZER = MapSerializer(String.serializer(), String.serializer())
    }
}

/** The header the gateway reads a deployment session token from (`hermes_cli/web_server.py`). */
const val HERMES_SESSION_TOKEN_HEADER = "X-Hermes-Session-Token"

/** The sign-in provider `/api/status` lists when the gateway takes its deployment session token. */
const val SESSION_TOKEN_PROVIDER = "session-token"

/**
 * Sends a gateway's session token in [HERMES_SESSION_TOKEN_HEADER] on its `/api/` calls, the `/api/auth/ws-ticket`
 * mint included, so the socket opens on a ticket as with any other sign-in. The public `/auth/` routes get nothing.
 */
fun hermesSessionToken(tokens: SessionTokens) = createClientPlugin("HermesSessionToken") {
    onRequest { request, _ ->
        val protocol = request.url.protocol
        if (protocol != URLProtocol.HTTP && protocol != URLProtocol.HTTPS) return@onRequest
        if (SESSION_TOKEN_API_PATH !in request.url.encodedPath) return@onRequest
        val token = tokens.forRequest(request.url.build()) ?: return@onRequest
        request.headers[HERMES_SESSION_TOKEN_HEADER] = token
    }
}

private const val SESSION_TOKEN_API_PATH = "/api/"

/** Host and port, as [NativeTokens] keys them. */
private fun sessionTokenAuthority(url: Url): String = "${url.host.lowercase().trim('[', ']').trimEnd('.')}:${url.port}"
