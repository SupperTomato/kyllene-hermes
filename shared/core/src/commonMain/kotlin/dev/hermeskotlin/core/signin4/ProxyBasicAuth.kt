package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.network.GatewayFailure
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.io.encoding.Base64

/** The user name and password a reverse proxy in front of a gateway asks for with HTTP basic auth. */
@Serializable
data class ProxyBasicLogin(val username: String, val password: String) {
    override fun toString(): String = "ProxyBasicLogin(username=$username, password=***)"
}

/**
 * The basic-auth logins of reverse proxies in front of gateways (Caddy `basicauth`, nginx `auth_basic`, Traefik's
 * BasicAuth), one per gateway origin (scheme, host and port), kept in the encrypted [KeyValueStore] beside the other
 * gateway credentials: never in settings, logs or backups. A login goes only to its own origin
 * ([signin4ProxyLoginAllowed] adds: never in plain HTTP to a host off this network).
 */
class ProxyBasicLogins(private val store: KeyValueStore) {

    private val mutex = Mutex()
    private var cache: Map<String, ProxyBasicLogin>? = null

    /** The login saved for the gateway at [address] (any URL of it), if any. */
    suspend fun get(address: String): ProxyBasicLogin? {
        val key = signin4OriginKey(address) ?: return null
        return mutex.withLock { load()[key] }
    }

    /** The login for the origin [request] goes to, if any (the `/api/ws` upgrade's ws/wss count as http/https). */
    suspend fun forRequest(request: Url): ProxyBasicLogin? {
        val key = signin4OriginKey(request) ?: return null
        return mutex.withLock { load()[key] }
    }

    /** Saves [login] for the gateway at [address]; null or a blank user name forgets it. False for an address that isn't one. */
    suspend fun set(address: String, login: ProxyBasicLogin?): Boolean {
        val key = signin4OriginKey(address) ?: return false
        val value = login?.takeIf { it.username.isNotBlank() }?.copy(username = login.username.trim())
        edit { logins -> if (value == null) logins - key else logins + (key to value) }
        return true
    }

    /** Forgets the logins of every origin none of [addresses] is on, e.g. a gateway that was removed. */
    suspend fun retainOnly(addresses: Collection<String>) {
        val keep = addresses.mapNotNullTo(HashSet()) { signin4OriginKey(it) }
        edit { logins -> logins.filterKeys { it in keep } }
    }

    private suspend fun edit(transform: (Map<String, ProxyBasicLogin>) -> Map<String, ProxyBasicLogin>) = mutex.withLock {
        val logins = load()
        val next = transform(logins)
        if (next == logins) return@withLock
        if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
        cache = next
    }

    private suspend fun load(): Map<String, ProxyBasicLogin> = cache
        ?: (store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() } ?: emptyMap())
            .also { cache = it }

    private companion object {
        const val KEY = "proxy_basic_logins.v1"
        val SERIALIZER = MapSerializer(String.serializer(), ProxyBasicLogin.serializer())
    }
}

/**
 * Sends the saved proxy login as `Authorization: Basic` on every request to its gateway's origin, the `/api/ws`
 * upgrade included, as a browser does once it has been asked. Only where [signin4ProxyLoginAllowed] says the password
 * may go. A request that already carries `Authorization` keeps it: the browser sign-in's bearer token is set later,
 * on the gateway's `/api/` calls, and a proxy that wants basic auth can't take both (use the password or the session
 * token sign-in behind one; the session token goes in its own header).
 */
fun proxyBasicAuth(logins: ProxyBasicLogins) = createClientPlugin("Signin4ProxyBasicAuth") {
    onRequest { request, _ ->
        val url = request.url.build()
        if (!signin4ProxyLoginAllowed(url.protocol, url.host)) return@onRequest
        if (request.headers.contains(HttpHeaders.Authorization)) return@onRequest
        val login = logins.forRequest(url) ?: return@onRequest
        request.headers[HttpHeaders.Authorization] = signin4BasicHeader(login)
    }
}

/** `Basic base64(user:password)` (RFC 7617, UTF-8). */
fun signin4BasicHeader(login: ProxyBasicLogin): String =
    "Basic " + Base64.encode("${login.username}:${login.password}".encodeToByteArray())

/**
 * Whether a proxy password may be sent to [host] over [protocol]: always over https/wss; over plain http/ws only to
 * a host on this device or its own network (loopback, private and link-local addresses, `.local`/`.lan`/`.home.arpa`
 * names) or on the user's tailnet (100.64.0.0/10, `.ts.net`), whose WireGuard tunnel encrypts it anyway.
 */
