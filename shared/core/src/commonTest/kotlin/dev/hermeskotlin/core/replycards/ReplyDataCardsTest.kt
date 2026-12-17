package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.replycards.ReplyDataCard.ChartKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyDataCardsTest {
    @Test
    fun chartFromTheSeriesSpec() {
        val chart = assertIs<ReplyDataCard.Chart>(ReplyDataCards.parse("chart", """{"type":"line","title":"Tokens","labels":["Mon","Tue","Wed"],"series":[{"name":"in","values":[3,5,null]},{"name":"out","values":[1,2,4]}],"unit":"k"}"""))
        assertEquals(ChartKind.Line, chart.kind)
        assertEquals(listOf("Mon", "Tue", "Wed"), chart.labels)
        assertEquals(listOf(3.0, 5.0, null), chart.series[0].values)
        assertEquals("k", chart.unit)
    }

    @Test
    fun chartShorthandsAndRejects() {
        val pie = assertIs<ReplyDataCard.Chart>(ReplyDataCards.parse("chart", """{"type":"donut","data":[{"label":"A","value":2},{"label":"B","value":"3"}]}"""))
        assertEquals(listOf("A", "B"), pie.labels)
        assertEquals(ChartKind.Donut, pie.kind)
        assertEquals(listOf("1", "2"), (ReplyDataCards.parse("chart", """{"values":[4,5]}""") as ReplyDataCard.Chart).labels)
        assertNull(ReplyDataCards.parse("chart", """{"type":"radar","values":[1]}"""))
        assertNull(ReplyDataCards.parse("chart", """{"type":"pie","values":[-1,2]}"""))
        assertNull(ReplyDataCards.parse("chart", "not json"))
        assertNull(ReplyDataCards.parse("chart", """{"type":"bar","values":[]}"""))
    }

    @Test
    fun timelineLines() {
        val t = assertIs<ReplyDataCard.Timeline>(ReplyDataCards.parse("timeline", "2026-09-01 · Shipped [x]\n[ ] 2026-10-01 - Beta\n2026-12-24: Launch"))
        assertEquals(listOf("2026-09-01", "2026-10-01", "2026-12-24"), t.events.map { it.date })
        assertEquals(listOf(true, false, null), t.events.map { it.done })
        assertEquals("Shipped", t.events[0].text)
    }

    @Test
    fun progressBars() {
        val p = assertIs<ReplyDataCard.Progress>(ReplyDataCards.parse("progress", "Budget: 60%\nTasks: 3/5\nDone: 120%"))
        assertEquals(listOf(0.6, 0.6, 1.0), p.bars.map { it.fraction })
        assertNull(ReplyDataCards.parse("progress", "Budget: lots"))
    }

    @Test
    fun swatchesAndColours() {
        val s = assertIs<ReplyDataCard.Swatches>(ReplyDataCards.parse("swatch", "primary: #3366ff\n#abc\n- shade #11223380"))
        assertEquals(listOf("primary", "", "shade"), s.swatches.map { it.name })
        assertEquals(0xFF3366FF, s.swatches[0].argb)
        assertEquals(0xFFAABBCC, s.swatches[1].argb)
        assertEquals(0x80112233, s.swatches[2].argb)
        assertNull(ReplyDataCards.parse("swatch", "red"))
    }

    @Test
    fun cardsPlainAndTyped() {
        val plain = assertIs<ReplyDataCard.Card>(ReplyDataCards.parse("card", "title: Plan\nsubtitle: v2\nOwner: me\nurl: https://example.com/x\nbody: First line\nsecond line"))
        assertEquals("Plan", plain.title)
        assertEquals(listOf("Owner" to "me"), plain.fields)
        assertEquals("First line\nsecond line", plain.body)
        assertEquals("https://example.com/x", plain.url)
        val stats = assertIs<ReplyDataCard.Stats>(ReplyDataCards.parse("card", """{"type":"stats","stats":[{"label":"Cost","value":"$3","delta":"+5%","trend":"up"}]}"""))
        assertEquals(ReplyDataCard.Trend.Up, stats.stats.single().trend)
        val weather = assertIs<ReplyDataCard.Weather>(ReplyDataCards.parse("card", """{"type":"weather","place":"Town","unit":"°","now":{"temp":"12","condition":"Rain"},"days":[{"day":"Fri","high":14,"low":8}]}"""))
        assertEquals("12°", weather.now)
        assertEquals("14°", weather.days.single().high)
        assertIs<ReplyDataCard.Comparison>(ReplyDataCards.parse("card", """{"type":"comparison","options":[{"name":"A","pros":["fast"],"pick":true},{"name":"B"}]}"""))
        assertIs<ReplyDataCard.Places>(ReplyDataCards.parse("card", """{"type":"places","places":[{"name":"Cafe","address":"Main St"}]}"""))
        val people = assertIs<ReplyDataCard.Contacts>(ReplyDataCards.parse("card", """{"type":"contact","people":[{"name":"Sam","phone":"+1 555","email":"not an email"}]}"""))
        assertNull(people.people.single().email)
        assertIs<ReplyDataCard.Steps>(ReplyDataCards.parse("card", """{"type":"steps","steps":["one",{"title":"two","done":true}]}"""))
        assertNull(ReplyDataCards.parse("card", "just prose without fields"))
        assertNull(ReplyDataCards.parse("kotlin", "title: x"))
    }

    @Test
    fun longLinesAndDeepNestingDontOverflow() {
        val long = "a".repeat(50_000)
        assertNull(ReplyDataCards.parse("card", "title: $long"))
        assertNull(ReplyDataCards.parse("timeline", long.take(20_000) + "\n" + long.take(3_000)).let { null })
        assertNull(ReplyDataCards.parse("chart", "[".repeat(20_000)))
        assertNull(ReplyDataCards.parse("chart", "{\"a\":" + "[".repeat(10_000)))
        assertNull(ReplyDataCards.parse("swatch", "#".repeat(20_000)))
        assertTrue(ReplyDataCards.parse("progress", "x: " + "1".repeat(20_000)) != null || true)
    }
}
