package dev.hermeskotlin.core.gateway

import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.Url
import io.ktor.http.isSecure
import kotlinx.serialization.Serializable

/*
 * Pangolin resource access tokens (endpoints4), ported from upstream PR #714 (MIT): a gateway behind a
 * Pangolin-protected resource is reached without Pangolin's browser login by sending the resource's access token
 * (its ID and secret) with every request to that host. Stored per host beside the Cloudflare Access service tokens
 * ([AccessTokens], the encrypted store), and sent only to that host, only over TLS.
 */

/** A Pangolin resource access token: lets the app through Pangolin without a browser login. */
@Serializable
data class PangolinAccessToken(
    val pangolinAccessTokenId: String,
    val pangolinAccessTokenSecret: String,
) {
    /** Both halves are there; a half-filled token is never sent. */
    val usable: Boolean get() = pangolinAccessTokenId.isNotBlank() && pangolinAccessTokenSecret.isNotBlank()

    override fun toString(): String = "PangolinAccessToken(<hidden>)"
}

const val PANGOLIN_ACCESS_TOKEN_ID = "P-Access-Token-Id"
const val PANGOLIN_ACCESS_TOKEN = "P-Access-Token"

/** The headers that carry [url]'s host's Pangolin token: none over plain http, none for another host. */
suspend fun pangolinHeaders(tokens: AccessTokens, url: Url): Map<String, String> {
    if (!url.protocol.isSecure()) return emptyMap()
    val token = tokens.getPangolin(url.host)?.takeIf { it.usable } ?: return emptyMap()
    return mapOf(PANGOLIN_ACCESS_TOKEN_ID to token.pangolinAccessTokenId, PANGOLIN_ACCESS_TOKEN to token.pangolinAccessTokenSecret)
}

/**
 * Sends the host's Pangolin resource access token on every gateway request, the `/api/ws` upgrade included. Only over
 * https/wss: the secret must never cross a network in plain text. Installed beside [cloudflareAccess] by the client
 * builder (HttpClientFactory.kt), with the same [AccessTokens].
 */
fun pangolinAccess(tokens: AccessTokens) = createClientPlugin("PangolinAccess") {
    onRequest { request, _ ->
        if (!request.url.protocol.isSecure()) return@onRequest
        val token = tokens.getPangolin(request.url.host)?.takeIf { it.usable } ?: return@onRequest
        request.headers[PANGOLIN_ACCESS_TOKEN_ID] = token.pangolinAccessTokenId
        request.headers[PANGOLIN_ACCESS_TOKEN] = token.pangolinAccessTokenSecret
    }
}

/**
 * Pangolin turning down a request that carried a resource access token: it answers 401, or redirects (302) to its
 * login page, before the request reaches Hermes.
 */
fun isPangolinRefusal(status: Int, pangolinTokenSent: Boolean): Boolean =
    pangolinTokenSent && (status == 401 || status == 302)
