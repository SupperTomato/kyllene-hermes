package dev.hermeskotlin.core.magpie

import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverviewReplyTest {

    /** Sixteen days of traffic, the last ten busy, split between two models. */
    private fun day(i: Int): String {
        val calls = if (i < 6) 0 else 10 + i
        val errors = if (i == 15) 2 else 0
        return """{"time":"2026-12-${(i + 1).toString().padStart(2, '0')}T00:00:00-08:00","label":"Dec ${i + 1}","calls":$calls,"errors":$errors,
            "input":${calls * 10},"output":${calls * 100},"cache_read":${calls * 900},"cache_write":0,"reasoning":${calls * 5},
            "tokens":${calls * 1010},"cost":${calls * 0.01},"cache_hit":${if (calls > 0) 0.9 else null},"ttft_ms":${if (calls > 0) 1000 + i else null},"tps":null}"""
    }

    private fun stackDay(i: Int): String = if (i < 6) "{}" else """{"model-a":[${10 + i - 4},100,0.1],"model-b":[4,50,0.05]}"""

    private val sample = """
        {
          "schema": 4, "fetched_at": "2026-12-16T18:00:00+00:00", "errors": [],
          "settings": {"model": "model-a", "client": "hermes"},
          "identity": {"key_name": "acme-key", "client": "hermes", "exact": true, "shared": false},
          "scope": {"id": "hermes", "kind": "hermes", "label": "Hermes"},
          "magpie": {"online": true, "version": "1.2.3", "models": "42", "apis": 7, "mcp_servers": [{"name": "files", "title": "Files"}]},
          "inventory": {"total": 5, "on": 4, "providers": []},
          "accounts": [
            {"id": "a1", "provider": "acme", "name": "Acme", "plan": "Pro", "user": "sam…", "serving": true, "hermes": true,
             "read_at": "2026-12-16T17:55:00Z", "last_served_at": "2026-12-16T17:59:00Z", "balance": "", "error": "",
             "windows": [
               {"name": "5 hours", "used": 42.0, "resets_at": "2026-12-16T20:00:00Z", "aside": false, "text": false, "unlimited": false, "routed_calls": 120},
               {"name": "Weekly", "used": 91.5, "resets_at": "2026-12-20T00:00:00Z"},
               {"name": "Bonus", "used": 99.0, "aside": true}
             ]},
            {"id": "a2", "provider": "zeta", "name": "Zeta", "plan": "", "windows": [{"name": "Daily", "used": 100, "resets_at": "2026-12-17T00:00:00Z"}]},
            {"id": "a3", "provider": "omni", "name": "Omni", "error": "token expired", "windows": [{"name": "Month", "used": 10, "stale": true}, {"name": "Credits", "text": true, "used": 99}]}
          ],
          "hermes": {
            "period": "30d", "key_name": "acme-key",
            "totals": {"calls": 150, "errors": 2, "retried": 1, "input": 1500, "output": 15000, "cache_read": 135000, "cache_write": 0, "reasoning": 750, "cost": 1.5, "tps": 120.4, "ttft_ms": 1200},
            "series": [${(0 until 16).joinToString(",") { day(it) }}],
            "stack": {"model": {"keys": [{"id": "model-a", "name": "Model A"}, {"id": "model-b", "name": "Model B"}], "days": [${(0 until 16).joinToString(",") { stackDay(it) }}]}},
            "by_model": [{"model": "model-b", "name": "Model B", "calls": 40}, {"model": "model-a", "name": "Model A", "calls": 110, "cost": 1.1}, {"model": "model-c", "calls": 0}],
            "recent": [{"id": "r1", "t": "2026-12-16T17:59:30Z", "model": "model-a", "model_name": "Model A", "in": 2, "out": 900, "cache_read": 4000, "cache_write": 100,
                        "effort": "high", "ms": 8000, "status": 200, "cost": 0.15, "served_by": "acme", "access": "subscription"}]
          },
          "model": {"id": "model-a", "name": "Model A", "context": 1000000, "max_output": 128000, "price": {"prompt": 4, "completion": 20, "cache_read": 0.2, "cache_write": null}},
          "section_errors": {}
        }
    """.trimIndent()

    private fun decode(text: String): OverviewReply {
        val obj = MagpieApi.parseReply(text)
        return obj.decodeMagpie<OverviewReply>().copy(errors = obj.magpieErrors)
    }

    @Test
    fun decodesTheSummary() {
        val reply = decode(sample)
        assertEquals(4, reply.schema)
        assertEquals(42, reply.magpie.models)
        assertTrue(reply.magpie.answering)
        assertEquals("acme-key", reply.identity.keyName)
        assertEquals(3, reply.accounts.size)
        val traffic = assertNotNull(reply.hermes)
        assertEquals(16, traffic.series.size)
        assertEquals(1500 + 15000 + 135000L, traffic.totals.allTokens)
        assertEquals(135000.0 / 136500, traffic.totals.cacheShare!!, 1e-9)
        assertEquals(2.0 / 150, traffic.totals.failShare!!, 1e-9)
        assertEquals(0.01, traffic.totals.perRequest!!, 1e-9)
        assertEquals("Model A", traffic.recent.single().name)
        assertEquals(4102L, traffic.recent.single().prompt)
        assertTrue(traffic.recent.single().ok)
        assertNull(reply.model?.price?.cacheWrite)
        assertNull(reply.sectionError("requests"))
        assertEquals("a1", reply.servingAccount?.id)
    }

    @Test
    fun aReplyWithoutTrafficKeepsTheRest() {
        val reply = decode("""{"schema":4,"errors":["requests: timed out"],"accounts":[],"magpie":{"version":"1.0"},"hermes":null,"section_errors":{"requests":"timed out"}}""")
        assertNull(reply.hermes)
        assertEquals("timed out", reply.sectionError("requests"))
        assertEquals(listOf("requests: timed out"), reply.errors)
        assertTrue(reply.magpie.answering, "a version means it answers")
        assertFalse(decode("{}").magpie.answering)
        assertEquals(OverviewReply(), MagpieApi.parseReply("[]").decodeMagpie<OverviewReply>())
    }

    @Test
    fun accountHelpers() {
        val (acme, zeta, omni) = decode(sample).accounts
        assertEquals(91.5, acme.worstUsed())
        assertEquals(99.0, acme.worstUsed(includeAside = true))
        assertEquals(10.0, omni.worstUsed(), "text windows don't count")
        val now = overviewEpochMs("2026-12-16T18:00:00Z")!!
        assertEquals(overviewEpochMs("2026-12-16T20:00:00Z"), acme.nextReset(now))
        assertTrue(acme.needsAttention())
        assertTrue(zeta.needsAttention())
        assertTrue(omni.needsAttention(), "an error and a stale window")
        assertEquals("Acme · Pro", acme.title)
        assertEquals("Zeta", zeta.title)
        assertEquals(2, acme.mainWindows.size)
    }

    @Test
    fun watchlistPutsHermesFirstThenTheFullest() {
        val list = overviewWatchlist(decode(sample).accounts)
        assertEquals(listOf("Weekly", "5 hours", "Daily", "Month"), list.rows.map { it.window.name })
        assertEquals(4, list.inUse)
        assertEquals(2, list.over)
    }

    @Test
    fun alertsWorstFirst() {
        val alerts = overviewAlerts(decode(sample))
        assertEquals(OverviewAlertTone.Bad, alerts.first().tone)
        val kinds = alerts.map { it.kind }
        assertTrue(OverviewAlertKind.QuotaFull in kinds, "Zeta's daily window is used up")
        assertTrue(OverviewAlertKind.Quota in kinds, "Hermes's weekly window is above the warning")
        assertTrue(OverviewAlertKind.AccountErrors in kinds)
        assertTrue(OverviewAlertKind.Stale in kinds)
        assertTrue(OverviewAlertKind.FailingToday in kinds, "2 of today's 25 requests failed")
        assertEquals(alerts.sortedBy { it.tone.ordinal }, alerts)
        val offline = overviewAlerts(decode("""{"magpie":{"online":false}}"""))
        assertEquals(OverviewAlertKind.Offline, offline.single().kind)
    }

    @Test
    fun failingTodayNeedsTenCallsAndFivePercent() {
        val reply = decode("""{"magpie":{"version":"1"},"hermes":{"series":[{"calls":20,"errors":2}]}}""")
        val alert = overviewAlerts(reply).single()
        assertEquals(OverviewAlertKind.FailingToday, alert.kind)
        assertEquals(2, alert.count)
        assertEquals(20, alert.total)
    }

    @Test
    fun metricsSumOrAverage() {
        val traffic = decode(sample).hermes!!
        val last = traffic.series.takeLast(7)
        assertEquals(last.sumOf { it.calls }.toDouble(), OverviewMetric.Requests.aggregate(last))
        // First token averages the days with traffic only.
        assertEquals(traffic.series.drop(6).map { it.ttftMs!! }.average(), OverviewMetric.FirstToken.aggregate(traffic.series))
        assertNull(OverviewMetric.Speed.aggregate(traffic.series))
        assertEquals(0.5, overviewChange(15.0, 10.0))
        assertNull(overviewChange(5.0, 0.0))
        assertEquals(2, overviewActiveCount(listOf(0.0, 1.0, null, 3.0)))
    }

    @Test
    fun trendSplitsByModel() {
        val traffic = decode(sample).hermes!!
        val trend = overviewTrend(traffic, OverviewMetric.Requests, 14)
        assertEquals(14, trend.totals.size)
        assertEquals(listOf("model-a", "model-b"), trend.keys.map { it.id })
        assertEquals(listOf(21.0, 4.0), trend.parts.last())
        assertEquals(10, trend.activeDays)
        assertEquals(traffic.series.takeLast(14).sumOf { it.calls }.toDouble(), trend.now)
        assertEquals(traffic.series.dropLast(14).sumOf { it.calls }.toDouble(), trend.before)
        assertEquals("model-a", trend.split().first().first.id)
        val cache = overviewTrend(traffic, OverviewMetric.Cache, 14)
        assertTrue(cache.keys.isEmpty(), "no split for an average")
        val (top, total) = overviewTopModels(traffic)
        assertEquals(listOf("model-a", "model-b"), top.map { it.model })
        assertEquals(150, total)
    }

    @Test
    fun readsTimes() {
        assertEquals(1_797_379_200_000L, overviewEpochMs("2026-12-16T00:00:00Z"))
        assertEquals(1_797_379_200_000L, overviewEpochMs("2026-12-16"))
        assertEquals(1_797_379_200_000L, overviewEpochMs("1797379200"))
        assertEquals(1_797_379_200_000L, overviewEpochMs("2026-12-15T16:00:00-08:00"))
        assertNull(overviewEpochMs("soon"))
        assertNull(overviewEpochMs(null))
    }

    @Test
    fun decodesTheKey() {
        val key = MagpieApi.parseReply(
            """{"key":{"name":"acme-key","exact":true,"tiers":[{"tier":"fast","provider":"acme","model":"model-a"}],
               "usage":{"today":{"calls":3,"tokens":900,"cost":0.02},"30d":{"calls":"150"}},"rate_limited":false}}""",
        ).decodeMagpie<OverviewKeyReply>().key
        assertNotNull(key)
        assertEquals(150, key.usage["30d"]?.calls)
        assertEquals("fast", key.tiers.single().tier)
        assertEquals(OverviewKeyReply(), JsonObject(emptyMap()).decodeMagpie<OverviewKeyReply>())
    }
}
