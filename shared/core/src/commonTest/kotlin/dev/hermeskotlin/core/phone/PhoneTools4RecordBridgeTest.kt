package dev.hermeskotlin.core.phone

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.push.PluginUpdate
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.push.PushGateway
import dev.hermeskotlin.core.push.PushKeys
import dev.hermeskotlin.core.push.PushMessage
import dev.hermeskotlin.core.push.PushRegistration
import dev.hermeskotlin.core.rpc.FakeTransport
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phone.access.PhoneActivityLog
import dev.hermeskotlin.wearlink.WatchScope
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val URL = "https://a.example"

/** The gateway's clock in these tests, epoch seconds: nowhere near the test's own (virtual) time. */
private const val GATEWAY_NOW = 1_800_000_000L

/**
 * Round 4, phonetools4 [R4-1-13]: every call through the bridge lands in the record, with what was asked and who held
 * a refused one back. The fake plugin and runner are PhoneToolsBridgeTest's.
 */
class PhoneTools4RecordBridgeTest {

    /** A push identity, registered with [pinnedTo] when set. */
    private class Keys(var pinnedTo: String? = null) : PushKeys {
        override val deviceId = "0b6f2c1e-1111-4222-8333-944445555666"
        override fun registration(name: String) = PushRegistration(deviceId, name, "https://ntfy.sh", "hp-a", "hp-b", "E", "S")
        override fun pinned(gatewayUrl: String): PushGateway? = null
        override fun accepts(keys: PushGateway) = true
        override fun pin(gatewayUrl: String, keys: PushGateway) = Unit
        override fun retire(gatewayUrl: String) = Unit
        override fun retired(gatewayUrl: String) = emptySet<String>()
        override fun forgetRetired(gatewayUrl: String, deviceId: String) = Unit
        override fun pinnedGatewayUrl(): String? = pinnedTo
    }

    /** What the gateway's herald-push plugin answers, with its phone tool calls kept in memory. */
    private class Plugin(var installed: Boolean = true, var version: String = PushApi.PLUGIN_VERSION) {
        var botVersion: String? = null
        var botInstallFails = false

        /** What every install or switch-on answers with instead, when set: the gateway's own copy and each bot's. */
        var installError: String? = null
        val reports = mutableListOf<List<String>>()
        val reportBodies = mutableListOf<JsonObject>()
        val keys = mutableSetOf<String>()
        val ids = mutableSetOf<String>()
        val waiting = mutableListOf<JsonObject>()
        val answers = mutableMapOf<String, JsonObject>()
        val answerAttempts = mutableListOf<JsonObject>()
        var pendingReads = 0
        var refusePendingReads = 0
        var delayNextPendingReply = 0L
        var refuseAnswers = 0
        var disconnectOnAnswer = false
        val installs = mutableListOf<JsonObject>()
        val heres = mutableListOf<String>()

        /** The phones it knows, in order: others the test adds, and each phone that reports. */
        val phones = mutableListOf<String>()

        /** How many `phone tools` reports to fail before taking one. */
        var failReports = 0

        /** The gateway's clock, epoch seconds, told with `pending`; null as a plugin before 0.3.3, which doesn't say it. */
        var now: Long? = GATEWAY_NOW

        fun call(id: String, tool: String, args: JsonObject = JsonObject(emptyMap()), expires: Long = GATEWAY_NOW + 120, profile: String? = null) {
            waiting += buildJsonObject {
                put("id", id)
                put("tool", tool)
                put("args", args)
                put("session", "chat-1")
                put("expires", expires)
                profile?.let { put("profile", it) }
            }
        }

