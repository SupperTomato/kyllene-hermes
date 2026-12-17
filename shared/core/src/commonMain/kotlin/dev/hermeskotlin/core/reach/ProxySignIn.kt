package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.gateway.GatewayUrl
import io.ktor.http.Cookie
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** `name=value` pairs from a `Cookie:` header's text (`a=1; b=2`), as a web view reports a page's cookies. */
fun reachParseCookieHeader(header: String): List<Pair<String, String>> =
    header.split(';').mapNotNull { part ->
        val trimmed = part.trim()
        val eq = trimmed.indexOf('=')
        if (eq <= 0) null else trimmed.substring(0, eq).trim() to trimmed.substring(eq + 1).trim()
    }.filter { (name, _) -> name.isNotEmpty() && name.none { it.isWhitespace() || it == ',' } }

/**
 * A sign-in through the login page of a proxy in front of the gateway (Authelia, TinyAuth, Authentik…): the page
 * runs in the app's own view, and once it lands back on the gateway, the cookies the proxy set there go into the
 * gateway's cookie jar, so every call and the `/api/ws` upgrade carry them as a browser would. Only the cookies the
 * view would send to the gateway's own address are taken.
 */
class ReachProxySignIn(private val cookies: PersistentCookiesStorage) {

    /** Whether [pageUrl] is the gateway at [gateway] (same scheme, host and port): where the sign-in ends. */
    fun isGateway(gateway: String, pageUrl: String): Boolean {
        val target = GatewayUrl.parseOrNull(gateway)?.let { runCatching { Url(it.value) }.getOrNull() } ?: return false
        val page = runCatching { Url(pageUrl) }.getOrNull() ?: return false
        return page.protocol == target.protocol && page.host.equals(target.host, ignoreCase = true) && page.port == target.port
    }

    /** Puts the cookies in [cookieHeader] into the jar for [gateway]; how many were taken. */
    suspend fun keep(gateway: String, cookieHeader: String?): Int {
        val url = GatewayUrl.parseOrNull(gateway)?.let { runCatching { Url(it.value) }.getOrNull() } ?: return 0
        val pairs = cookieHeader?.let(::reachParseCookieHeader).orEmpty()
        for ((name, value) in pairs) {
            cookies.addCookie(
                url,
                Cookie(name = name, value = value, domain = url.host, path = "/", secure = url.protocol == URLProtocol.HTTPS, httpOnly = true),
            )
        }
        return pairs.size
    }
}
