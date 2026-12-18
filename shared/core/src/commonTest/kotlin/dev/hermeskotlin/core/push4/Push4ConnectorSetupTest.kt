package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Push4ConnectorSetupTest {

    private val gateway = GatewayUrl.parse("https://hermes.fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val ourKey = "A".repeat(43)
    private val theirId = "f".repeat(64)

    /** A fake connector: [paired] is each profile's install id, changed by POST and DELETE as the plugin would. */
    private class Fake(val paired: MutableMap<String, String?>, val operator: Set<String> = emptySet()) {
        val calls = mutableListOf<String>()
    }

    private fun setup(fake: Fake, store: Push4ConnectorStore = Push4ConnectorStore(InMemoryKeyValueStore())): Pair<Push4ConnectorSetup, Push4ConnectorStore> {
        val engine = MockEngine { request ->
            val profile = request.url.parameters["profile"] ?: "default"
            fake.calls += "${request.method.value} $profile"
            assertTrue(request.url.encodedPath.endsWith("/api/plugins/hermes-mobile-app-connector/pair"))
            when (request.method) {
                HttpMethod.Get -> {
                    val id = fake.paired[profile]
                    val source = if (profile in fake.operator) "config" else "plugin"
                    respond("""{"paired":${id != null},"install_id":${id?.let { "\"$it\"" } ?: "null"},"relay_url":null,"source":"$source","notifications_ready":${id != null}}""", HttpStatusCode.OK, json)
                }
                HttpMethod.Post -> {
                    val body = HermesJson.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    val key = body["install_key"]!!.jsonPrimitive.content
                    val id = push4InstallId(key)
                    val current = fake.paired[profile]
                    if (current != null && current != id) {
                        respond("""{"detail":"This install is already paired with another install key."}""", HttpStatusCode.Conflict, json)
                    } else {
                        fake.paired[profile] = id
                        respond("""{"install_key":"$key","install_id":"$id","preview_key":"${"B".repeat(43)}=","relay_url":"${body["relay_url"]!!.jsonPrimitive.content}","source":"plugin","notifications_ready":true}""", HttpStatusCode.OK, json)
                    }
                }
                else -> {
                    fake.paired[profile] = null
                    respond("""{"paired":false,"install_id":null,"relay_url":null,"source":null,"notifications_ready":false}""", HttpStatusCode.OK, json)
                }
            }
        }
        val client = createHttpClient(engine, PersistentCookiesStorage(InMemoryKeyValueStore()))
        return Push4ConnectorSetup(Push4ConnectorPairApi(client), store) { ourKey } to store
    }

    @Test
    fun aProfilePairedWithAnotherAppIsLeftAloneUntilTheUserSaysReplace() = runTest {
        val fake = Fake(mutableMapOf("default" to null, "work" to theirId))
        val (setup, store) = setup(fake)
        val before = setup.state(gateway, listOf("default", "work"))
        assertEquals(listOf("work"), before.taken.map { it.profile })
        assertFalse(before.paired)

        val first = setup.pair(gateway, listOf("default", "work"), "http://127.0.0.1:8789")
        assertEquals(listOf("default"), first.paired)
        assertEquals(listOf("work"), first.skipped)
        assertEquals(theirId, fake.paired["work"])
        assertTrue(fake.calls.none { it == "DELETE work" })
        val keys = store.get(gateway.value)
        assertNotNull(keys)
        assertEquals(ourKey, keys.installKey)
        assertEquals("B".repeat(43) + "=", keys.previewKey)
        assertEquals(gateway.value to keys, store.byInstallId(push4InstallId(ourKey)))

        val second = setup.pair(gateway, listOf("default", "work"), "http://127.0.0.1:8789", replace = setOf("work"))
        assertEquals(listOf("default", "work"), second.paired)
        assertTrue("DELETE work" in fake.calls)
        assertTrue(setup.state(gateway, listOf("default", "work")).profiles.all { it.ours })
    }

    @Test
    fun theOperatorsPairingIsNeverReplacedAndABadRelayIsRefusedBeforeAnyCall() = runTest {
        val fake = Fake(mutableMapOf("default" to theirId), operator = setOf("default"))
        val (setup, _) = setup(fake)
        val outcome = setup.pair(gateway, listOf("default"), "https://relay.fixture.example", replace = setOf("default"))
        assertEquals(Push4ConnectorSetup.OPERATOR_SET, outcome.failed["default"])
        assertEquals(theirId, fake.paired["default"])
        val calls = fake.calls.size
        val refused = setup.pair(gateway, listOf("default"), "http://relay.fixture.example")
        assertTrue(refused.failed.isNotEmpty())
        assertEquals(calls, fake.calls.size)
    }

    @Test
    fun unpairingRemovesOnlyThisPhonesPairingsAndForgetsTheKeys() = runTest {
        val fake = Fake(mutableMapOf("default" to null, "work" to theirId))
        val (setup, store) = setup(fake)
        setup.pair(gateway, listOf("default", "work"), "http://127.0.0.1:8789")
        val outcome = setup.unpair(gateway, listOf("default", "work"))
        assertEquals(listOf("default"), outcome.paired)
        assertNull(fake.paired["default"])
        assertEquals(theirId, fake.paired["work"])
        assertNull(store.get(gateway.value))
        assertNull(store.byInstallId(push4InstallId(ourKey)))
    }

    @Test
    fun relayUrlsFollowTheConnectorsRule() {
        assertNull(push4RelayUrlProblem("http://127.0.0.1:8789"))
        assertNull(push4RelayUrlProblem("http://localhost:8789/"))
        assertNull(push4RelayUrlProblem("https://relay.fixture.example/luna"))
        assertNotNull(push4RelayUrlProblem("http://relay.fixture.example"))
        assertNotNull(push4RelayUrlProblem("https://user:pass@relay.fixture.example"))
        assertNotNull(push4RelayUrlProblem("https://relay.fixture.example/?token=x"))
        assertNotNull(push4RelayUrlProblem("https://relay.fixture.example:0"))
        assertNotNull(push4RelayUrlProblem(""))
        assertTrue(push4NewInstallKey().matches(Regex("^[A-Za-z0-9_-]{43}$")))
        assertTrue(push4RelayCommand("a".repeat(64), "https://ntfy.fixture.example/hp-x").contains("--install-id " + "a".repeat(64)))
    }

    @Test
    fun theProfileListAllowsEveryProfileUntilOneIsSwitchedOff() {
        val none = Push4Settings()
        assertTrue(none.allows("https://g", "work"))
        val off = none.withProfile("https://g", "work", allowed = false)
        assertFalse(off.allows("https://g", "work"))
        assertTrue(off.allows("https://other", "work"))
        assertTrue(off.allows("https://g", null))
        assertEquals(Push4Settings(), off.withProfile("https://g", "work", allowed = true))
    }
}
