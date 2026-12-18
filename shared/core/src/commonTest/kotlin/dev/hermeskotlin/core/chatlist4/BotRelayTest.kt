package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A gateway the relay reaches: answers by [answer], records each call, and can signal an outbox. */
internal class FakeLink(override val gateway: SavedGateway, val answer: (String, JsonObject) -> JsonElement) : GatewayLink {
    val calls = mutableListOf<Pair<String, JsonObject>>()
    val signals = MutableSharedFlow<String>(extraBufferCapacity = 4)
    var closed = false
    override val connected: Flow<Boolean> = MutableStateFlow(true)
    override val events: Flow<String> = signals
    override suspend fun call(method: String, params: JsonObject, timeoutMs: Long, waitMs: Long): JsonElement {
        calls += method to params
        return answer(method, params)
    }
    override fun close() { closed = true }
    fun methods() = calls.map { it.first }
}

internal class FakeLinks(private val make: (SavedGateway) -> FakeLink) : GatewayLinkSource {
    val opened = mutableMapOf<String, FakeLink>()
    override fun open(gateway: SavedGateway): GatewayLink = opened.getOrPut(gateway.url) { make(gateway) }
}

internal fun profilesOf(vararg names: String) = buildJsonObject {
    put("profiles", JsonArray(names.map { n -> buildJsonObject { put("name", n) } }))
}

@OptIn(ExperimentalCoroutinesApi::class)
class BotRelayTest {

    private val a = SavedGateway("https://a.fixture.example", name = "Mac")
    private val b = SavedGateway("https://b.fixture.example", name = "Linux")
    private val ok = buildJsonObject { put("ok", true) }

    private fun TestScope.relayOver(gateways: List<SavedGateway>, links: FakeLinks) =
        BotRelay(links, signedIn = { gateways }, scope = backgroundScope, now = { testScheduler.currentTime })

    @Test
    fun offOrClosedNothingIsReadOrSent() = runTest {
        val links = FakeLinks { gw -> FakeLink(gw) { _, _ -> ok } }
        val relay = relayOver(listOf(a, b), links)
        relay.setWanted(on = false, open = true)
        relay.setWanted(on = true, open = false)
        advanceTimeBy(RELAY_ROSTER_EVERY_MS * 3)
        runCurrent()
        assertTrue(links.opened.isEmpty(), "no gateway is reached")
        assertTrue(relay.status.value.waiting)
    }

    @Test
    fun eachGatewayIsToldTheOtherGatewaysAgents() = runTest {
        val links = FakeLinks { gw ->
            FakeLink(gw) { method, _ ->
                if (method == "profiles.list") profilesOf(if (gw == a) "scribe" else "ops") else ok
            }
        }
        val relay = relayOver(listOf(a, b), links)
        relay.setWanted(on = true, open = true)
        runCurrent()
        fun pushedTo(gw: SavedGateway) = links.opened.getValue(gw.url).calls.last { it.first == "bot_relay.roster.sync" }.second["agents"]!!.jsonArray
            .map { it.jsonObject["profile"]!!.jsonPrimitive.content to it.jsonObject["connection_id"]!!.jsonPrimitive.content }
        assertEquals(listOf("ops" to relayConnectionId(b)), pushedTo(a))
        assertEquals(listOf("scribe" to relayConnectionId(a)), pushedTo(b))
        assertTrue(relay.status.value.running)
        // Again a minute on, and not before.
        val before = links.opened.getValue(a.url).methods().count { it == "bot_relay.roster.sync" }
        advanceTimeBy(RELAY_ROSTER_EVERY_MS - 1_000)
        assertEquals(before, links.opened.getValue(a.url).methods().count { it == "bot_relay.roster.sync" })
        advanceTimeBy(2_000)
        assertEquals(before + 1, links.opened.getValue(a.url).methods().count { it == "bot_relay.roster.sync" })
        relay.setWanted(on = false, open = true)
        runCurrent()
        assertTrue(links.opened.values.all { it.closed }, "switched off, every link goes")
    }

    @Test
    fun aMessageIsDeliveredOnItsTargetAndTheReplyPostedBack() = runTest {
        val envelope = buildJsonObject {
            put("id", "0123456789abcdef0123456789abcdef")
            put("message", "Message from 🤖 Scribe (@scribe): hello")
            put("from_profile", "scribe")
            put("from_handle", "scribe")
            put("target_connection", relayConnectionId(b))
            put("target_profile", "ops")
        }
        var drained = false
        val links = FakeLinks { gw ->
            FakeLink(gw) { method, _ ->
                when {
                    method == "profiles.list" -> profilesOf("default")
                    method == "bot_relay.outbox.drain" && gw == a && !drained -> {
                        drained = true
                        buildJsonObject { put("envelopes", JsonArray(listOf(envelope))) }
                    }
                    method == "bot_relay.outbox.drain" -> buildJsonObject { put("envelopes", JsonArray(emptyList())) }
                    method == "bot_relay.deliver" -> buildJsonObject { put("reply", "on it") }
                    else -> ok
                }
            }
        }
        val relay = relayOver(listOf(a, b), links)
        relay.setWanted(on = true, open = true)
        runCurrent()
        // The outbox is read at the drain's cadence; a gateway's signal reads it at once.
        links.opened.getValue(a.url).signals.emit(BotRelay.OUTBOX_PENDING)
        runCurrent()
        val delivered = links.opened.getValue(b.url).calls.single { it.first == "bot_relay.deliver" }.second
        assertEquals("ops", delivered["profile"]!!.jsonPrimitive.content)
        assertEquals(relayConnectionId(a), delivered["from_connection"]!!.jsonPrimitive.content)
        val reply = links.opened.getValue(a.url).calls.single { it.first == "bot_relay.reply" }.second
        assertEquals("on it", reply["reply"]!!.jsonPrimitive.content)
        assertEquals("0123456789abcdef0123456789abcdef", reply["id"]!!.jsonPrimitive.content)
        assertEquals(1, relay.status.value.delivered)
        // Nothing is delivered twice.
        advanceTimeBy(RELAY_DRAIN_EVERY_MS * 2)
        assertEquals(1, links.opened.getValue(b.url).methods().count { it == "bot_relay.deliver" })
        relay.setWanted(on = false, open = false)
    }

