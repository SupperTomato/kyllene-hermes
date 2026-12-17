package dev.hermeskotlin.core.auth

import dev.hermeskotlin.core.gateway.GatewayStatus
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionTokenSignInTest {

    private val url = GatewayUrl.parse("http://100.64.0.1:9119")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = InMemoryKeyValueStore()
    private val cookies = PersistentCookiesStorage(store)
    private val native = NativeTokens(store)
    private val sessionTokens = SessionTokens(store)
    private val seen = mutableListOf<HttpRequestData>()

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): AuthApi {
        val client = createHttpClient(
            MockEngine { request -> seen += request; handler(request) },
            cookies, bearer = native, sessionTokens = sessionTokens,
        )
        return AuthApi(client, cookies, native, sessionTokens)
    }

    @Test
    fun aTokenTheGatewayTakesIsKeptAndSentInItsOwnHeader() = runTest {
        native.set(url, NativeSession("AT", "RT"))
        val auth = api { request ->
            when {
                request.headers[HERMES_SESSION_TOKEN_HEADER] != "secret" -> respond("{}", HttpStatusCode.Unauthorized, json)
                request.url.encodedPath.endsWith("ws-ticket") -> respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, json)
                else -> respond("""{"user_id":"token"}""", HttpStatusCode.OK, json)
            }
        }
        assertIs<ApiResult.Success<Unit>>(auth.signInWithSessionToken(url, "  secret "))
        assertTrue(auth.hasStoredSession(url))
        assertTrue(auth.usesSessionToken(url))
        // The browser sign-in's tokens went, so Authorization is left for a proxy.
        assertNull(native.get(url))
        seen.clear()
        assertIs<ApiResult.Success<WsTicket>>(auth.mintWsTicket(url))
        assertEquals("secret", seen.single().headers[HERMES_SESSION_TOKEN_HEADER])
        assertNull(seen.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun aTokenTheGatewayTurnsDownIsForgotten() = runTest {
        val auth = api { respond("{}", HttpStatusCode.Unauthorized, json) }
        assertEquals(ApiResult.InvalidCredentials, auth.signInWithSessionToken(url, "wrong"))
        assertFalse(auth.hasStoredSession(url))
        assertNull(sessionTokens.get(url))
    }

    @Test
    fun onlyTheTokensGatewayAndItsApiGetIt() = runTest {
        sessionTokens.set(url, "secret")
        val auth = api { respond("""{"user_id":"u"}""", HttpStatusCode.OK, json) }
        auth.me(GatewayUrl.parse("http://100.64.0.1:9120"))
        assertNull(seen.last().headers[HERMES_SESSION_TOKEN_HEADER])
        auth.me(GatewayUrl.parse("http://100.64.0.2:9119"))
        assertNull(seen.last().headers[HERMES_SESSION_TOKEN_HEADER])
        auth.me(url)
        assertEquals("secret", seen.last().headers[HERMES_SESSION_TOKEN_HEADER])
        // The public sign-in routes get nothing.
        auth.signOut(url)
        assertTrue(seen.last().url.encodedPath.endsWith("/auth/logout"))
        assertNull(seen.last().headers[HERMES_SESSION_TOKEN_HEADER])
    }

    @Test
    fun signingOutOrInAnotherWayForgetsTheToken() = runTest {
        val auth = api { respond("""{"user_id":"u"}""", HttpStatusCode.OK, json) }
        sessionTokens.set(url, "secret")
        auth.signOut(url)
        assertNull(sessionTokens.get(url))
        sessionTokens.set(url, "secret")
        assertIs<ApiResult.Success<Unit>>(auth.signIn(url, "basic", "me", "pw"))
        assertNull(sessionTokens.get(url))
    }

    @Test
    fun aGatewayWithOnlyTheSessionTokenProviderCanBeSignedIn() {
        val status = GatewayStatus(version = "0.23.0", authRequired = true, authProviders = listOf(SESSION_TOKEN_PROVIDER))
        assertTrue(status.supportsSessionToken)
        assertTrue(ProbeResult.Reachable(url, status).canSignIn)
        assertFalse(GatewayStatus(version = "0.23.0", authRequired = true, authProviders = listOf("basic")).supportsSessionToken)
    }
}
