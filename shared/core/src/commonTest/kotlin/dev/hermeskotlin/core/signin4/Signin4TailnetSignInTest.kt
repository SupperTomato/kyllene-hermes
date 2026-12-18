package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.auth.SessionTokens
import dev.hermeskotlin.core.gateway.GatewayStatus
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Signin4TailnetSignInTest {

    private val gateway = GatewayUrl.parse("https://box.tail0000.ts.net")

    private class Setup(val signIn: TailnetSignIn, val cookies: PersistentCookiesStorage, val tokens: SessionTokens, val seen: List<String>)

    private suspend fun setup(handler: MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData): Setup {
        val store = InMemoryKeyValueStore()
        val cookies = PersistentCookiesStorage(store)
        val tokens = SessionTokens(store)
        tokens.set(gateway, "made-up-old-token")
        val seen = mutableListOf<String>()
        val client = createHttpClient(MockEngine { request -> seen += request.url.encodedPath; handler(request) }, cookies = cookies)
        return Setup(TailnetSignIn(client, NativeTokens(store), tokens), cookies, tokens, seen)
    }

    private fun MockRequestHandleScope.redirect(to: String, cookie: String? = null) = respond(
        "", HttpStatusCode.Found,
        if (cookie != null) headersOf(HttpHeaders.Location to listOf(to), HttpHeaders.SetCookie to listOf(cookie)) else headersOf(HttpHeaders.Location, to),
    )

    @Test
    fun followsTheProviderIntoTheCookieJar() = runTest {
        val s = setup { request ->
            when (request.url.encodedPath) {
                "/auth/login" -> {
                    assertEquals("tailscale", request.url.parameters["provider"])
                    redirect("/ts-auth/authorize?state=s1&redirect_uri=https%3A%2F%2Fbox.tail0000.ts.net%2Fauth%2Fcallback", "hermes_session_pkce=p; Path=/; Secure; HttpOnly")
                }
                "/ts-auth/authorize" -> redirect("https://box.tail0000.ts.net/auth/callback?code=c1&state=s1")
                "/auth/callback" -> {
                    assertTrue(request.headers[HttpHeaders.Cookie].orEmpty().contains("hermes_session_pkce=p"))
                    redirect("/", "hermes_session_at=made-up-at; Path=/; Secure; HttpOnly")
                }
                "/api/auth/me" -> if (request.headers[HttpHeaders.Cookie].orEmpty().contains("hermes_session_at=made-up-at")) respond("{\"user_id\":\"u@fixture.example\"}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    else respond("", HttpStatusCode.Unauthorized)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        assertEquals(ApiResult.Success(Unit), s.signIn.signIn(gateway))
        assertEquals(listOf("/auth/login", "/ts-auth/authorize", "/auth/callback", "/api/auth/me"), s.seen)
        assertTrue(s.cookies.hasCookies(Url("https://box.tail0000.ts.net/api/sessions")))
        // Another sign-in's token can't win over the new session.
        assertNull(s.tokens.get(gateway))
    }

    @Test
    fun aRefusalSaysWhy() = runTest {
        val s = setup { request ->
            when (request.url.encodedPath) {
                "/auth/login" -> redirect("/ts-auth/authorize?state=s1")
                else -> respond("{\"detail\":\"This tailnet account isn't allowed.\"}", HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val result = s.signIn.signIn(gateway)
        assertIs<ApiResult.Failed>(result)
        assertEquals("This tailnet account isn't allowed.", result.message)
        assertEquals("made-up-old-token", s.tokens.get(gateway))
    }

    @Test
    fun neverLeavesTheGateway() = runTest {
        val s = setup { request ->
            if (request.url.host == "box.tail0000.ts.net") redirect("https://elsewhere.fixture.example/steal") else respond("", HttpStatusCode.OK)
        }
        assertIs<ApiResult.Failed>(s.signIn.signIn(gateway))
        assertEquals(listOf("/auth/login"), s.seen)
    }

    @Test
    fun theButtonShowsOnlyForAGatewayThatListsIt() {
        assertTrue(GatewayStatus(authProviders = listOf("basic", "tailscale")).signin4SupportsTailnet)
        assertFalse(GatewayStatus(authProviders = listOf("basic")).signin4SupportsTailnet)
        assertTrue(signin4IsTailnetHost("100.100.1.2"))
        assertTrue(signin4IsTailnetHost("box.tail0000.ts.net"))
        assertFalse(signin4IsTailnetHost("192.168.1.2"))
        assertFalse(signin4IsTailnetHost("100.200.1.2"))
    }
}
