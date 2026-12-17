package dev.hermeskotlin.core.phone

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.push.PushGateway
import dev.hermeskotlin.core.push.PushKeys
import dev.hermeskotlin.core.push.PushRegistration
import dev.hermeskotlin.core.rpc.FakeTransport
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone's context rides each turn's `phone here`, only while its switch is on, and its place only when allowed. */
class PhoneContextBridgeTest {

    private class Keys : PushKeys {
        override val deviceId = "0b6f2c1e-1111-4222-8333-944445555666"
        override fun registration(name: String) = PushRegistration(deviceId, name, "https://ntfy.sh", "hp-a", "hp-b", "E", "S")
        override fun pinned(gatewayUrl: String): PushGateway? = null
        override fun accepts(keys: PushGateway) = true
        override fun pin(gatewayUrl: String, keys: PushGateway) = Unit
        override fun retire(gatewayUrl: String) = Unit
        override fun retired(gatewayUrl: String) = emptySet<String>()
        override fun forgetRetired(gatewayUrl: String, deviceId: String) = Unit
        override fun pinnedGatewayUrl(): String? = null
    }

    /** The gateway's plugin, as far as `phone tools`, `phone here` and `phone pending` go. */
    private class Plugin {
        val heres = mutableListOf<JsonObject>()
        val reports = mutableListOf<List<String>>()

        fun serve(scope: CoroutineScope, transport: FakeTransport) = scope.launch {
            var answered = 0
            transport.sent.collect { sent ->
                while (answered < sent.size) {
                    val request = sent[answered++]
                    val id = request["id"] ?: continue
                    val params = request["params"] as? JsonObject ?: JsonObject(emptyMap())
                    val reply = when ((request["method"] as JsonPrimitive).content) {
                        "profiles.list" -> """{"profiles":[]}"""
                        "command.dispatch" -> wrap(command(params["arg"]!!.jsonPrimitive.content))
                        else -> "{}"
                    }
                    transport.push("""{"jsonrpc":"2.0","id":$id,"result":$reply}""")
                }
            }
        }

        private fun wrap(output: JsonObject): String = buildJsonObject {
            put("type", "plugin")
            put("output", output.toString())
        }.toString()

        private fun command(arg: String): JsonObject {
            val words = arg.split(" ", limit = 3)
            if (words[0] == "info") return buildJsonObject {
                put("ok", true)
                put("version", PushApi.PLUGIN_VERSION)
            }
            val body = HermesJson.parseToJsonElement(words[2]).jsonObject
            return when (words[1]) {
                "tools" -> {
                    val tools = (body["tools"] as JsonArray).map { it.jsonPrimitive.content }
                    reports += tools
                    buildJsonObject {
                        put("ok", true)
                        put("tools", JsonArray(tools.map(::JsonPrimitive)))
                    }
                }
                "here" -> {
                    heres += body
                    buildJsonObject { put("ok", true) }
                }
                "pending" -> buildJsonObject {
                    put("ok", true)
                    put("requests", JsonArray(emptyList()))
                    put("now", 1_800_000_000L)
                }
                "list" -> buildJsonObject {
                    put("ok", true)
                    put("phones", JsonArray(emptyList()))
                }
                else -> buildJsonObject { put("ok", false) }
            }
        }
    }

    private class Reader : PhoneContextSource {
        val asked = mutableListOf<Boolean>()

        override suspend fun snapshot(withLocation: Boolean): PhoneContextSnapshot {
            asked += withLocation
            return PhoneContextSnapshot(
                zone = "Europe/Berlin", utcOffsetMinutes = 60, device = "Test Phone", language = "en-GB",
                batteryPercent = 64, charging = false, network = "wifi",
                location = if (withLocation) PhoneContextSnapshot.Place(52.520008, 13.404954, 12, 3) else null,
            )
        }
    }

    private class Setup(val connection: GatewayConnection, val settings: SettingsStore)

