package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RequestsReplyTest {

    private val sample = """
        {
          "schema": 1, "fetched_at": "2026-01-02T03:04:05+00:00", "errors": [], "total": 120,
          "rows": [
            {"t": "2026-01-02T10:00:00.123+00:00", "model": "model-a", "model_name": "Model A", "requested": "group/fast",
             "served": "model-a", "in": 100, "out": 50, "cache_read": 300, "cache_write": 100, "reasoning": 10, "effort": "high",
             "ms": 4200, "ttft_ms": 900, "masking_ms": 30, "status": 200, "cost": 0.012, "priced": true,
             "served_by": "acme", "access": "api", "agent": "Hermes", "key_name": "home", "endpoint": "chat", "route": "12345"},
            {"t": "2026-01-02T09:00:00+00:00", "model": "model-b", "status": "500", "ms": 31000, "ttft_ms": 0,
             "cost": null, "id": "req-x", "err_type": "server_error", "err": "boom, \"quoted\""},
            {"t": "2026-01-02T08:00:00+00:00", "model": "model-b", "status": 200, "canceled": true, "ms": 100, "cost": 0.5},
            {"t": "2026-01-02T07:00:00+00:00", "model": "=cmd", "status": 499, "ms": 2500, "cost": 0.0}
          ],
          "facets": {"models": [{"id": "model-a", "name": "Model A", "calls": 80}], "providers": [{"id": "acme", "name": "Acme", "calls": 120}]},
          "totals": {"calls": 120, "errors": 3, "retried": 2, "canceled": 1, "cost": 1.5, "cache_hit": 0.61},
          "dashboard_url": "http://dashboard.example"
        }
    """.trimIndent()

    private fun reply(): RequestsReply = MagpieApi.parseReply(sample).decodeMagpie()

    @Test
    fun decodesTheReply() {
        val reply = reply()
        assertEquals(120L, reply.total)
        assertEquals(4, reply.rows.size)
        assertEquals("Model A", reply.facets.models.single().name)
        assertEquals(0.61, reply.totals.cacheHit)
        val ok = reply.rows[0]
        assertEquals(500L, ok.prompt)
        assertEquals(0.6, ok.cachedShare)
        assertEquals("12345", ok.requestId)
        assertTrue(ok.ok)
        assertFalse(ok.failed)
        assertEquals("Model A", ok.displayModel)
    }

    @Test
    fun readsStatusAsNumberOrText() {
        val rows = reply().rows
        assertEquals(500, rows[1].statusCode)
        assertTrue(rows[1].failed)
        assertEquals("req-x", rows[1].requestId)
        assertNull(rows[1].cost)
        // Cancelled by the client: not a failure, whether flagged or as a 499.
        assertTrue(rows[2].isCanceled)
        assertFalse(rows[2].failed)
        assertTrue(rows[3].isCanceled)
        assertFalse(rows[3].failed)
    }

    @Test
    fun buildsTheServerQuery() {
        val query = RequestsFilter(days = 7, status = RequestsStatus.Failed, model = "model-a", q = " boom ").query(page = 2, limit = 25)
        assertEquals(
            mapOf("offset" to "50", "limit" to "25", "days" to "7", "status" to "failed", "model" to "model-a", "q" to "boom"),
            query,
        )
        // OK is checked on the page: the server is asked for all.
        assertEquals("all", RequestsFilter(status = RequestsStatus.Ok).query(0, 50)["status"])
        assertTrue(RequestsFilter().isDefault)
        assertFalse(RequestsFilter(minMs = 1).isDefault)
    }

    @Test
    fun filtersThePageItself() {
        val rows = reply().rows
        assertEquals(listOf(rows[0]), rows.filter(RequestsFilter(status = RequestsStatus.Ok)::passes))
        assertEquals(listOf(rows[1]), rows.filter(RequestsFilter(minMs = 30_000)::passes))
        assertEquals(listOf(rows[2]), rows.filter(RequestsFilter(minCost = 0.1)::passes))
        assertTrue(RequestsFilter(minCost = 0.1).pageSide)
        assertFalse(RequestsFilter(status = RequestsStatus.Failed).pageSide)
    }

    @Test
    fun sortsAPage() {
        val rows = reply().rows
        assertEquals(rows.reversed(), requestsSorted(rows, RequestsSort.Oldest))
        assertEquals(rows[1], requestsSorted(rows, RequestsSort.Duration).first())
        assertEquals(rows[2], requestsSorted(rows, RequestsSort.Cost).first())
        assertEquals(rows[1], requestsSorted(rows, RequestsSort.Cost).last())
    }

    @Test
    fun quantilesAndHistogram() {
        assertEquals(2.5, requestsQuantile(listOf(1.0, 2.0, 3.0, 4.0), 0.5))
        assertEquals(4.0, requestsQuantile(listOf(4.0, 1.0), 1.0))
        assertNull(requestsQuantile(emptyList(), 0.5))
        assertEquals(listOf(2, 0, 1, 1), requestsHistogram(listOf(0.0, 1.0, 6.0, 10.0), 4))
        assertEquals(listOf(3, 0), requestsHistogram(listOf(5.0, 5.0, 5.0), 2))
        assertTrue(requestsHistogram(emptyList(), 4).isEmpty())
    }

    @Test
    fun writesCsvSafely() {
        val csv = requestsCsv(reply().rows).lines()
        assertTrue(csv[0].startsWith("time,request_id,model,"))
        assertTrue(csv[1].contains(",0.012000,200,"))
        // Commas and quotes are quoted; a formula is defused.
        assertTrue(csv[2].endsWith("\"server_error: boom, \"\"quoted\"\"\""))
        assertTrue(csv[4].contains(",'=cmd,"))
        assertFalse(requestsCsv(reply().rows, withCost = false).lines()[0].contains("cost_usd"))
    }

    @Test
    fun decodesATrace() {
        val trace: RequestsTraceReply = MagpieApi.parseReply(
            """
            {"found": true, "dashboard_url": "http://dashboard.example", "trace": {
              "model": "group/fast", "served": "model-a", "group": "fast", "provider": "acme-2", "ms": 4200, "ttft_ms": 900, "masking_ms": 30,
              "masked": {"n": 5, "distinct": 3, "kinds": {"EMAIL": 2, "PERSON": 3}, "by": {"rule": 5}},
              "tries": [
                {"provider": "acme-1", "model": "model-a", "status": 429, "ms": 300, "start": "2026-01-02T10:00:00.000100+00:00", "fail": "rate", "error": "slow down"},
                {"provider": "acme-2", "model": "model-a", "status": 200, "ms": 3900, "ttft_ms": 600, "start": "2026-01-02T10:00:00.300+00:00"}
              ],
              "order": [
                {"rank": 1, "provider": "acme-1", "kind": "api", "plan": "pro", "name": "Acme one", "used": 97.5, "pace": 1.4},
                {"rank": 2, "provider": "acme-2", "kind": "api", "name": "Acme two", "used": 20, "pace": null}
              ]}}
            """.trimIndent(),
        ).decodeMagpie()
        assertTrue(trace.found)
        assertEquals(2, trace.trace.tries.size)
        assertFalse(trace.trace.tries[0].ok)
        assertTrue(trace.trace.tries[1].ok)
        assertEquals(1, trace.trace.winner)
        assertEquals(3L, trace.trace.masked.kinds["PERSON"])
        assertNull(trace.trace.order[1].pace)
        val missing: RequestsTraceReply = MagpieApi.parseReply("""{"found": false, "reason": "too old"}""").decodeMagpie()
        assertFalse(missing.found)
        assertEquals("too old", missing.reason)
    }

    @Test
    fun decodesAnExport() {
        val export: RequestsExportReply = MagpieApi.parseReply("""{"csv": "time\n", "rows": 0, "total": 0, "truncated": false, "days": 7}""").decodeMagpie()
        assertEquals("time\n", export.csv)
        val refused: RequestsExportReply = MagpieApi.parseReply("""{"errors": ["usage-export: choose days=7, 30 or 90"], "csv": "", "rows": 0}""").decodeMagpie()
        assertTrue(refused.csv.isEmpty())
    }
}
