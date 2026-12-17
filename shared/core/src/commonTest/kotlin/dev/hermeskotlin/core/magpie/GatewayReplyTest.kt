package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayReplyTest {

    private val statusJson = """
        {
          "schema": 4, "errors": [], "dashboard_url": "http://magpie.example:3000/", "up": true, "latency_ms": 4,
          "server": {"name": "magpie", "version": "1.2.3", "models": 400, "apis": 30, "hub": true},
          "hub": {"servers": 3, "names": ["Search", "Files", "Notes"]},
          "load": {"in_flight": 2, "tools": 1, "waiting": 0},
          "today": {"calls": 1000, "errors": 30, "cost": 12.5, "tokens": 5000000},
          "api": {"host": "magpie.example", "port": 3001},
          "update": {"current": "1.2.3", "latest": "1.2.4", "channel": "daily", "available": true, "notes": "## Fixes"},
          "vendors": [{"vendor": "acme", "name": "Acme", "level": "ok", "page": "https://status.acme.example"},
                      {"vendor": "beta", "name": "Beta", "level": "major", "page": ""}],
          "vendors_watched": 2,
          "gateway": {"address": {"host": "localhost", "port": 3001}, "mode": true, "served": 350, "agents": 4},
          "settings": {"lan": true, "auto_restart": false, "update_every_min": 360, "masking": true, "masking_personal": false,
                       "masking_model": true, "keep_awake": true, "session_reads": false, "currency": "usd"},
          "dashboard": {"host": "magpie.example", "port": 3000},
          "checks": [
            {"id": "server", "tone": "good", "title": "Magpie answers", "detail": "in 4 ms", "view": "", "url": "", "alert": null},
            {"id": "sync", "tone": "warn", "title": "Sync is behind", "detail": "Last sync long ago", "view": "settings", "url": "", "alert": "info"},
            {"id": "vendors", "tone": "bad", "title": "A provider is down", "detail": "", "view": "", "url": "https://status.beta.example", "alert": "bad"},
            {"id": "hub", "tone": "info", "title": "Hub tip", "detail": "", "view": "hub", "url": ""}
          ]
        }
    """.trimIndent()

    @Test
    fun decodesStatusAndSortsChecksWorstFirst() {
        val s: MagpieGatewayStatusReply = MagpieApi.parseReply(statusJson).decodeMagpie()
        assertTrue(s.up)
        assertTrue(s.hasStatus)
        assertEquals("1.2.3", s.version)
        assertEquals(3, s.hub?.servers)
        assertEquals(2, s.load.inFlight)
        assertEquals(0.03, s.today.failedShare)
        assertEquals("magpie.example:3001", s.api?.text)
        assertTrue(s.update.available)
        assertEquals(360, s.settings?.updateEveryMin)
        assertTrue(s.gateway.mode)
        assertEquals(listOf("vendors", "sync", "hub", "server"), s.sortedChecks.map { it.id })
        assertEquals(2, s.failing)
        assertTrue(s.checks.first().fine)
        assertNull(s.checks.first().alert)
    }

    @Test
    fun dashLinksNeedABase() {
        assertEquals("http://magpie.example:3000/?view=settings", magpieGatewayDashLink("http://magpie.example:3000/", "settings"))
        assertEquals("http://magpie.example:3000/", magpieGatewayDashLink("http://magpie.example:3000"))
        assertNull(magpieGatewayDashLink("  ", "settings"))
    }

    @Test
    fun addressWithoutHostHasNoText() {
        assertNull(MagpieGatewayAddress().text)
        assertEquals("example", MagpieGatewayAddress("example").text)
    }

    @Test
    fun anErrorOnlyStatusHasNothingToShow() {
        val s: MagpieGatewayStatusReply = MagpieApi.parseReply("""{"errors": ["status: timed out"], "up": false}""").decodeMagpie()
        assertFalse(s.hasStatus)
        assertEquals(0, s.failing)
    }

    @Test
    fun totalsFindHermes() {
        val g: MagpieGatewayTotalsReply = MagpieApi.parseReply(
            """{"totals": {"calls": 2000, "cost": 100.0, "tokens": 9000000, "errors": 20, "clients": 5, "keys": 3, "providers": 7, "models": 40},
               "clients": [], "keys": [{"hermes": true, "calls": 400, "cost": 25.0, "errors": 1}], "section_errors": {}}""",
        ).decodeMagpie()
        assertEquals(2000L, g.totals?.calls)
        assertEquals(400L, g.hermes?.calls)
        val none: MagpieGatewayTotalsReply = MagpieApi.parseReply("""{"errors": ["gateway: down"]}""").decodeMagpie()
        assertNull(none.totals)
        assertNull(none.hermes)
    }

    private val keyJson = """
        {
          "schema": 4, "errors": [],
          "key": {"name": "agent-key", "exact": true, "shared": false, "client": "", "read_only": false, "version": "1.2.3", "models": 400,
            "tiers": [{"tier": "small", "provider": "acme", "model": "model-a"}],
            "limits": [{"period": "month", "cost": 50}],
            "top_models": [
              {"id": "model-a", "calls": 50, "errors": 0, "tokens": 1000, "cost": 0.42},
              {"id": "model-b", "calls": 30, "tokens": 500, "cost": 0.2},
              {"id": "model-c", "calls": 10}, {"id": "model-d", "calls": 5}, {"id": "model-e", "calls": 3},
              {"id": "model-f", "calls": 2, "cost": 0.01}, {"id": "model-g", "calls": 100, "cost": 1.0}
            ],
            "usage": {"today": {"calls": 40, "errors": 1, "tokens": 900, "cost": 0.3},
                      "7d": {"calls": 40, "errors": 1, "tokens": 900, "cost": 0.3},
                      "30d": {"calls": 150, "errors": 2, "tokens": 2000, "cost": 0.9}},
            "spend": {"today": {"calls": 40, "tokens": 900, "cost": 0.3}, "month": {"calls": 120, "tokens": 1800, "cost": 0.8}, "total": null},
            "held_accounts": 0, "models_allowed": null, "mcp": null, "rate_limited": false,
            "self_service_url": "http://magpie.example:3001/me"}
        }
    """.trimIndent()

    @Test
    fun decodesTheKey() {
        val k = MagpieApi.parseReply(keyJson).decodeMagpie<MagpieGatewayKeyReply>().key!!
        assertEquals("agent-key", k.name)
        assertTrue(k.exact)
        assertEquals(40L, k.usage.week?.calls)
        assertEquals(150L, k.usage.month?.calls)
        assertTrue(k.weekSameAsOthers)
        assertTrue(k.young)
        assertEquals(0.8, k.spend.month?.cost)
        assertNull(k.spend.total)
        assertEquals(false, k.rateLimited)
        assertEquals("model-a", k.tiers.single().model)
    }

    @Test
    fun topModelsSumTheRest() {
        val k = MagpieApi.parseReply(keyJson).decodeMagpie<MagpieGatewayKeyReply>().key!!
        val top = magpieGatewayTopModels(k.topModels)
        assertEquals(listOf("model-g", "model-a", "model-b", "model-c", "model-d"), top.top.map { it.id })
        assertEquals(listOf("model-e", "model-f"), top.rest.map { it.id })
        assertEquals(5L, top.restCalls)
        assertEquals(0.01, top.restCost)
        assertEquals(200L, top.total)
    }

    @Test
    fun aMissingKeyIsNull() {
        assertNull(MagpieApi.parseReply("""{"errors": ["key: 401"]}""").decodeMagpie<MagpieGatewayKeyReply>().key)
    }

    @Test
    fun decodesAccess() {
        val a: MagpieGatewayAccessReply = MagpieApi.parseReply(
            """{"found": true,
               "models": {"mode": "some", "reachable": 10, "groups": 2, "providers": 3, "picked": ["model-a", "model-b"], "aliases": 0},
               "accounts": {"mode": "all", "total": 8, "providers": 4, "held": [], "kept_out": ["beta"]},
               "mcp": {"mode": "all", "servers": 2, "tools": 9, "picked": []},
               "kinds": "chat", "quotas": true, "read_only": false,
               "limits": [{"period": "day", "days": null, "hours": 24, "cost": 5.0, "tokens": null, "used_pct": 10.0}],
               "concurrency": 4, "sessions": null, "expires": "2027-01-01T00:00:00Z", "memory": false, "library": false}""",
        ).decodeMagpie()
        assertTrue(a.found)
        assertEquals(listOf("model-a", "model-b"), a.models.picked)
        assertEquals(listOf("beta"), a.accounts.keptOut)
        assertEquals(24, a.limits.single().hours)
        assertNull(a.limits.single().days)
        assertEquals(4, a.concurrency)
        assertNull(a.sessions)
        assertFalse(a.unlimited)
        val open: MagpieGatewayAccessReply = MagpieApi.parseReply("""{"found": true, "limits": [], "concurrency": null}""").decodeMagpie()
        assertTrue(open.unlimited)
    }
}