    private suspend fun TestScope.setup(settings: AppSettings, reader: PhoneContextSource?, transport: FakeTransport): Setup {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { respond("""{"ticket":"T","ttl_seconds":30}""", headers = headersOf(HttpHeaders.ContentType, "application/json")) }
            },
        )
        val connection = GatewayConnection(AuthApi(createHttpClient(engine, cookies), cookies), { _, _ -> transport }, backgroundScope)
        val store = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        store.settings.filterNotNull().first()
        store.update { settings }
        val gateways = GatewayRepository(InMemoryKeyValueStore()).apply { save(SavedGateway(URL)) }
        val runner = object : PhoneToolRunner {
            override suspend fun run(tool: PhoneTool, args: JsonObject, session: String): JsonElement = JsonPrimitive(tool.id)
        }
        PhoneToolsBridge(
            PushApi(connection), Keys(), InMemoryKeyValueStore(), connection, gateways, store, runner, backgroundScope, { "Pixel" },
            phoneContext = reader,
        ).start()
        connection.start(GatewayUrl.parse(URL))
        transport.push(FakeTransport.READY)
        connection.state.first { it is ConnectionState.Connected }
        return Setup(connection, store)
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(60_000) { while (!condition()) delay(10) }

    private suspend fun Setup.turn(sid: String) {
        val client = (connection.state.value as ConnectionState.Connected).client
        client.request("prompt.submit", buildJsonObject { put("session_id", sid) })
    }

    @Test
    fun eachTurnCarriesThePhonesContextWithoutAPlaceUnlessAllowed() = runTest {
        val plugin = Plugin()
        val transport = FakeTransport()
        plugin.serve(backgroundScope, transport)
        val reader = Reader()
        val s = setup(AppSettings(phoneTools = true, phoneToolsOn = listOf(PhoneTool.Battery.id), phoneContext = true), reader, transport)
        until { plugin.reports.isNotEmpty() }
        s.turn("s1")
        until { plugin.heres.size == 1 }
        val context = plugin.heres.single()["context"]!!.jsonObject
        assertEquals("s1", plugin.heres.single()["sid"]!!.jsonPrimitive.content)
        assertEquals("Europe/Berlin", context["zone"]!!.jsonPrimitive.content)
        assertEquals(60, context["utc_offset_minutes"]!!.jsonPrimitive.int)
        assertEquals(64, context["battery_percent"]!!.jsonPrimitive.int)
        assertNull(context["location"])

        // With the place allowed, rounded to about 100 m and no finer than that.
        s.settings.update { it.copy(phoneContextLocation = true) }
        s.turn("s1")
        until { plugin.heres.size == 2 }
        val place = plugin.heres.last()["context"]!!.jsonObject["location"]!!.jsonObject
        assertEquals(52.52, place["latitude"]!!.jsonPrimitive.double)
        assertEquals(13.405, place["longitude"]!!.jsonPrimitive.double)
        assertEquals(100, place["accuracy_m"]!!.jsonPrimitive.int)
        assertEquals(listOf(false, true), reader.asked)
    }

    @Test
    fun withItsSwitchOffTurnsAreToldWithoutContext() = runTest {
        val plugin = Plugin()
        val transport = FakeTransport()
        plugin.serve(backgroundScope, transport)
        val reader = Reader()
        val s = setup(AppSettings(phoneTools = true, phoneToolsOn = listOf(PhoneTool.Battery.id)), reader, transport)
        until { plugin.reports.isNotEmpty() }
        s.turn("s1")
        until { plugin.heres.size == 1 }
        assertNull(plugin.heres.single()["context"])
        assertTrue(reader.asked.isEmpty())
    }

    @Test
    fun theContextAloneIsReasonEnoughToTellTheGatewayAboutTurns() = runTest {
        // No tool on, but the context is: the phone still reports (with no tools) and tells each turn.
        val plugin = Plugin()
        val transport = FakeTransport()
        plugin.serve(backgroundScope, transport)
        val s = setup(AppSettings(phoneTools = true, phoneContext = true), Reader(), transport)
        until { plugin.reports.isNotEmpty() }
        assertEquals(listOf(emptyList<String>()), plugin.reports.distinct())
        s.turn("s9")
        until { plugin.heres.size == 1 }
        assertEquals("s9", plugin.heres.single()["sid"]!!.jsonPrimitive.content)
    }

    @Test
    fun thePhoneToolsSwitchOffSendsNoContext() {
        assertFalse(AppSettings(phoneTools = false, phoneContext = true).sendsPhoneContext)
        assertTrue(AppSettings(phoneTools = true, phoneContext = true).sendsPhoneContext)
        assertFalse(AppSettings(phoneTools = true).sendsPhoneContext)
    }

    private companion object {
        const val URL = "https://a.example"
    }
}
