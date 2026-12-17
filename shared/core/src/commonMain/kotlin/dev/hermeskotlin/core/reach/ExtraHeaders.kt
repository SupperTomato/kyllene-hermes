package dev.hermeskotlin.core.reach

import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.isSecure

/**
 * Sends each gateway's own extra headers ([ReachGatewaySettings.headers]) with every request to it, the `/api/ws`
 * upgrade included, for a reverse proxy that wants one (an API key, an Authelia or Pomerium header). Only over
 * https/wss and only to that gateway's own origin: the values are secrets. A header the request already has stays.
 */
fun reachExtraHeaders() = createClientPlugin("ReachExtraHeaders") {
    onRequest { request, _ ->
        // Built, so the port is the real one (443 for a URL that doesn't say it), as the session token reads it.
        val url = request.url.build()
        if (!url.protocol.isSecure()) return@onRequest
        val settings = ReachRuntime.store?.forOrigin(url.host, url.port, https = true) ?: return@onRequest
        for (header in settings.headers) {
            if (request.headers.contains(header.name)) continue
            request.headers.append(header.name, header.value)
        }
    }
}

/** Why a header can't be saved. */
enum class ReachHeaderProblem { BadName, Reserved, BadValue, Duplicate }

/**
 * What's wrong with a header named [name] with [value], among [others] already listed; null when it's fine. Names are
 * HTTP tokens; headers the app or the connection itself sets (Host, Cookie, Authorization, the WebSocket ones, the
 * sign-in's and Cloudflare Access's) are refused, and so are line breaks, which would smuggle in another header.
 */
fun reachHeaderProblem(name: String, value: String, others: List<ReachHeader> = emptyList()): ReachHeaderProblem? {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trimmed.any { it !in TOKEN_CHARS }) return ReachHeaderProblem.BadName
    val lower = trimmed.lowercase()
    if (lower in RESERVED || RESERVED_PREFIXES.any { lower.startsWith(it) }) return ReachHeaderProblem.Reserved
    if (value.any { it == '\r' || it == '\n' || it == '\u0000' }) return ReachHeaderProblem.BadValue
    if (others.any { it.name.trim().equals(trimmed, ignoreCase = true) }) return ReachHeaderProblem.Duplicate
    return null
}

private val TOKEN_CHARS: Set<Char> = (('a'..'z') + ('A'..'Z') + ('0'..'9') + "!#$%&'*+-.^_`|~".toList()).toSet()

private val RESERVED = setOf(
    "host", "cookie", "authorization", "proxy-authorization", "content-length", "content-type", "transfer-encoding",
    "connection", "upgrade", "te", "trailer", "keep-alive", "origin", "accept-encoding", "x-hermes-session-token",
)

private val RESERVED_PREFIXES = listOf("sec-websocket-", "cf-access-", "proxy-")
