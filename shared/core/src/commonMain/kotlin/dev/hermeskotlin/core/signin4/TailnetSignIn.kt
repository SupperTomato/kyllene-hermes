package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.SessionTokens
import dev.hermeskotlin.core.auth.SignInGate
import dev.hermeskotlin.core.gateway.GatewayStatus
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.gatewayFailure
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** The sign-in provider the gateway's tailnet-identity plugin registers (server-patches/port4-signin4). */
const val SIGNIN4_TAILNET_PROVIDER = "tailscale"

/** The gateway lists the tailnet-identity sign-in. */
val GatewayStatus.signin4SupportsTailnet: Boolean get() = SIGNIN4_TAILNET_PROVIDER in authProviders

/** Whether [host] is a tailnet address (100.64.0.0/10 or a `.ts.net` name), where the tailnet sign-in could work. */
fun signin4IsTailnetHost(host: String): Boolean {
    val h = host.lowercase().trim('[', ']').trimEnd('.')
    if (h.endsWith(".ts.net")) return true
    val parts = h.split('.')
    return parts.size == 4 && parts[0] == "100" && (parts[1].toIntOrNull() ?: -1) in 64..127 && parts.drop(2).all { (it.toIntOrNull() ?: -1) in 0..255 }
}

@Serializable
private data class TailnetErrorBody(val detail: String? = null, val error: String? = null)

/**
 * Sign-in by tailnet identity, with no password: the app opens `/auth/login?provider=tailscale` on the gateway and
 * follows its redirects itself, through the plugin's `/ts-auth/authorize` (which reads the identity `tailscale serve`
 * attaches to the request) and back to `/auth/callback`, collecting the session cookies the way a browser would. Only
 * redirects on the gateway's own origin are followed; anything else, or a refusal, ends it with the gateway's words.
 */
class TailnetSignIn(
    private val client: HttpClient,
    private val nativeTokens: NativeTokens,
    private val sessionTokens: SessionTokens,
) {

    suspend fun signIn(url: GatewayUrl): ApiResult<Unit> = SignInGate.change {
        val origin = Url(url.value)
        var next = URLBuilder(url.resolve("auth/login")).apply { parameters.append("provider", SIGNIN4_TAILNET_PROVIDER) }.build()
        try {
            repeat(MAX_HOPS) {
                val response = client.get(next)
                val status = response.status.value
                if (status in 300..399) {
                    val location = response.headers[HttpHeaders.Location] ?: return@change ApiResult.Failed(status, NO_LOCATION)
                    val target = URLBuilder(next).takeFrom(location).build()
                    if (!sameOrigin(origin, target)) return@change ApiResult.Failed(status, OFF_GATEWAY)
                    // Back on the gateway's pages: the session's cookies are set by now.
                    if (!isAuthStep(url, target)) return@change finished(url)
                    next = target
                } else if (response.status.value in 200..299) {
                    return@change finished(url)
                } else {
                    return@change refused(response)
                }
            }
            ApiResult.Failed(0, TOO_MANY_HOPS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Unavailable(e.message ?: e::class.simpleName ?: "Connection failed", gatewayFailure(e))
        }
    }

    /** Signed in when the gateway now says who this is; the other sign-ins' tokens then go, so they can't win over it. */
    private suspend fun finished(url: GatewayUrl): ApiResult<Unit> {
        val me = try {
            client.get(url.resolve("api/auth/me"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ApiResult.Unavailable(e.message ?: "Connection failed", gatewayFailure(e))
        }
        if (!me.status.isSuccessCode()) return if (me.status == HttpStatusCode.Unauthorized) ApiResult.InvalidCredentials else refused(me)
        nativeTokens.set(url, null)
        sessionTokens.set(url, null)
        return ApiResult.Success(Unit)
    }

    private suspend fun refused(response: HttpResponse): ApiResult<Unit> {
        signin4ProxyLoginFailure(response)?.let { return ApiResult.Failed(response.status.value, PROXY_LOGIN_NEEDED, it) }
        val body = runCatching { response.body<TailnetErrorBody>() }.getOrNull()
        val message = body?.detail ?: body?.error ?: "HTTP ${response.status.value}"
        return when (response.status.value) {
            401, 403 -> ApiResult.Failed(response.status.value, message, GatewayFailure.Forbidden)
            429 -> ApiResult.RateLimited
            in 500..599 -> ApiResult.Unavailable(message, GatewayFailure.ServerError(response.status.value))
            else -> ApiResult.Failed(response.status.value, message)
        }
    }

    private fun HttpStatusCode.isSuccessCode() = value in 200..299

    private fun sameOrigin(a: Url, b: Url) = a.protocol == b.protocol && a.host.equals(b.host, ignoreCase = true) && a.port == b.port

    /** The gateway's sign-in routes and the plugin's: everything else is a page the sign-in has landed on. */
    private fun isAuthStep(gateway: GatewayUrl, target: Url): Boolean {
        val base = Url(gateway.value).encodedPath.trimEnd('/')
        val path = target.encodedPath.removePrefix(base)
        return AUTH_PATHS.any { path.startsWith(it) }
    }

    private companion object {
        const val MAX_HOPS = 8
        val AUTH_PATHS = listOf("/auth/", "/ts-auth/")
        const val NO_LOCATION = "The gateway sent the sign-in somewhere it didn't say."
        const val OFF_GATEWAY = "The tailnet sign-in tried to leave the gateway's address, so Luna stopped it."
        const val TOO_MANY_HOPS = "The tailnet sign-in went round in circles."
    }
}
