package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ToolActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToolResultCardsTest {
    @Test
    fun uiPartsBecomeCards() {
        assertIs<ToolResultCard.Data>(ToolResultCards.parse("weather_tool", """{"ok":true,"ui":{"type":"stats","stats":[{"label":"Temp","value":"12°"}]}}"""))
        val table = assertIs<ToolResultCard.Table>(ToolResultCards.parse("x", """{"ui":{"type":"table","columns":["a","b"],"rows":[[1,2],{"a":"3","b":"4"}]}}"""))
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4")), table.rows)
        assertEquals(listOf("Yes", "No"), assertIs<ToolResultCard.Options>(ToolResultCards.parse("x", """{"ui":{"type":"options","options":["Yes",{"label":"No"}]}}""")).options)
        assertIs<ToolResultCard.Link>(ToolResultCards.parse("x", """{"ui":{"type":"link","url":"https://example.com"}}"""))
        assertNull(ToolResultCards.parse("x", """{"ui":{"type":"link","url":"javascript:alert(1)"}}"""))
    }

    @Test
    fun mcpResultsFromTheGatewayAndRawShapes() {
        val wrapped = assertIs<ToolResultCard.Mcp>(ToolResultCards.parse("mcp_home_get_state", """{"result":"Lights on","structuredContent":{"entity":{"id":"light.desk","state":"on"},"tags":["a","b"]}}"""))
        assertEquals(listOf("Lights on"), wrapped.texts)
        assertTrue(("entity.state" to "on") in wrapped.facts)
        assertTrue(("tags" to "a, b") in wrapped.facts)
        val raw = assertIs<ToolResultCard.Mcp>(ToolResultCards.parse("anything", """{"content":[{"type":"text","text":"hi"},{"type":"image","data":"aGk=","mimeType":"image/png"},{"type":"resource","resource":{"uri":"file:///a","text":"body"}}],"isError":false}"""))
        assertEquals(1, raw.images.size)
        assertEquals("file:///a", raw.resources.single().uri)
        assertNull(ToolResultCards.parse("terminal", """{"output":"x","exit_code":0}"""))
        assertNull(ToolResultCards.parse("mcp_x", "plain text"))
    }

    @Test
    fun deepAndLongOutputsAreSafe() {
        assertNull(ToolResultCards.parse("mcp_x", "{" + "\"a\":{".repeat(5_000)))
        val deep = "{\"structuredContent\":" + "{\"a\":".repeat(3_000) + "1" + "}".repeat(3_000) + "}"
        ToolResultCards.parse("mcp_x", deep)
        ToolResultCards.parse("mcp_x", "{\"result\":\"" + "a".repeat(50_000) + "\"}")
    }
}