        fun serve(scope: CoroutineScope, transport: FakeTransport) = scope.launch {
            var answered = 0
            transport.sent.collect { sent ->
                while (answered < sent.size) {
                    val request = sent[answered++]
                    val id = request["id"] ?: continue
                    val params = request["params"] as? JsonObject ?: JsonObject(emptyMap())
                    val reply = when ((request["method"] as JsonPrimitive).content) {
                        "profiles.list" -> if (botVersion == null) """{"profiles":[]}""" else """{"profiles":[{"name":"assistant"}]}"""
                        "plugins.manage" -> {
                            val error = installError
                            if (error != null && params["action"]?.jsonPrimitive?.content != "list") {
                                "ERROR:$error"
                            } else if (params["profile"] != null) {
                                if (params["action"]?.jsonPrimitive?.content == "list") {
                                    """{"plugins":[{"name":"herald-push","version":"$botVersion","source":"git","status":"enabled"}]}"""
                                } else if (botInstallFails) {
                                    "ERROR:install refused"
                                } else {
                                    botVersion = PushApi.PLUGIN_VERSION
                                    """{"ok":true}"""
                                }
                            } else {
                                installs += params
                                installed = true
                                version = PushApi.PLUGIN_VERSION
                                """{"ok":true}"""
                            }
                        }
                        "command.dispatch" -> {
                            val arg = params["arg"]!!.jsonPrimitive.content
                            if (disconnectOnAnswer && arg.startsWith("phone answer ")) {
                                disconnectOnAnswer = false
                                answerAttempts += HermesJson.parseToJsonElement(arg.removePrefix("phone answer ")).jsonObject
                                transport.serverClose(null)
                                continue
                            }
                            val output = if (!installed) null else command(arg)
                            if (arg.startsWith("phone pending ") && delayNextPendingReply > 0) {
                                val wait = delayNextPendingReply
                                delayNextPendingReply = 0
                                delay(wait)
                            }
                            output
                        }
                        else -> "{}"
                    }
                    transport.push(
                        if (reply?.startsWith("ERROR:") == true) {
                            """{"jsonrpc":"2.0","id":$id,"error":{"code":5026,"message":${JsonPrimitive(reply.removePrefix("ERROR:"))}}}"""
                        } else if (reply == null) {
                            """{"jsonrpc":"2.0","id":$id,"error":{"code":4018,"message":"not a command"}}"""
                        } else {
                            """{"jsonrpc":"2.0","id":$id,"result":$reply}"""
                        },
                    )
                }
            }
        }

        private fun command(arg: String): String {
            val words = arg.split(" ", limit = 3)
            val output: JsonObject = when {
                words[0] == "info" -> buildJsonObject {
                    put("ok", true)
                    put("version", version)
                }
                words[0] == "phone" -> {
                    val body = HermesJson.parseToJsonElement(words[2]).jsonObject
                    keys += body["key"]!!.jsonPrimitive.content
                    val me = body["device_id"]!!.jsonPrimitive.content
                    ids += me
                    val listing = {
                        buildJsonObject {
                            put("ok", true)
                            put(
                                "phones",
                                JsonArray(
                                    phones.map { id ->
                                        buildJsonObject {
                                            put("id", id)
                                            put("name", if (id == me) "Pixel" else "Phone $id")
                                            put("me", id == me)
                                        }
                                    },
                                ),
                            )
                        }
                    }
                    when (words[1]) {
                        "tools" -> if (failReports > 0) {
                            failReports--
                            buildJsonObject {
                                put("ok", false)
                                put("error", "busy")
                            }
                        } else {
                            val tools = body["tools"]!!.jsonArray.map { it.jsonPrimitive.content }
                            reports += tools
                            reportBodies += body
                            if (me !in phones) phones += me
                            buildJsonObject {
                                put("ok", true)
                                put("tools", JsonArray(tools.map(::JsonPrimitive)))
                            }
                        }
                        "here" -> {
                            heres += body["sid"]!!.jsonPrimitive.content
                            buildJsonObject { put("ok", true) }
                        }
                        "list" -> listing()
                        "order" -> {
                            val first = body["ids"]!!.jsonArray.map { it.jsonPrimitive.content }
                            val rest = phones - first.toSet()
                            phones.clear()
                            phones += first + rest
                            listing()
                        }
                        "remove" -> {
                            phones -= body["id"]!!.jsonPrimitive.content
                            listing()
                        }
                        "pending" -> buildJsonObject {
                            pendingReads++
                            if (refusePendingReads > 0) {
                                refusePendingReads--
                                put("ok", false)
                            } else {
                                put("ok", true)
                                put("requests", JsonArray(waiting.filter { it["id"]!!.jsonPrimitive.content !in answers }))
                                now?.let { put("now", it) }
                            }
                        }
                        else -> {
                            answerAttempts += body
                            if (refuseAnswers > 0) {
                                refuseAnswers--
                                buildJsonObject { put("ok", false) }
                            } else {
                                answers[body["id"]!!.jsonPrimitive.content] = body
                                buildJsonObject { put("ok", true) }
                            }
                        }
                    }
                }
                else -> buildJsonObject { put("ok", false) }
            }
            return HermesJson.encodeToString(JsonObject.serializer(), buildJsonObject {
                put("type", "plugin")
                put("output", output.toString())
            })
        }
    }

