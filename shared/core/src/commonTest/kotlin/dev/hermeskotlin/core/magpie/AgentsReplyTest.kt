package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentsReplyTest {

    private val sample = """
        {
          "schema": 1, "fetched_at": "2026-01-02T03:04:05Z", "errors": [],
          "days": 7, "dashboard_url": "http://magpie.example:3430",
          "hermes_note": "",
          "totals": {"calls": 100, "cost": 1.5, "tokens": 50000, "keys": 3, "keys_used": 2},
          "apps": [
            {"id": "acme-cli", "name": "Acme CLI", "last": "2026-01-02T01:00:00Z", "hermes": false, "hermes_exact": false,
             "calls": 30, "errors": 3, "tokens": 9000, "cost": 0.9, "sessions": 4},
            {"id": "hermes", "name": "Hermes", "last": "2026-01-02T02:00:00Z", "hermes": true, "hermes_exact": true,
             "calls": 70, "errors": 0, "tokens": 41000, "cost": 0.6, "sessions": null},
            {"id": "idle", "name": "Idle", "calls": 0, "cost": 0}
          ],
          "keys": [
            {"id": "k1", "name": "beta", "masked": "mgp_…ab", "lan": true, "hermes": false, "today": 0.1, "month": 2.0, "total": 9.0,
             "period": {"calls": 5, "cost": 0.2}},
            {"id": "k2", "name": "alpha", "masked": "", "lan": false, "hermes": true, "today": null, "month": null, "total": null,
             "period": {"calls": 70, "cost": 0.6}},
            {"id": "k3", "name": "gamma", "period": null, "total": 1.0}
          ],
          "agents": [
            {"id": "idle", "name": "Idle", "source": "", "version": "1.0", "latest": "", "update": false, "routes": []},
            {"id": "acme-cli", "name": "Acme CLI", "source": "providers:2", "version": "2.0", "latest": "", "update": false,
             "routes": [{"role": "model", "model": "model-a"}]},
            {"id": "zeta", "name": "Zeta", "source": "sub", "version": "0.9", "latest": "1.0", "update": true, "routes": []}
          ],
          "sessions": [
            {"key": "acme-cli:aaaa1111", "agent": "acme-cli", "short": "aaaa1111", "app": "Acme CLI", "calls": 10, "errors": 1,
             "tokens": 5000, "cost": 0.5, "title": "Fix the build", "hermes_chat": false, "hermes": false, "project": "widgets",
             "start": "2026-01-01T10:00:00Z", "last": "2026-01-01T11:00:00Z", "minutes": 60.0,
             "models": [{"model": "model-a", "cost": 0.5, "tokens": 5000}], "via": [{"provider": "acme", "effort": "high", "calls": 10}],
             "transcript": true},
            {"key": "hermes:bbbb2222", "agent": "hermes", "short": "bbbb2222", "app": "Hermes", "calls": null, "errors": null,
             "tokens": 800, "cost": 0.05, "title": "Fix the build", "hermes_chat": true, "hermes": true, "project": "",
             "start": "2026-01-02T00:00:00Z", "last": "2026-01-02T02:00:00Z", "minutes": 5.5, "models": null, "via": [],
             "transcript": false},
            {"key": "hermes:cccc3333", "agent": "hermes", "short": "cccc3333", "app": "Hermes", "cost": 0.2, "title": "",
             "last": "", "minutes": null}
          ],
          "session_info": {"count": 40, "median_tokens": 1200.0, "p90_tokens": 9000.0, "per_day": [1, 4, 2], "reads_off": true, "indexing": false}
        }
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(sample).decodeMagpie<AgentsReply>()

    @Test
    fun decodesTheReply() {
        val r = reply()
        assertEquals(7, r.days)
        assertEquals(3, r.apps.size)
        assertEquals(null, r.apps[1].sessions)
        assertEquals(4, r.apps[0].sessions)
        assertEquals(null, r.keys[1].today)
        assertNull(r.keys[2].period)
        assertEquals(2, r.agents[1].sourceProviders)
        assertNull(r.sessions[1].calls)
        assertTrue(r.sessions[1].models.isEmpty())
        assertEquals(listOf(1L, 4L, 2L), r.sessionInfo.perDay)
        assertTrue(r.sessionInfo.readsOff)
    }

    @Test
    fun ranksAppsAndFindsHermes() {
        val r = reply()
        assertEquals(listOf("hermes", "acme-cli"), r.rankedApps(AgentsMetric.Calls).map { it.id })
        assertEquals(listOf("acme-cli", "hermes"), r.rankedApps(AgentsMetric.Cost).map { it.id })
        assertEquals(2, r.activeApps)
        assertEquals(0.7, r.hermesShare!!, 1e-9)
        assertEquals(0.1, r.apps[0].errorRate, 1e-9)
        assertEquals(1, r.updatesAvailable)
    }

    @Test
    fun splitsCodingAgentsIntoBusyAndIdle() {
        val (busy, idle) = reply().codingAgents()
        assertEquals(listOf("zeta", "acme-cli"), busy.map { it.id })
        assertEquals(listOf("idle"), idle.map { it.id })
    }

    @Test
    fun filtersAndSortsSessions() {
        val s = reply().sessions
        assertEquals(listOf("acme-cli:aaaa1111", "hermes:cccc3333", "hermes:bbbb2222"), agentsFilterSessions(s, null, "", AgentsSessionSort.Cost).map { it.key })
        assertEquals("hermes:bbbb2222", agentsFilterSessions(s, null, "", AgentsSessionSort.Recent).first().key)
        assertEquals("acme-cli:aaaa1111", agentsFilterSessions(s, null, "", AgentsSessionSort.Longest).first().key)
        assertEquals(listOf("hermes:cccc3333", "hermes:bbbb2222"), agentsFilterSessions(s, "hermes", "", AgentsSessionSort.Cost).map { it.key })
        assertEquals(listOf("acme-cli:aaaa1111"), agentsFilterSessions(s, null, "WIDGETS", AgentsSessionSort.Cost).map { it.key })
        assertEquals(listOf("acme-cli:aaaa1111"), agentsFilterSessions(s, null, "model-a", AgentsSessionSort.Cost).map { it.key })
        assertEquals(setOf("Fix the build"), agentsDuplicateTitles(s))
        assertEquals(listOf("hermes", "acme-cli"), agentsSessionApps(s).map { it.id })
        assertEquals(2, agentsSessionApps(s).first().count)
    }

    @Test
    fun sortsKeys() {
        val k = reply().keys
        assertEquals(listOf("k2", "k1", "k3"), agentsSortKeys(k, AgentsKeyOrder.Requests).map { it.id })
        assertEquals(listOf("k1", "k3", "k2"), agentsSortKeys(k, AgentsKeyOrder.AllTime).map { it.id })
        assertEquals(listOf("alpha", "beta", "gamma"), agentsSortKeys(k, AgentsKeyOrder.Name).map { it.name })
    }

    @Test
    fun decodesAnAppAndATranscript() {
        val app = MagpieApi.parseReply(
            """{"id": "acme-cli", "days": 7, "series": [{"time": "2026-01-01T00:00:00Z", "label": "Jan 1", "calls": 3, "errors": 1}],
               "models": [{"name": "m1", "calls": 9}, {"name": "m2", "calls": 5}, {"name": "m3", "calls": 1}],
               "keys": [{"name": "beta", "id": "k1", "calls": 4, "cost": 0.1}], "providers": [{"name": "acme", "calls": 4}],
               "sessions": [{"key": "acme-cli:aaaa", "short": "aaaa", "title": "", "tokens": 10, "cost": 0.01}],
               "totals": {"calls": 15, "errors": 1, "tokens": 900, "cost": 0.3, "cache_hit": 0.25}, "session_count": 3}""",
        ).decodeMagpie<AgentsAppReply>()
        assertEquals(1, app.series.size)
        assertEquals(0.25, app.totals!!.cacheHit)
        val mix = agentsModelMix(app.models, top = 2, otherName = "other")
        assertEquals(listOf("m1", "m2", "other"), mix.map { it.name })
        assertEquals(1L, mix.last().calls)

        val missing = MagpieApi.parseReply("""{"errors": ["Pick an app to see its details."], "id": "", "days": 30}""")
        assertNull(missing.decodeMagpie<AgentsAppReply>().totals)
        assertEquals(listOf("Pick an app to see its details."), missing.magpieErrors)

        val talk = MagpieApi.parseReply(
            """{"key": "a:b", "empty": "", "parts": [{"role": "user", "text": "hi"}, {"role": "assistant", "text": "hello", "clipped": true}], "cut": true, "note": "n"}""",
        ).decodeMagpie<AgentsTranscript>()
        assertTrue(talk.parts[0].fromUser)
        assertTrue(!talk.parts[1].fromUser && talk.parts[1].clipped)
        assertTrue(talk.cut)
    }

    @Test
    fun monogramsAndTimes() {
        assertEquals("AC", agentsMonogram("Acme CLI"))
        assertEquals("C", agentsMonogram("codex"))
        assertEquals("OC", agentsMonogram("open-code"))
        assertEquals("?", agentsMonogram("  "))
        assertEquals(1_000L, agentsEpochMillis("1970-01-01T00:00:01Z"))
        assertEquals(1_000L, agentsEpochMillis("1970-01-01T00:00:01"))
        assertNull(agentsEpochMillis("not a time"))
    }
}
