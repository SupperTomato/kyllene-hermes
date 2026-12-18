package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.rpc.FakeTransport
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val URL = "https://a.example"
private val GW = GatewayUrl.parse(URL).value
private const val PLUGIN_PATH = "/api/plugins/hermes-mobile-app-connector/"

/**
 * The device queue against an in-process fake of the official connector's HTTP API (`openapi.yaml`, `device/bridge.py`):
 * registration per agent with grants and scope, claims under a lease, answers under the lease, the token only in its
 * header, one path at a time with herald-push.
 */
class ConnectorBridgeTest {

    /** The connector's routes, as `dashboard/device_api.py` serves them, with its queue kept in memory. */
    private class FakeConnector(var installed: Boolean = true, val profiles: List<String> = listOf("default", "work")) {
        class Request(
            val id: String,
            val profile: String,
            val operation: String,
            val arguments: JsonObject,
            var status: String = "pending",
            var lease: String? = null,
            var result: JsonObject? = null,
        )

        /** Every PUT: (profile, device id, body). */
        val registrations = mutableListOf<Triple<String, String, JsonObject>>()
        val tokens = mutableMapOf<Pair<String, String>, String>()
        val requests = mutableListOf<Request>()
        val urls = mutableListOf<String>()
        val completions = mutableListOf<Pair<String, JsonObject>>()
        var setups = 0
        var leases = 0

        fun queue(id: String, profile: String, operation: String, arguments: JsonObject = JsonObject(emptyMap())) {
            requests += Request(id, profile, operation, arguments)
        }

        /** The request's lease lapses: the next claim hands it out again with a new one, as a 35 s lapse does. */
        fun lapse(id: String) {
            requests.first { it.id == id }.status = "lapsed"
        }

        private fun lease(): String = (++leases).toString().padStart(32, '0')

        private fun grants(profile: String, device: String): List<String> =
            registrations.lastOrNull { it.first == profile && it.second == device }?.third?.get("grants")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

        suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData? {
            val path = request.url.encodedPath
            if (!path.startsWith(PLUGIN_PATH)) return null
            urls += request.url.toString()
            if (!installed) return respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, JSON)
            val route = path.removePrefix(PLUGIN_PATH).split('/')
            val profile = request.url.parameters["profile"] ?: "default"
            val token = request.headers["X-Hermes-Mobile-Device-Token"]
            return when {
                route == listOf("setup") -> {
                    setups++
                    json("""{"protocol_version":2,"plugin_version":"2.0.3","state":"ready","profiles":${JsonArray(profiles.map(::JsonPrimitive))}}""")
                }
                route.size == 2 && route[0] == "devices" && request.method == HttpMethod.Put -> {
                    val body = HermesJson.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    registrations += Triple(profile, route[1], body)
                    tokens[profile to route[1]] = body["token"]!!.jsonPrimitive.content
                    // Grants withdrawn cancel what was queued for them.
                    val granted = grants(profile, route[1])
                    requests.filter { it.profile == profile && it.status == "pending" && OPS[it.operation] !in granted }.forEach { it.status = "cancelled" }
                    json("""{"status":"registered"}""")
                }
                route.size == 3 && route[2] == "pending" -> {
                    if (token == null || token.length < 32) return respond("""{"detail":"Device pairing token required"}""", HttpStatusCode.Unauthorized, JSON)
                    if (tokens[profile to route[1]] != token) return respond("""{"detail":"Device is not paired"}""", HttpStatusCode.Forbidden, JSON)
                    val granted = grants(profile, route[1])
                    val claimed = requests.filter { it.profile == profile && (it.status == "pending" || it.status == "lapsed") && OPS[it.operation] in granted }.take(4)
                    claimed.forEach {
                        it.status = "running"
                        it.lease = lease()
                    }
                    json(buildJsonObject {
                        put("requests", JsonArray(claimed.map { r ->
                            buildJsonObject {
                                put("id", r.id)
                                put("profile", profile)
                                put("device_id", route[1])
                                put("operation", r.operation)
                                put("arguments", r.arguments)
                                put("status", "running")
                                put("created_at", 1.8e9)
                                put("expires_at", 1.8e9 + 300)
                                put("result", JsonPrimitive(null as String?))
                                put("lease", r.lease)
                            }
                        }))
                    }.toString())
                }
                route.size == 4 && route[2] == "results" -> {
                    if (tokens[profile to route[1]] != token) return respond("""{"detail":"Device is not paired"}""", HttpStatusCode.Forbidden, JSON)
                    val body = HermesJson.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    val r = requests.firstOrNull { it.id == route[3] }
                    val lease = body["lease"]!!.jsonPrimitive.content
                    if (r == null || r.status != "running" || r.lease != lease) {
                        return respond("""{"detail":"Request expired, was revoked, or belongs to another execution"}""", HttpStatusCode.Conflict, JSON)
                    }
                    val result = body["result"]!!.jsonObject
                    r.status = result["status"]!!.jsonPrimitive.content
                    r.result = result
                    completions += r.id to body
                    json("""{"id":"${r.id}","profile":"$profile","device_id":"${route[1]}","operation":"${r.operation}","arguments":{},"status":"${r.status}","created_at":0,"expires_at":0,"result":$result}""")
                }
                else -> respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, JSON)
            }
        }

        private fun MockRequestHandleScope.json(body: String) = respond(body, HttpStatusCode.OK, JSON)

        companion object {
            val JSON = headersOf(HttpHeaders.ContentType, "application/json")
            val OPS = PhoneAccessOps.OPERATIONS
        }
    }

    /** The phone side: records what ran, answers from [answers], or waits for [gate]. */
    private class Runner : ConnectorRunner {
        val runs = mutableListOf<Pair<String, String>>()
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun run(operation: String, arguments: JsonObject, access: PhoneAgentAccess): JsonElement {
            runs += operation to access.profile
            gate?.await()
            return buildJsonObject { put("ok", operation) }
        }
    }

    private class Setup(
        val bridge: ConnectorBridge,
        val connection: GatewayConnection,
        val settings: SettingsStore,
        val access: PhoneAccessStore,
        val log: PhoneActivityLog,
        val connector: FakeConnector,
        val runner: Runner,
    )

    private var hasHeraldPush = false

    private suspend fun TestScope.setup(
        connector: FakeConnector = FakeConnector(),
        on: Boolean = true,
        tools: List<PhoneTool> = listOf(PhoneTool.Location, PhoneTool.Calendar, PhoneTool.Health),
        agents: List<PhoneAgentAccess> = listOf(PhoneAgentAccess("default", grants = setOf(PhoneAccessOps.LOCATION_READ))),
    ): Setup {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    with(connector) { answer(request) }
                        ?: respond("""{"ticket":"T","ttl_seconds":30}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
            },
        )
        val client = createHttpClient(engine, cookies)
        val transport = FakeTransport()
        val connection = GatewayConnection(AuthApi(client, cookies), { _, _ -> transport }, backgroundScope)
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.filterNotNull().first()
        settings.update { it.copy(phoneTools = true, phoneToolsOn = tools.map { t -> t.id }, phoneConnector = on) }
        val store = InMemoryKeyValueStore()
        val access = PhoneAccessStore(store, backgroundScope)
        access.loaded.first { it }
        agents.forEach { access.set(GW, it) }
        val log = PhoneActivityLog(InMemoryKeyValueStore(), backgroundScope) { currentTime }
        val runner = Runner()
        val bridge = ConnectorBridge(
            ConnectorApi(client), heraldPush = { hasHeraldPush }, store, access, connection, settings, runner, backgroundScope,
            deviceName = { "Flip" }, log = log, now = { 1_800_000_000_000L + currentTime }, pollMs = 1_000,
        )
        bridge.start()
        connection.start(GatewayUrl.parse(URL))
        transport.push(FakeTransport.READY)
        connection.state.first { it is ConnectionState.Connected }
        return Setup(bridge, connection, settings, access, log, connector, runner)
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(60_000) { while (!condition()) delay(10) }

    @Test
    fun registersOnlyAgentsGivenAccessAndAnswersTheirRequests() = runTest {
        val s = setup()
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        // The coding bot (work) was given nothing: it never sees this phone.
        val reg = s.connector.registrations.single()
        assertEquals("default", reg.first)
        assertEquals(listOf("location.read"), reg.third["grants"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("Flip", reg.third["name"]!!.jsonPrimitive.content)
        val token = reg.third["token"]!!.jsonPrimitive.content
        assertTrue(token.length in 32..128 && token.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(setOf("default"), s.bridge.status.value.registered)

        s.connector.queue("r1", "default", "location.current")
        until { s.connector.completions.isNotEmpty() }
        val (id, body) = s.connector.completions.single()
        assertEquals("r1", id)
        assertEquals("succeeded", body["result"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        assertEquals("location.current", body["result"]!!.jsonObject["data"]!!.jsonObject["ok"]!!.jsonPrimitive.content)
        assertTrue(body["result"]!!.jsonObject["observed_at"]!!.jsonPrimitive.content.endsWith("Z"))
        assertEquals(listOf("location.current" to "default"), s.runner.runs)
        // The token travels only in its header, never in an address.
        assertTrue(s.connector.urls.none { token in it })
        until { s.log.value.value.isNotEmpty() }
        val entry = s.log.value.value.first()
        assertEquals(PhoneActivity.Outcome.Done, entry.outcome)
        assertEquals(PhoneActivity.Path.Connector, entry.path)
        assertEquals("default", entry.profile)
    }

    @Test
    fun aRequestOutsideTheAgentsAccessIsAnsweredUnavailableWithoutRunning() = runTest {
        val s = setup(agents = listOf(PhoneAgentAccess("default", grants = setOf(PhoneAccessOps.LOCATION_READ, PhoneAccessOps.CALENDAR_READ),
            calendars = listOf(ConnectorCalendar("1", "Personal")))))
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        // Queued for a calendar not shared with it (the gateway checked an older scope, say).
        s.connector.queue("r2", "default", "calendar.events", buildJsonObject {
            put("start", "2026-12-17T00:00:00Z")
            put("end", "2026-12-18T00:00:00Z")
            put("calendar_ids", JsonArray(listOf(JsonPrimitive("2"))))
        })
        until { s.connector.completions.isNotEmpty() }
        val result = s.connector.completions.single().second["result"]!!.jsonObject
        assertEquals("unavailable", result["status"]!!.jsonPrimitive.content)
        assertTrue(s.runner.runs.isEmpty())
        until { s.log.value.value.isNotEmpty() }
        assertEquals(PhoneActivity.Outcome.Refused, s.log.value.value.first().outcome)
    }

    @Test
    fun aToolSwitchedOffTakesItsGrantOffTheRegistration() = runTest {
        val s = setup(tools = listOf(PhoneTool.Calendar), agents = listOf(PhoneAgentAccess("default",
            grants = setOf(PhoneAccessOps.LOCATION_READ, PhoneAccessOps.CALENDAR_READ), calendars = listOf(ConnectorCalendar("1", "Personal")))))
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        assertEquals(listOf("calendar.read"), s.connector.registrations.last().third["grants"]!!.jsonArray.map { it.jsonPrimitive.content })
        // Narrowed on the phone: registered again at once, and the connector cancels what no longer fits.
        s.connector.queue("r3", "default", "calendar.events")
        s.access.set(GW, PhoneAgentAccess("default", grants = setOf(PhoneAccessOps.LOCATION_READ)))
        until { s.connector.registrations.last().third["grants"]!!.jsonArray.isEmpty() }
        assertEquals("cancelled", s.connector.requests.single().status)
    }

    @Test
    fun aLateAnswerGoesUnderTheRenewedLease() = runTest {
        val s = setup()
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        val gate = CompletableDeferred<Unit>()
        s.runner.gate = gate
        s.connector.queue("r4", "default", "location.current")
        until { s.runner.runs.isNotEmpty() }
        val first = s.connector.requests.single().lease
        // The user takes longer than 35 s to answer the phone's question: the lease lapses and the next poll renews it.
        s.connector.lapse("r4")
        until { s.connector.requests.single().lease != first }
        gate.complete(Unit)
        until { s.connector.completions.isNotEmpty() }
        assertEquals(s.connector.requests.single().lease, s.connector.completions.single().second["lease"]!!.jsonPrimitive.content)
        // Claimed twice, run once.
        assertEquals(1, s.runner.runs.size)
    }

    @Test
    fun heraldPushOnTheGatewayWinsAndTheConnectorRegistrationIsWithdrawn() = runTest {
        val s = setup()
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        hasHeraldPush = true
        s.bridge.refresh()
        until { s.bridge.status.value.state == ConnectorStatus.State.HeraldPush }
        val last = s.connector.registrations.last()
        assertEquals("default", last.first)
        assertTrue(last.third["grants"]!!.jsonArray.isEmpty())
    }

    @Test
    fun offUntilTurnedOnAndNothingIsAskedOfTheGateway() = runTest {
        val s = setup(on = false)
        delay(5_000)
        assertEquals(ConnectorStatus.State.Off, s.bridge.status.value.state)
        assertEquals(0, s.connector.setups)
        assertTrue(s.connector.registrations.isEmpty())
        s.settings.update { it.copy(phoneConnector = true) }
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        // Off again: the gateway stops offering the tools.
        s.settings.update { it.copy(phoneConnector = false) }
        until { s.bridge.status.value.state == ConnectorStatus.State.Off }
        assertTrue(s.connector.registrations.last().third["grants"]!!.jsonArray.isEmpty())
    }

    @Test
    fun aGatewayWithoutTheConnectorSaysSo() = runTest {
        val s = setup(connector = FakeConnector(installed = false))
        until { s.bridge.status.value.state == ConnectorStatus.State.NotInstalled }
        assertTrue(s.connector.registrations.isEmpty())
    }

    @Test
    fun theSamePhoneKeepsItsIdentityPerGateway() = runTest {
        val s = setup()
        until { s.bridge.status.value.state == ConnectorStatus.State.On }
        val first = s.connector.registrations.single()
        s.access.set(GW, PhoneAgentAccess("work", grants = setOf(PhoneAccessOps.LOCATION_READ)))
        until { s.connector.registrations.any { it.first == "work" } }
        val work = s.connector.registrations.last { it.first == "work" }
        assertEquals(first.second, work.second)
        assertEquals(first.third["token"], work.third["token"])
        assertNull(s.connector.registrations.firstOrNull { it.third["grants"]!!.jsonArray.isEmpty() })
        assertFalse(s.connector.registrations.any { it.first == "other" })
    }
}