    /** Answers each tool with its own name, except what [block] holds until cancelled. */
    private class Runner(val block: Set<PhoneTool> = emptySet()) : PhoneToolRunner {
        val cancelled = CompletableDeferred<PhoneTool>()
        val runs = mutableListOf<PhoneTool>()
        val origins = mutableMapOf<PhoneTool, JsonRpcClient?>()

        override suspend fun run(tool: PhoneTool, args: JsonObject, session: String, origin: JsonRpcClient?): JsonElement {
            origins[tool] = origin
            return run(tool, args, session)
        }

        override suspend fun run(tool: PhoneTool, args: JsonObject, session: String): JsonElement {
            runs += tool
            if (tool in block) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(tool)
                }
            }
            if (args["fail"] != null) throw PhoneToolException("Battery is unknown.")
            return buildJsonObject {
                put("tool", tool.id)
                args["value"]?.let { put("value", it) }
            }
        }
    }

    private class Setup(val bridge: PhoneToolsBridge, val connection: GatewayConnection, val settings: SettingsStore, val store: KeyValueStore, val api: PushApi, val log: PhoneActivityLog)

    private val transports = ArrayDeque<FakeTransport>()

    private suspend fun TestScope.setup(
        runner: PhoneToolRunner,
        on: List<PhoneTool> = emptyList(),
        all: Boolean = on.isNotEmpty(),
        keys: PushKeys = Keys(),
        pushAnywhere: Boolean = false,
        store: KeyValueStore = InMemoryKeyValueStore(),
        desktopScreensOnly: Boolean = false,
        now: () -> Long = { currentTime },
    ): Setup {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        // On the test's scheduler: on a thread of its own, a slow ticket lets virtual time run past a call's deadline.
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { respond("""{"ticket":"T","ttl_seconds":30}""", headers = headersOf(HttpHeaders.ContentType, "application/json")) }
            },
        )
        val connection = GatewayConnection(AuthApi(createHttpClient(engine, cookies), cookies), { _, _ -> transports.removeFirst() }, backgroundScope)
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.filterNotNull().first()
        settings.update { it.copy(phoneTools = all, phoneToolsOn = on.map { t -> t.id }, pushAnywhere = pushAnywhere) }
        val gateways = GatewayRepository(InMemoryKeyValueStore()).apply { save(SavedGateway(URL)) }
        val api = PushApi(connection)
        val log = PhoneActivityLog(InMemoryKeyValueStore(), backgroundScope) { 1_800_000_000_000L }
        log.loaded.first { it }
        val bridge = PhoneToolsBridge(
            api, keys, store, connection, gateways, settings, runner, backgroundScope, { "Pixel" }, now,
            desktopScreensOnly = desktopScreensOnly,
            log = log,
        )
        bridge.start()
        return Setup(bridge, connection, settings, store, api, log)
    }

    private suspend fun TestScope.connect(s: Setup, plugin: Plugin, url: String = URL): FakeTransport {
        val transport = FakeTransport()
        transports += transport
        plugin.serve(backgroundScope, transport)
        s.connection.start(GatewayUrl.parse(url))
        transport.push(FakeTransport.READY)
        s.connection.state.first { it is ConnectionState.Connected }
        return transport
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(60_000) { while (!condition()) delay(10) }

    private fun Plugin.error(id: String) = answers[id]?.get("error")?.jsonPrimitive?.contentOrNull

    @Test
    fun aCallThatRanIsRecordedWithWhatWasAsked() = runTest {
        val s = setup(Runner(), on = listOf(PhoneTool.Battery))
        val plugin = Plugin()
        plugin.call("a".repeat(32), PhoneTool.Battery.id, buildJsonObject { put("value", 5); put("text", "never kept") }, profile = "default")
        connect(s, plugin)
        until { plugin.answers.isNotEmpty() && s.log.value.value.isNotEmpty() }
        val entry = s.log.value.value.single()
        assertEquals(PhoneTool.Battery.id, entry.what)
        assertEquals(PhoneActivity.Outcome.Done, entry.outcome)
        assertEquals("text=… value=5", entry.asked)
        assertEquals("default", entry.profile)
        assertNull(entry.refusedBy)
    }

    @Test
    fun aCallForAToolSwitchedOffIsRecordedAsBlockedByASetting() = runTest {
        val s = setup(Runner(), on = listOf(PhoneTool.Battery))
        val plugin = Plugin()
        plugin.call("b".repeat(32), PhoneTool.Network.id)
        connect(s, plugin)
        until { plugin.answers.isNotEmpty() && s.log.value.value.isNotEmpty() }
        val entry = s.log.value.value.single()
        assertEquals(PhoneTool.Network.id, entry.what)
        assertEquals(PhoneActivity.Outcome.Refused, entry.outcome)
        assertEquals(PhoneActivity.RefusedBy.Setting, entry.refusedBy)
        assertEquals(PhoneToolsBridge.SWITCHED_OFF, entry.reason)
    }

    @Test
    fun aToolNoOneWroteRecordingForIsRecordedToo() = runTest {
        // A tool this version lacks, and one whose run fails: both pass the same place, with nothing of their own.
        val s = setup(Runner(), on = listOf(PhoneTool.Battery))
        val plugin = Plugin()
        plugin.call("c".repeat(32), "phone_teleport", buildJsonObject { put("to", "the moon") })
        plugin.call("d".repeat(32), PhoneTool.Battery.id, buildJsonObject { put("fail", true) })
        connect(s, plugin)
        until { plugin.answers.size == 2 && s.log.value.value.size == 2 }
        val byWhat = s.log.value.value.associateBy { it.what }
        assertEquals(PhoneActivity.Outcome.Failed, byWhat.getValue("phone_teleport").outcome)
        assertEquals("to=the moon", byWhat.getValue("phone_teleport").asked)
        assertEquals("Battery is unknown.", byWhat.getValue(PhoneTool.Battery.id).reason)
    }

    @Test
    fun aCallStoppedBecauseItsToolWasTurnedOffIsRecorded() = runTest {
        val runner = Runner(block = setOf(PhoneTool.Battery))
        val s = setup(runner, on = listOf(PhoneTool.Battery, PhoneTool.Network))
        val plugin = Plugin()
        plugin.call("e".repeat(32), PhoneTool.Battery.id)
        connect(s, plugin)
        until { runner.runs.isNotEmpty() }
        s.settings.update { it.copy(phoneToolsOn = listOf(PhoneTool.Network.id)) }
        until { plugin.answers.isNotEmpty() && s.log.value.value.isNotEmpty() }
        val entry = s.log.value.value.single()
        assertEquals(PhoneTool.Battery.id, entry.what)
        assertEquals(PhoneActivity.RefusedBy.Setting, entry.refusedBy)
    }
}
