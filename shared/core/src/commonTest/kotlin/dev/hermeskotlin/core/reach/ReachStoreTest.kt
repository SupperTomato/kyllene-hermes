package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.Headers
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReachStoreTest {

    @AfterTest
    fun forgetTheStore() {
        ReachRuntime.store = null
    }

    @Test
    fun settingsAreFoundByTheGatewaysOwnOrHomeAddress() {
        val all = mapOf("https://hermes.example.ts.net" to ReachGatewaySettings(trustUserCas = true))
        val homes = listOf("https://hermes.example.ts.net" to "http://192.168.1.5:9119")
        assertEquals(true, reachSettingsFor(all, homes, "hermes.example.ts.net", 443)?.trustUserCas)
        assertEquals(true, reachSettingsFor(all, homes, "192.168.1.5", 9119)?.trustUserCas)
        assertNull(reachSettingsFor(all, homes, "192.168.1.5", 80))
        assertNull(reachSettingsFor(all, homes, "other.example", 443))
        // Narrowed to a scheme, a plain-http origin isn't an https one.
        assertNull(reachSettingsFor(all, homes, "192.168.1.5", 9119, https = true))
    }

    @Test
    fun updatesAreKeptAndAnEmptyOneIsForgotten() = runTest {
        val kv = InMemoryKeyValueStore()
        val store = ReachStore(kv)
        store.update("https://a.example") { it.copy(wakeMac = "aa:bb:cc:dd:ee:ff") }
        assertEquals("aa:bb:cc:dd:ee:ff", ReachStore(kv).get("https://a.example").wakeMac)
        store.forget("https://a.example")
        assertEquals(ReachGatewaySettings(), ReachStore(kv).get("https://a.example"))
        assertNull(kv.get("reach_gateways.v1"))
    }

    @Test
    fun aChangeIsAnnounced() = runTest {
        val store = ReachStore(InMemoryKeyValueStore())
        val heard = mutableListOf<String>()
        ReachRuntime.onChanged { heard += it }
        store.update("https://a.example") { it.copy(autoWake = true) }
        assertTrue("https://a.example" in heard)
    }

    @Test
    fun extraHeadersGoOnlyOverHttpsToTheirOwnGateway() = runTest {
        val kv = InMemoryKeyValueStore()
        val gateways = GatewayRepository(kv)
        gateways.save(SavedGateway("https://hermes.example.com"))
        val store = ReachStore(kv, gateways)
        store.update("https://hermes.example.com") { it.copy(headers = listOf(ReachHeader("X-Api-Key", "secret"))) }
        val seen = mutableListOf<Pair<String, Headers>>()
        val engine = MockEngine { request ->
            seen += request.url.toString() to request.headers
            respond("{}")
        }
        val client = createHttpClient(engine, gatewayHeaders = true)
        client.get("https://hermes.example.com/api/status")
        client.get("http://hermes.example.com/api/status")
        client.get("https://other.example.com/api/status")
        assertEquals("secret", seen[0].second["X-Api-Key"])
        assertNull(seen[1].second["X-Api-Key"])
        assertNull(seen[2].second["X-Api-Key"])
        // A client made without them sends none, the gateway's own included.
        createHttpClient(engine).get("https://hermes.example.com/api/status")
        assertNull(seen[3].second["X-Api-Key"])
    }

    @Test
    fun headersAreCheckedBeforeTheyAreSaved() {
        assertNull(reachHeaderProblem("X-Api-Key", "abc"))
        assertEquals(ReachHeaderProblem.BadName, reachHeaderProblem("X Api", "abc"))
        assertEquals(ReachHeaderProblem.BadName, reachHeaderProblem("", "abc"))
        assertEquals(ReachHeaderProblem.Reserved, reachHeaderProblem("Host", "evil"))
        assertEquals(ReachHeaderProblem.Reserved, reachHeaderProblem("cookie", "a=b"))
        assertEquals(ReachHeaderProblem.Reserved, reachHeaderProblem("Authorization", "Bearer x"))
        assertEquals(ReachHeaderProblem.Reserved, reachHeaderProblem("Sec-WebSocket-Key", "x"))
        assertEquals(ReachHeaderProblem.Reserved, reachHeaderProblem("CF-Access-Client-Id", "x"))
        assertEquals(ReachHeaderProblem.BadValue, reachHeaderProblem("X-Api-Key", "a\r\nHost: evil"))
        assertEquals(ReachHeaderProblem.Duplicate, reachHeaderProblem("x-api-key", "b", listOf(ReachHeader("X-Api-Key", "a"))))
    }
}
