package dev.hermeskotlin.core.gateway

import io.ktor.http.URLBuilder
import io.ktor.http.Url
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * A setup link for a gateway, as a pairing QR code carries it: `hermes://connect?url=<address>` plus, optionally, its
 * address on its own network (`local`), a name (`name`) and its deployment session token (`token`). The desktop app
 * shows one for the gateway it is on; the phone scans it (or its camera opens it) and fills the connect screen, which
 * still asks before it signs in. [url] is a gateway address [GatewayUrl] takes.
 */
data class ConnectLink(
    val url: String,
    val localUrl: String? = null,
    val name: String? = null,
    val sessionToken: String? = null,
) {
    /** The link as a QR code carries it. */
    fun toUri(): String = URLBuilder("$CONNECT_LINK_SCHEME://$CONNECT_LINK_HOST").apply {
        parameters.append("url", url)
        localUrl?.let { parameters.append("local", it) }
        name?.let { parameters.append("name", it) }
        sessionToken?.let { parameters.append("token", it) }
    }.buildString()

    companion object {
        /**
         * The link [text] holds: a `hermes://connect` (or `luna://connect`, or an older app name's) link with a usable `url`, or a bare
         * gateway address (`http://…`, as a QR code of the address alone has it). Null for anything else.
         */
        fun parse(text: String?): ConnectLink? {
            val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val scheme = raw.substringBefore(':', "").lowercase()
            if (scheme == "http" || scheme == "https") {
                return GatewayUrl.parseOrNull(raw)?.let { ConnectLink(it.value) }
            }
            if (!isConnectLinkScheme(scheme)) return null
            val uri = runCatching { Url(raw) }.getOrNull() ?: return null
            if (!uri.host.equals(CONNECT_LINK_HOST, ignoreCase = true)) return null
            val url = uri.parameters["url"]?.let(GatewayUrl::parseOrNull)?.value ?: return null
            val local = uri.parameters["local"]?.let(GatewayUrl::parseOrNull)?.value?.takeIf { it != url }
            val name = uri.parameters["name"]?.trim()?.take(CONNECT_LINK_NAME_MAX)?.takeIf { it.isNotEmpty() }
            val token = uri.parameters["token"]?.trim()?.takeIf { it.isNotEmpty() }
            return ConnectLink(url, local, name, token)
        }
    }
}

const val CONNECT_LINK_SCHEME = "hermes"
const val CONNECT_LINK_DESKTOP_SCHEME = "luna"
const val CONNECT_LINK_HOST = "connect"

/** Schemes of the app's names before Luna, whose setup links old QR codes may still carry. */
val CONNECT_LINK_LEGACY_SCHEMES = setOf("herald", "kyllene")

/** Whether [scheme] (any case) is one a setup link may have. */
fun isConnectLinkScheme(scheme: String): Boolean = scheme.lowercase().let {
    it == CONNECT_LINK_SCHEME || it == CONNECT_LINK_DESKTOP_SCHEME || it in CONNECT_LINK_LEGACY_SCHEMES
}
private const val CONNECT_LINK_NAME_MAX = 60

/**
 * Setup links that came from outside the connect screen (the camera app opening one, a scan): the app moves to the
 * connect screen ([pending]) and it takes the link ([take]). A session token the link carried waits for that gateway's
 * sign-in screen ([takeToken]), where the user signs in with it.
 */
object ConnectLinkInbox {
    private val _pending = MutableStateFlow<ConnectLink?>(null)

    /** A link waiting for the connect screen. */
    val pending: StateFlow<ConnectLink?> = _pending.asStateFlow()

    private val tokens = MutableStateFlow<Map<String, String>>(emptyMap())

    fun offer(link: ConnectLink) {
        _pending.value = link
    }

    /** The waiting link, once. */
    fun take(): ConnectLink? = _pending.getAndUpdate { null }

    /** Keeps [link]'s session token for its gateway's sign-in. */
    fun holdToken(link: ConnectLink) {
        val token = link.sessionToken ?: return
        tokens.value = tokens.value + (link.url to token)
    }

    /** The token a setup link brought for [url], once. */
    fun takeToken(url: String): String? {
        var taken: String? = null
        tokens.getAndUpdate { held -> taken = held[url]; held - url }
        return taken
    }
}
