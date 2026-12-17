package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrafficReplyTest {

    private val sample = """
        {"schema":4,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],"days":7,
         "range":{"start":"2026-12-10","end":"2026-12-16","prev_start":"2026-12-03","prev_end":"2026-12-09"},
         "current":{"totals":{"calls":120,"errors":6,"retried":1,"canceled":2,"input":1000,"output":500,"cache_read":8000,
                              "cache_write":500,"reasoning":40,"tokens":10000,"cost":4.2,"cache_hit":0.84,"ttft_ms":950.5,"tps":61.0},
                    "series":[{"time":"2026-12-15","label":"Dec 15","calls":0,"tokens":0,"cost":0},
                              {"time":"2026-12-16","label":"Dec 16","calls":120,"tokens":10000,"cost":4.2}]},
         "previous":{"totals":{"calls":"80","errors":2,"tokens":6000,"cost":3.0,"cache_hit":null,"ttft_ms":1200},
                     "series":[]},
         "models":[{"id":"model-a","name":"Model A","calls":100,"errors":5,"cost":4.0,"tokens":9000,
                    "prev_calls":60,"prev_cost":2.5,"prev_tokens":5000,"extra":"ignored"},
                   {"id":"__other__","name":"2 more","calls":20,"errors":1,"cost":0.2,"tokens":1000,
                    "prev_calls":0,"prev_cost":0,"prev_tokens":0}],
         "providers":[{"id":"acme","name":"","calls":120}],
         "savings":{"net":1.5,"write_extra":0.1,"cost":4.2,"without_cache":5.7,"cache_read":8000,"priced_share":0.9,
                    "by_model":[{"model":"model-a","name":"Model A","saved":1.5,"cache_read":7900},
                                {"model":"model-b","name":"Model B","saved":0.001,"cache_read":100}]}}
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(sample).decodeMagpie<TrafficReply>()

    @Test
    fun decodesTheReply() {
        val r = reply()
        assertEquals(7, r.days)
        assertEquals("2026-12-03", r.range.prevStart)
        assertEquals(120, r.current.totals.calls)
        assertEquals(8000, r.current.totals.cacheRead)
        assertEquals(0.84, r.current.totals.cacheHit)
        assertEquals(80, r.previous.totals.calls)
        assertNull(r.previous.totals.cacheHit)
        assertEquals(2, r.current.series.size)
        assertEquals(60, r.models[0].prevCalls)
        assertTrue(r.models[1].isOther)
        assertEquals("acme", r.providers[0].label)
        assertEquals(0.9, r.savings?.pricedShare)
        assertTrue(r.comparable)
        assertEquals(listOf("Dec 16"), r.activeDays.map { it.label })
    }

    @Test
    fun toleratesAnEmptyReply() {
        val r = MagpieApi.parseReply("""{"errors":["usage: timed out"],"current":null}""").decodeMagpie<TrafficReply>()
        assertEquals(30, r.days)
        assertEquals(0, r.current.totals.calls)
        assertFalse(r.comparable)
        assertNull(r.savings)
        assertNull(r.current.totals.errorRate)
    }

    @Test
    fun metricsReadSharesAndDays() {
        val a = reply().models[0]
        assertEquals(100.0, TrafficMetric.Requests.now(a))
        assertEquals(5000.0, TrafficMetric.Tokens.before(a))
        assertEquals(2.5, TrafficMetric.Cost.before(a))
        assertEquals(4.2, TrafficMetric.Cost.of(reply().current.series[1]))
        assertEquals(0.05, reply().current.totals.errorRate)
    }

    @Test
    fun changesAndRunningTotals() {
        assertEquals(0.5, trafficChange(150.0, 100.0))
        assertNull(trafficChange(5.0, 0.0))
        assertNull(trafficChange(null, 3.0))
        assertEquals(listOf(1.0, 3.0, 6.0), trafficRunning(listOf(1.0, 2.0, 3.0)))
    }

    @Test
    fun savingsFoldTheTinyOnes() {
        val (big, rest) = reply().savings!!.split()
        assertEquals(listOf("model-a"), big.map { it.model })
        assertEquals(listOf("model-b"), rest.map { it.model })
    }

    @Test
    fun heatmapSummary() {
        // Traffic on Tuesday (1) 14:00 and 15:00 only.
        val cells = List(7) { d -> List(24) { h -> if (d == 1 && h in 14..15) listOf(h - 10.0, 100.0, 0.5, 0.0) else listOf(0.0, 0.0, 0.0, 0.0) } }
        val heat = TrafficHeatReply(days = 7, method = "rows", requests = 9, covered = 9, cells = cells)
        assertTrue(heat.complete)
        assertTrue(heat.fromRows)
        val grid = heat.grid(TrafficMetric.Requests)
        assertEquals(5.0, grid[1][15])
        val s = trafficHeatSummary(grid)
        assertEquals(1, s.peakDay)
        assertEquals(15, s.peakHour)
        assertEquals(5.0, s.peak)
        assertEquals(listOf(1), s.shownDays)
        assertEquals(22, s.quietHours)
        assertEquals(1, s.busiestDay)
    }

    @Test
    fun heatmapDecodesAndToleratesShortCells() {
        val heat = MagpieApi.parseReply("""{"days":30,"method":"hourly","cells":[[[1,2,0.5,0]]]}""").decodeMagpie<TrafficHeatReply>()
        assertFalse(heat.complete)
        assertEquals(1.0, heat.grid(TrafficMetric.Requests)[0][0])
        assertEquals(0.0, heat.grid(TrafficMetric.Requests)[6][23])
        val empty = trafficHeatSummary(heat.grid(TrafficMetric.Cost).map { row -> row.map { 0.0 } })
        assertNull(empty.peakDay)
        assertTrue(empty.shownDays.isEmpty())
        assertEquals(24, empty.quietHours)
    }

    @Test
    fun summaryStackLinesUpWithTheSeries() {
        val summary = MagpieApi.parseReply(
            """
            {"hermes":{"stack":{"model":{"keys":[{"id":"model-a","name":"Model A"},{"id":"__other__","name":"Other"}],
              "days":[{"model-a":[1,10,0.1]},{"model-a":[2,20,0.2],"__other__":[1,5,0.05]}]}}}}
            """.trimIndent(),
        ).decodeMagpie<TrafficSummary>()
        val stack = summary.hermes!!.stack!!.model!!
        assertEquals(listOf(listOf(0.0, 0.0), listOf(1.0, 0.0), listOf(2.0, 1.0)), stack.parts(TrafficMetric.Requests, 3))
        assertEquals(listOf(listOf(0.2, 0.05)), stack.parts(TrafficMetric.Cost, 1))
        assertNull(summary.hermes!!.stack!!.provider)
    }
}
