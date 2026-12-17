package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReachProxySignInTest {

    @Test
    fun aCookieHeaderSplitsIntoItsPairs() {
        assertEquals(listOf("authelia_session" to "abc", "theme" to "dark"), reachParseCookieHeader("authelia_session=abc; theme=dark"))
        assertEquals(listOf("a" to "b=c"), reachParseCookieHeader(" a=b=c ;; =x; bad name=1"))
        assertEquals(emptyList(), reachParseCookieHeader(""))
    }

    @Test
    fun theSignInEndsBackOnTheGatewaysOwnOrigin() {
        val signIn = ReachProxySignIn(PersistentCookiesStorage(InMemoryKeyValueStore()))
        assertTrue(signIn.isGateway("https://hermes.example.com", "https://hermes.example.com/?code=1"))
        assertFalse(signIn.isGateway("https://hermes.example.com", "https://auth.example.com/login"))
        assertFalse(signIn.isGateway("https://hermes.example.com", "http://hermes.example.com/"))
        assertFalse(signIn.isGateway("https://hermes.example.com", "https://hermes.example.com:8443/"))
    }

    @Test
    fun keptCookiesGoWithTheGatewaysRequestsOnly() = runTest {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val signIn = ReachProxySignIn(cookies)
        assertEquals(1, signIn.keep("https://hermes.example.com", "authelia_session=abc"))
        val sent = mutableListOf<String?>()
        val client = createHttpClient(MockEngine { request -> sent += request.headers[HttpHeaders.Cookie]; respond("{}") }, cookies)
        client.get("https://hermes.example.com/api/status")
        client.get("https://other.example.com/api/status")
        assertEquals("authelia_session=abc", sent[0])
        assertNull(sent[1])
    }
}
