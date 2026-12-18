package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.auth.NativeSession
import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.auth.SessionTokens
import dev.hermeskotlin.core.gateway.AccessToken
import dev.hermeskotlin.core.gateway.AccessTokens
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.http.Cookie
import io.ktor.http.Url
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Signin4PairCredentialsTest {

    private class Device {
        val store = InMemoryKeyValueStore()
        val cookies = PersistentCookiesStorage(store)
        val sessionTokens = SessionTokens(store)
        val native = NativeTokens(store)
        val access = AccessTokens(store)
        val proxy = ProxyBasicLogins(store)
        val gateways = GatewayRepository(store)
        val credentials = Signin4PairCredentials(cookies, sessionTokens, native, access, proxy, gateways)
    }

    private val gateway = SavedGateway("https://gw.fixture.example/", provider = "basic", name = "Home", localUrl = "http://192.168.1.20:9119/")
    private val api = Url("https://gw.fixture.example/api/auth/me")

    @Test
    fun aPasswordSessionTravelsWithTheProxyLoginAndAccessToken() = runTest {
        val phone = Device()
        phone.cookies.addCookie(api, Cookie("hermes_session_at", "made-up-at", path = "/", domain = "gw.fixture.example"))
        phone.cookies.addCookie(api, Cookie("hermes_session_provider", "basic", path = "/", domain = "gw.fixture.example"))
        phone.proxy.set(gateway.url, ProxyBasicLogin("made-up-user", "made-up-pass"))
        phone.access.set("gw.fixture.example", AccessToken("made-up-id", "made-up-secret"))
        assertEquals(Signin4PairShare.Session, phone.credentials.share(gateway))
        val signIn = Signin4PairSignIn.decode(phone.credentials.collect(gateway).encode())
        assertNotNull(signIn)
        assertTrue(signIn.signsIn)

        val computer = Device()
        val saved = computer.credentials.apply(signIn)
        assertEquals(gateway.gatewayUrl.value, saved.url)
        assertEquals(saved, computer.gateways.all().find(saved.url))
        assertEquals("made-up-at", computer.cookies.get(api).first { it.name == "hermes_session_at" }.value)
        assertTrue(computer.cookies.hasCookies(Url("http://192.168.1.20:9119/api/sessions")))
        assertEquals(ProxyBasicLogin("made-up-user", "made-up-pass"), computer.proxy.get(gateway.url))
        assertEquals(AccessToken("made-up-id", "made-up-secret"), computer.access.get("gw.fixture.example"))
    }

    @Test
    fun anIdentityProvidersSessionIsNotShared() = runTest {
        val phone = Device()
        phone.cookies.addCookie(api, Cookie("hermes_session_at", "made-up-at", path = "/", domain = "gw.fixture.example"))
        phone.cookies.addCookie(api, Cookie("hermes_session_provider", "nous", path = "/", domain = "gw.fixture.example"))
        assertEquals(Signin4PairShare.AddressOnly, phone.credentials.share(gateway))
        val signIn = phone.credentials.collect(gateway)
        assertTrue(signIn.cookies.isEmpty())
        val computer = Device()
        computer.credentials.apply(signIn)
        // Only the address came: nothing is saved, the sign-in screen opens for it.
        assertNull(computer.gateways.all().find(gateway.url))
    }

    @Test
    fun aBrowserSignInsTokensStay() = runTest {
        val phone = Device()
        phone.native.set(gateway.gatewayUrl, NativeSession(accessToken = "made-up-at", refreshToken = "made-up-rt"))
        assertEquals(Signin4PairShare.AddressOnly, phone.credentials.share(gateway))
    }

    @Test
    fun aSessionTokenTravels() = runTest {
        val phone = Device()
        phone.sessionTokens.set(gateway.gatewayUrl, "made-up-token")
        assertEquals(Signin4PairShare.SessionToken, phone.credentials.share(gateway))
        val computer = Device()
        computer.credentials.apply(phone.credentials.collect(gateway))
        assertEquals("made-up-token", computer.sessionTokens.get(gateway.gatewayUrl))
    }
}
