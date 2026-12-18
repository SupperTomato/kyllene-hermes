package dev.hermeskotlin.core.phonetools4

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.tools3.PhoneTools3
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentBoardTest {

    @Test
    fun theBoardIsAPhoneToolOfItsOwnThatDoesntAsk() {
        assertTrue(PhoneTool.Board in PhoneTools3.TOOLS)
        assertEquals(PhoneTools3.GRANT_PREFIX + "board", PhoneTools3.grantFor(PhoneTool.Board))
        assertFalse(PhoneTools3.confirms(PhoneTool.Board))
        assertFalse(PhoneTools3.alwaysAsks(PhoneTool.Board))
    }

    @Test
    fun linesArePlainTextWithoutLinksOrMarkup() {
        assertEquals("Pay the rent", AgentBoardText.plain("**Pay** the [rent](https://fixture.example/pay)"))
        assertEquals("Dentist at 16:00", AgentBoardText.plain("## Dentist <b>at</b> `16:00`"))
        assertEquals("• Milk", AgentBoardText.plain("- Milk"))
        assertEquals("• Eggs", AgentBoardText.plain("* *Eggs*"))
        assertEquals("a picture", AgentBoardText.plain("![a picture](https://fixture.example/x.png)"))
        assertEquals("two lines", AgentBoardText.plain("two\nlines\u202E\u0007"))
        val long = AgentBoardText.plain("x".repeat(300))
        assertEquals(AgentBoardText.MAX_LINE, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun theAgentsArgumentsBecomeARequest() {
        val set = AgentBoardText.parse(buildJsonObject {
            put("title", "Today")
            put("lines", JsonArray(listOf(JsonPrimitive("Gym 7:00"), JsonPrimitive("  "), JsonPrimitive("*Call mum*"))))
        })
        assertEquals(AgentBoardRequest.Set("Today", listOf("Gym 7:00", "Call mum")), set)
        assertEquals(AgentBoardRequest.Add("Buy bread"), AgentBoardText.parse(buildJsonObject { put("action", "add"); put("line", "Buy bread") }))
        assertEquals(AgentBoardRequest.Clear, AgentBoardText.parse(buildJsonObject { put("action", "clear") }))
        assertEquals(AgentBoardRequest.Get, AgentBoardText.parse(buildJsonObject { }))
        // One string with line breaks is lines too.
        assertEquals(AgentBoardRequest.Set("", listOf("a", "b")), AgentBoardText.parse(buildJsonObject { put("lines", "a\nb") }))
        assertFailsWith<PhoneToolException> {
            AgentBoardText.parse(buildJsonObject { put("lines", JsonArray(List(7) { JsonPrimitive("l$it") })) })
        }
        assertFailsWith<PhoneToolException> { AgentBoardText.parse(buildJsonObject { put("action", "set") }) }
        assertFailsWith<PhoneToolException> { AgentBoardText.parse(buildJsonObject { put("action", "shout") }) }
        assertFailsWith<PhoneToolException> { AgentBoardText.parse(buildJsonObject { put("action", "add") }) }
    }

    @Test
    fun theStoreKeepsTheBoardForTheWidget() = runTest {
        val store = InMemoryKeyValueStore()
        val board = AgentBoardStore(store, backgroundScope) { 1_800_000_000_000L }
        board.apply(AgentBoardRequest.Set("Today", listOf("one", "two", "three", "four", "five", "six")), "default")
        val added = board.apply(AgentBoardRequest.Add("seven"), null)
        // Full: the oldest line goes, the newest stays at the end.
        assertEquals(listOf("two", "three", "four", "five", "six", "seven"), added.lines)
        assertEquals("Today", added.title)
        assertEquals("default", added.profile)
        assertEquals(1_800_000_000_000L, added.updatedAtMillis)
        // A widget woken with Luna closed reads it from the store.
        withTimeout(10_000) { while (store.get("phonetools4.board.v1")?.contains("seven") != true) yield() }
        val again = AgentBoardStore(store, backgroundScope)
        assertEquals(added, again.board())
        assertTrue(board.apply(AgentBoardRequest.Clear, null).isEmpty)
    }

    @Test
    fun theAgentIsToldWhetherAWidgetShowsIt() {
        val json = AgentBoard("Today", listOf("Gym")).toJson(widgetPlaced = false)
        assertEquals("Today", json["title"]!!.jsonPrimitive.content)
        assertEquals(1, json["lines"]!!.jsonArray.size)
        assertTrue("hasn't placed" in json["note"]!!.jsonPrimitive.content)
        assertTrue("plain text" in AgentBoard("Today", listOf("Gym")).toJson(widgetPlaced = true)["note"]!!.jsonPrimitive.content)
    }
}