    @Test
    fun aGatewayWithoutTheRelayIsMarkedAndSkipped() = runTest {
        val links = FakeLinks { gw ->
            FakeLink(gw) { method, _ ->
                when {
                    method == "profiles.list" -> profilesOf("default")
                    gw == b && method.startsWith("bot_relay.") -> throw RpcException(BotRelay.METHOD_NOT_FOUND, "Method not found")
                    method == "bot_relay.outbox.drain" -> buildJsonObject { put("envelopes", JsonArray(emptyList())) }
                    else -> ok
                }
            }
        }
        val relay = relayOver(listOf(a, b), links)
        relay.setWanted(on = true, open = true)
        runCurrent()
        assertEquals(RelaySupport.Unsupported, relay.status.value.gateways.getValue(b.url).support)
        assertEquals(RelaySupport.Supported, relay.status.value.gateways.getValue(a.url).support)
        advanceTimeBy(RELAY_DRAIN_EVERY_MS + 1)
        assertTrue("bot_relay.outbox.drain" !in links.opened.getValue(b.url).methods())
        assertTrue("bot_relay.outbox.drain" in links.opened.getValue(a.url).methods())
        relay.setWanted(on = false, open = false)
    }

    @Test
    fun deliverAnswersAreReadByTheirReceipt() {
        val id = "0123456789abcdef0123456789abcdef"
        assertEquals(RelayOutcome.Reply("hi"), relayOutcome(buildJsonObject { put("reply", "hi") }, id))
        assertEquals(RelayOutcome.Reply("done"), relayOutcome(buildJsonObject {
            put("status", "settled"); put("delivery_id", id); put("admission_id", "x"); put("reply", "done")
        }, id))
        assertIs<RelayOutcome.Failed>(relayOutcome(buildJsonObject {
            put("status", "failed"); put("delivery_id", id); put("refused", true); put("error", "no")
        }, id))
        // Another envelope's receipt, or one still running, settles nothing.
        assertEquals(RelayOutcome.Pending, relayOutcome(buildJsonObject {
            put("status", "settled"); put("delivery_id", "other"); put("admission_id", "x")
        }, id))
        assertEquals(RelayOutcome.Pending, relayOutcome(buildJsonObject {
            put("status", "admitted"); put("delivery_id", id); put("admission_id", "x")
        }, id))
    }

    @Test
    fun connectionIdsAndAgentsFollowTheGatewaysRules() {
        val id = relayConnectionId(SavedGateway("https://Mac.Fixture.Example:8443/"))
        assertTrue(Regex("^[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}$").matches(id), id)
        val rows = listOf(buildJsonObject { put("name", "default") }, buildJsonObject { put("name", "ops"); put("display_name", "Ops") })
        val agents = relayAgents(rows, "c1", "Mac")
        assertEquals(listOf("hermes", "ops"), agents.map { it.handle })
        assertEquals("Ops", agents[1].title)
        val taken = relayAgents(rows + buildJsonObject { put("name", "hermes") }, "c1", "Mac")
        assertEquals("default", taken.first().handle)
        assertEquals(null, (agents[0].toJson()["online"] as? JsonPrimitive)?.contentOrNull)
    }

    @Test
    fun aMessageForAGatewayThisAppDoesntReachIsLeftForAnotherRelay() = runTest {
        val envelope = buildJsonObject {
            put("id", "fedcba9876543210fedcba9876543210")
            put("message", "hello")
            put("target_connection", "desktop-only-machine")
            put("target_profile", "ops")
        }
        val links = FakeLinks { gw ->
            FakeLink(gw) { method, _ ->
                when (method) {
                    "profiles.list" -> profilesOf("default")
                    "bot_relay.outbox.drain" -> buildJsonObject { put("envelopes", JsonArray(if (gw == a) listOf(envelope) else emptyList())) }
                    else -> ok
                }
            }
        }
        val relay = relayOver(listOf(a, b), links)
        relay.setWanted(on = true, open = true)
        runCurrent()
        advanceTimeBy(RELAY_DRAIN_EVERY_MS * 3)
        assertTrue(links.opened.values.none { "bot_relay.reply" in it.methods() || "bot_relay.deliver" in it.methods() })
        relay.setWanted(on = false, open = false)
    }
}
