package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLProtocol
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Signin4ProxyBasicAuthTest {

    private val login = ProxyBasicLogin("made-up-user", "made-up-pass")
    private val basic = "Basic bWFkZS11cC11c2VyOm1hZGUtdXAtcGFzcw=="

    @Test
    fun theHeaderIsRfc7617() = assertEquals(basic, signin4BasicHeader(login))

    @Test
    fun passwordsGoOnlyOverHttpsOrToThisNetwork() {
        assertTrue(signin4ProxyLoginAllowed(URLProtocol.HTTPS, "gw.fixture.example"))
        assertTrue(signin4ProxyLoginAllowed(URLProtocol.WSS, "gw.fixture.example"))
        assertFalse(signin4ProxyLoginAllowed(URLProtocol.HTTP, "gw.fixture.example"))
        assertFalse(signin4ProxyLoginAllowed(URLProtocol.WS, "203.0.113.7"))
        for (host in listOf("127.0.0.1", "localhost", "10.1.2.3", "172.20.0.1", "192.168.1.20", "169.254.3.4", "100.101.102.103",
            "gw.local", "gw.lan", "gw.home.arpa", "box.tail0000.ts.net", "[::1]", "fd12::1", "fe80::1")) {
            assertTrue(signin4ProxyLoginAllowed(URLProtocol.HTTP, host), host)
        }
        for (host in listOf("172.32.0.1", "100.128.0.1", "8.8.8.8", "2001:db8::1", "gw.fixture.example", "local.fixture.example")) {
            assertFalse(signin4IsLocalHost(host), host)
        }
    }

    @Test
    fun originsKeyLogins() {
        assertEquals("https://gw.fixture.example:443", signin4OriginKey("https://GW.fixture.example/hermes/"))
        assertEquals("https://gw.fixture.example:443", signin4OriginKey("wss://gw.fixture.example/api/ws"))
        assertEquals("http://192.168.1.20:9119", signin4OriginKey("192.168.1.20:9119"))
        assertNull(signin4OriginKey(""))
    }

    @Test
    fun onlyABasicChallengeIsTheProxy() {
        assertEquals("Hermes", signin4BasicChallengeRealm(401, listOf("Basic realm=\"Hermes\"")))
        assertEquals("", signin4BasicChallengeRealm(401, listOf("basic")))
        assertEquals("x", signin4BasicChallengeRealm(401, listOf("Bearer, Basic realm=\"x\", charset=\"UTF-8\"")))
        assertNull(signin4BasicChallengeRealm(401, listOf("Bearer realm=\"Basic\"")))
        assertNull(signin4BasicChallengeRealm(401, listOf("Digest realm=\"x\"")))
        assertNull(signin4BasicChallengeRealm(401, null))
        assertNull(signin4BasicChallengeRealm(403, listOf("Basic realm=\"x\"")))
    }

    @Test
    fun loginsAreKeptPerOriginAndForgotten() = runTest {
        val store = InMemoryKeyValueStore()
        val logins = ProxyBasicLogins(store)
        assertTrue(logins.set("https://gw.fixture.example/", login))
        assertEquals(login, logins.get("https://gw.fixture.example/other/"))
        assertNull(logins.get("https://gw.fixture.example:8443/"))
        assertNull(logins.get("http://gw.fixture.example/"))
        // A second instance reads what the first stored.
        assertEquals(login, ProxyBasicLogins(store).get("https://gw.fixture.example"))
        logins.retainOnly(listOf("https://other.fixture.example"))
        assertNull(logins.get("https://gw.fixture.example"))
        assertNull(store.get("proxy_basic_logins.v1"))
        assertFalse("made-up-pass" in login.toString())
    }

    private suspend fun clientSeeing(sent: MutableList<String?>, reply: (String?) -> Pair<HttpStatusCode, String?> = { HttpStatusCode.OK to null }): Pair<ProxyBasicLogins, io.ktor.client.HttpClient> {
        val logins = ProxyBasicLogins(InMemoryKeyValueStore())
        logins.set("https://gw.fixture.example", login)
        logins.set("http://192.168.1.20:9119", login)
        logins.set("http://gw.fixture.example", login)
        val client = createHttpClient(
            MockEngine { request ->
                val auth = request.headers[HttpHeaders.Authorization]
                sent += auth
                val (status, challenge) = reply(auth)
                respond("{}", status, if (challenge != null) headersOf(HttpHeaders.WWWAuthenticate, challenge) else headersOf())
            },
            proxyLogins = logins,
        )
        return logins to client
    }

    @Test
    fun theClientSendsTheLoginOnlyWhereItBelongs() = runTest {
        val sent = mutableListOf<String?>()
        val (_, client) = clientSeeing(sent)
        client.get("https://gw.fixture.example/api/status")
        client.get("http://192.168.1.20:9119/api/sessions")
        client.get("https://other.fixture.example/api/status")
        // Saved for the plain-http address, but that host is off this network: never sent.
        client.get("http://gw.fixture.example/api/status")
        client.get("https://gw.fixture.example/api/x") { header(HttpHeaders.Authorization, "Bearer t") }
        assertEquals(listOf(basic, basic, null, null, "Bearer t"), sent)
    }

    @Test
    fun aProxyChallengeIsNeverASignOut() = runTest {
        val sent = mutableListOf<String?>()
        val (_, client) = clientSeeing(sent) { HttpStatusCode.Unauthorized to "Basic realm=\"Hermes\"" }
        val refused = apiCall { client.get("https://gw.fixture.example/api/sessions") }
        assertIs<ApiResult.Failed>(refused)
        assertEquals(GatewayFailure.ProxyLogin(loginSent = true), refused.failure)
        val missing = apiCall { client.get("https://other.fixture.example/api/sessions") }
        assertEquals(GatewayFailure.ProxyLogin(loginSent = false), (missing as ApiResult.Failed).failure)
        // The gateway's own 401 (no Basic challenge) still is.
        val (_, plain) = clientSeeing(mutableListOf()) { HttpStatusCode.Unauthorized to null }
        assertEquals(ApiResult.SessionExpired, apiCall { plain.get("https://gw.fixture.example/api/sessions") })
    }

    @Test
    fun theProbeSaysTheProxyAsks() = runTest {
        val (_, client) = clientSeeing(mutableListOf()) { auth -> HttpStatusCode.Unauthorized to "Basic realm=\"Home\"" }
        val asked = GatewayProbe(client).probe(GatewayUrl.parse("https://other.fixture.example"))
        assertEquals(ProbeResult.ProxyLoginRequired(GatewayUrl.parse("https://other.fixture.example"), "Home", loginSent = false), asked)
        val refused = GatewayProbe(client).probe(GatewayUrl.parse("https://gw.fixture.example"))
        assertIs<ProbeResult.ProxyLoginRequired>(refused)
        assertTrue(refused.loginSent)
    }
}
