package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.tools3.PhoneActionTile.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneActionTilesTest {

    @Test
    fun validMarkersBecomeTilesAndLeaveTheText() {
        val found = PhoneActionTiles.find("Tea time.\n⟦kyllene:do|timer|10m|Tea⟧\nEnjoy ⟦keryx:do|url|https://example.com/a⟧")
        assertEquals("Tea time.\n\nEnjoy", found.text)
        assertEquals(listOf(Kind.Timer, Kind.Url), found.tiles.map { it.kind })
        assertEquals(listOf("10m", "Tea"), found.tiles[0].args)
    }

    @Test
    fun invalidMarkersStayLiteralAndCodeBlocksAreLeftAlone() {
        val bad = "Wake ⟦kyllene:do|alarm|25:99⟧ and ⟦kyllene:do|launch|rockets⟧"
        val found = PhoneActionTiles.find(bad)
        assertEquals(bad, found.text)
        assertTrue(found.tiles.isEmpty())
        val code = "```\n⟦kyllene:do|torch|on⟧\n```"
        assertEquals(code, PhoneActionTiles.find(code).text)
        assertTrue(PhoneActionTiles.find(code).tiles.isEmpty())
    }

    @Test
    fun atMostFourTilesAndTheRestStayAsText() {
        val text = (1..6).joinToString(" ") { "⟦kyllene:do|copy|n$it⟧" }
        val found = PhoneActionTiles.find(text)
        assertEquals(PhoneActionTiles.MAX, found.tiles.size)
        assertEquals("⟦kyllene:do|copy|n5⟧ ⟦kyllene:do|copy|n6⟧", found.text.trim())
    }

    @Test
    fun eachKindChecksItsArguments() {
        assertEquals(Kind.Dial, PhoneActionTile.parse("dial|+1 555 0100")?.kind)
        assertNull(PhoneActionTile.parse("dial|call me"))
        assertNull(PhoneActionTile.parse("url|javascript:alert(1)"))
        assertNull(PhoneActionTile.parse("email|not-an-address"))
        assertEquals(Kind.Email, PhoneActionTile.parse("email|a@example.com|Hi|Body")?.kind)
        assertNull(PhoneActionTile.parse("email|a@example.com|Hi|Body|extra"))
        assertNull(PhoneActionTile.parse("torch|dim"))
        assertNull(PhoneActionTile.parse("calendar|Dinner|tomorrow"))
        assertEquals(Kind.Calendar, PhoneActionTile.parse("calendar|Dinner|2026-12-20T19:00|2026-12-20T21:00|Home")?.kind)
        assertEquals(7 to 5, PhoneActionTile.clockOf("07:05"))
        assertNull(PhoneActionTile.clockOf("24:00"))
    }

    @Test
    fun timerLengthsReadEveryWayAgentsWriteThem() {
        assertEquals(90, PhoneActionTile.timerSeconds("90"))
        assertEquals(600, PhoneActionTile.timerSeconds("10m"))
        assertEquals(5_400, PhoneActionTile.timerSeconds("1h30m"))
        assertEquals(90, PhoneActionTile.timerSeconds("1:30"))
        assertNull(PhoneActionTile.timerSeconds("0"))
        assertNull(PhoneActionTile.timerSeconds("soon"))
        assertNull(PhoneActionTile.timerSeconds("25h"))
    }
}
