package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A group chat made on the phone with bots on different gateways. */
class CrossRoomTest {

    private val mac = SavedGateway("https://mac.fixture.example", name = "Mac")
    private val box = SavedGateway("https://box.fixture.example", name = "Box")
    private val scribe = CrossRoomMember(mac.url, "Mac", "scribe", "Scribe")
    private val ops = CrossRoomMember(box.url, "Box", "ops", "Ops")

    /** A gateway whose profiles answer each prompt with "<profile> says hi" (or PASS for [passing]). */
    private class Gateway(val gw: SavedGateway, val passing: Set<String> = emptySet()) {
        val submitted = mutableListOf<Pair<String, String>>()
        val created = mutableListOf<String>()
        private val history = mutableMapOf<String, MutableList<JsonObject>>()

        fun answer(method: String, params: JsonObject): JsonElement {
            fun p(k: String) = params[k]?.jsonPrimitive?.content
            return when (method) {
                "session.create" -> {
                    val profile = p("profile")!!
                    created += profile
                    buildJsonObject { put("session_id", "rt-$profile"); put("stored_session_id", "st-$profile") }
                }
                "session.resume" -> {
                    val profile = p("profile")!!
                    if (params.containsKey("omit_messages")) buildJsonObject { put("session_id", "rt-$profile") }
                    else buildJsonObject { put("messages", JsonArray(history[profile].orEmpty())) }
                }
                "prompt.submit" -> {
                    val profile = p("session_id")!!.removePrefix("rt-")
                    submitted += profile to p("text")!!
                    val rows = history.getOrPut(profile) { mutableListOf() }
                    rows += buildJsonObject { put("role", "user"); put("content", p("text")) }
                    rows += buildJsonObject { put("role", "assistant"); put("content", if (profile in passing) "(pass)" else "$profile says hi") }
                    buildJsonObject { put("ok", true) }
                }
                else -> buildJsonObject {}
            }
        }
    }

    @Test
    fun eachMessageGoesToTheMembersOnlyAndTheRepliesAreMerged() = runTest {
        var clock = 1_000L
        val gateways = mapOf(mac.url to Gateway(mac), box.url to Gateway(box, passing = setOf("ops")))
        val links = FakeLinks { gw -> FakeLink(gw) { m, p -> gateways.getValue(gw.url).answer(m, p) } }
        val store = CrossRoomStore(InMemoryKeyValueStore()) { clock++ }
        val sender = CrossRoomSender(links, store, gatewayFor = { url -> listOf(mac, box).firstOrNull { it.url == url } }, now = { clock++ }, wait = {})

        assertNull(store.create("Solo", listOf(scribe)), "a room needs two bots")
        val room = store.create("", listOf(scribe, ops, scribe))!!
        assertEquals(listOf(scribe.key, ops.key), room.members.map { it.key })
        assertEquals("Scribe, Ops", room.name)

        sender.send(room.id, "  Plan the trip  ")
        val after = store.room(room.id)!!
        // Your message, then Scribe's reply labelled with its gateway; Ops passed, so it says nothing.
        assertEquals(listOf("You" to null, "Scribe" to "Mac"), after.entries.map { it.name to it.gatewayLabel })
        assertEquals("scribe says hi", after.entries.last().text)
        assertEquals(listOf("scribe"), gateways.getValue(mac.url).submitted.map { it.first })
        assertEquals(listOf("ops"), gateways.getValue(box.url).submitted.map { it.first })
        assertTrue(gateways.getValue(mac.url).submitted.single().second.endsWith("You: Plan the trip"))
        assertEquals(mapOf(scribe.key to "st-scribe", ops.key to "st-ops"), after.sessions)
        assertTrue(links.opened.values.all { it.closed }, "no link is kept once the message is answered")

        // The next message goes to the same chats, and Ops is told what Scribe said.
        sender.send(room.id, "Any thoughts, Ops?")
        assertEquals(listOf("scribe"), gateways.getValue(mac.url).created)
        assertEquals(listOf("ops"), gateways.getValue(box.url).created)
        val toOps = gateways.getValue(box.url).submitted.last().second
        assertTrue("Scribe (Mac): scribe says hi" in toOps, toOps)
        // No gateway outside the room was reached.
        assertEquals(setOf(mac.url, box.url), links.opened.keys)
    }

    @Test
    fun aMemberOutOfReachSaysSoAndTheOthersAnswer() = runTest {
        var clock = 1_000L
        val gateways = mapOf(mac.url to Gateway(mac))
        val links = FakeLinks { gw -> FakeLink(gw) { m, p -> gateways.getValue(gw.url).answer(m, p) } }
        val store = CrossRoomStore(InMemoryKeyValueStore()) { clock++ }
        // Box was signed out of since the room was made.
        val sender = CrossRoomSender(links, store, gatewayFor = { url -> mac.takeIf { it.url == url } }, now = { clock++ }, wait = {})
        val room = store.create("Trip", listOf(scribe, ops))!!
        sender.send(room.id, "Hello")
        val entries = store.room(room.id)!!.entries
        assertEquals(3, entries.size)
        assertTrue(entries.single { it.memberKey == ops.key }.failed)
        assertEquals("scribe says hi", entries.single { it.memberKey == scribe.key }.text)
        assertTrue(box.url !in links.opened)
    }

    @Test
    fun aMemberIsToldOnlyWhatItHasntSeen() {
        val room = CrossRoom(
            "r", "Trip", listOf(scribe, ops),
            entries = listOf(
                CrossRoomEntry("1", true, name = "You", text = "first", at = 1),
                CrossRoomEntry("2", false, scribe.key, "Scribe", "Mac", "old idea", 2),
                CrossRoomEntry("3", false, ops.key, "Ops", "Box", "ops idea", 3),
                CrossRoomEntry("4", true, name = "You", text = "second", at = 4),
            ),
        )
        val prompt = crossRoomPrompt(room, scribe)
        assertTrue("Ops (Box)" in prompt)
        assertTrue("old idea" !in prompt && "first" !in prompt, prompt)
        assertTrue(prompt.endsWith("You: second"), prompt)
    }
}