fun signin4ProxyLoginAllowed(protocol: URLProtocol, host: String): Boolean = when (protocol.name.lowercase()) {
    "https", "wss" -> true
    "http", "ws" -> signin4IsLocalHost(host)
    else -> false
}

/** [signin4ProxyLoginAllowed] for an address as typed (a missing scheme is http); true for one that isn't a URL yet. */
fun signin4ProxyLoginAllowedFor(address: String): Boolean {
    val raw = address.trim()
    val url = runCatching { Url(if ("://" in raw) raw else "http://$raw") }.getOrNull() ?: return true
    return signin4ProxyLoginAllowed(url.protocol, url.host)
}

/** Whether [host] is this device, its own network or its tailnet (see [signin4ProxyLoginAllowed]). */
fun signin4IsLocalHost(host: String): Boolean {
    val h = host.lowercase().trim('[', ']').trimEnd('.')
    if (h.isEmpty()) return false
    if (h == "localhost" || h.endsWith(".localhost")) return true
    if (LOCAL_SUFFIXES.any { h.endsWith(it) }) return true
    val v4 = h.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull() ?: -1 }?.takeIf { parts -> parts.all { it in 0..255 } }
    if (v4 != null) {
        val (a, b) = v4[0] to v4[1]
        return a == 127 || a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) ||
            (a == 100 && b in 64..127)
    }
    if (':' in h) {
        val first = h.substringBefore(':').ifEmpty { "0" }
        if (h == "::1") return true
        val word = first.toIntOrNull(16) ?: return false
        // fc00::/7 (unique local) and fe80::/10 (link-local).
        return (word and 0xfe00) == 0xfc00 || (word and 0xffc0) == 0xfe80
    }
    return false
}

private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".ts.net")

/** `scheme://host:port` of [address] (ws/wss as http/https), the key a proxy login is kept under; null when it isn't a URL. */
fun signin4OriginKey(address: String): String? {
    val raw = address.trim().takeIf { it.isNotEmpty() } ?: return null
    val withScheme = if ("://" in raw) raw else "http://$raw"
    val url = runCatching { Url(withScheme) }.getOrNull() ?: return null
    return signin4OriginKey(url)
}

/** As [signin4OriginKey] for a parsed URL. */
fun signin4OriginKey(url: Url): String? {
    val scheme = when (url.protocol.name.lowercase()) {
        "http", "ws" -> "http"
        "https", "wss" -> "https"
        else -> return null
    }
    val host = url.host.lowercase().trim('[', ']').trimEnd('.').takeIf { it.isNotEmpty() } ?: return null
    return "$scheme://$host:${url.port}"
}

/**
 * The realm of a reverse proxy's basic-auth challenge: a 401 whose `WWW-Authenticate` offers `Basic` (alone or among
 * other schemes). Hermes itself never answers like that, so such a 401 is the proxy asking for its login, not the
 * gateway's sign-in ending. Null when [status] isn't such a challenge; an empty string when it names no realm.
 */
fun signin4BasicChallengeRealm(status: Int, wwwAuthenticate: List<String>?): String? {
    if (status != 401 || wwwAuthenticate.isNullOrEmpty()) return null
    for (header in wwwAuthenticate) {
        val match = BASIC_CHALLENGE.find(header) ?: continue
        return REALM.find(header, match.range.last + 1)?.groupValues?.get(1)?.take(REALM_MAX).orEmpty()
    }
    return null
}

/** `Basic` as an auth-scheme token: at the start or after a comma, followed by a space, a comma or the end. */
private val BASIC_CHALLENGE = Regex("(?i)(?:^|,)\\s*basic(?=\\s|,|$)")
private val REALM = Regex("(?i)realm\\s*=\\s*\"([^\"]{0,200})\"")
private const val REALM_MAX = 80

/** What a gateway call stopped by the proxy's basic-auth fails with; the screens word it themselves. */
const val PROXY_LOGIN_NEEDED =
    "The reverse proxy in front of the gateway asks for its own user name and password (HTTP basic auth)."

/** Whether [response] is the proxy's basic-auth challenge, as the failure the app reports for it; null when it isn't one. */
fun signin4ProxyLoginFailure(response: HttpResponse): GatewayFailure.ProxyLogin? {
    signin4BasicChallengeRealm(response.status.value, response.headers.getAll(HttpHeaders.WWWAuthenticate)) ?: return null
    return GatewayFailure.ProxyLogin(loginSent = signin4SentBasic(response.request.headers[HttpHeaders.Authorization]))
}

/** Whether an `Authorization` header value is a basic-auth login. */
fun signin4SentBasic(authorization: String?): Boolean = authorization?.trimStart()?.startsWith("Basic ", ignoreCase = true) == true
