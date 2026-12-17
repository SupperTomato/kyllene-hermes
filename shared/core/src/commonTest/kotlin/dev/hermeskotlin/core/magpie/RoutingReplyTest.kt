package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutingReplyTest {

    private val groupsJson = """
        {
          "schema": 4, "fetched_at": "2026-01-02T03:04:05+00:00", "errors": [], "period": "30d",
          "dashboard_url": "http://magpie.example:3000",
          "scope": {"kind": "hermes", "exact": true, "rows": 1000, "rows_total": 4000, "capped": true},
          "hermes": {"tiers": [{"tier": "small", "model": "acme/model-a"}], "subscription": {"calls": 12, "list_cost": 3.5}, "missing": [{"group": "gone"}]},
          "savings": {"cost": 10.0, "alone": 12.5, "saved": 2.5, "pct": 0.2, "calls": 300, "unpriced": 4, "available": true,
            "days": [{"day": "2026-01-01", "cost": 1.0, "alone": 1.5}, {"day": "2026-01-02", "cost": 2.0, "alone": 1.0}],
            "top": [{"id": "alpha", "name": "Alpha", "saved": 2.0, "cost": 4.0, "alone": 6.0, "calls": 100, "priciest": "acme/model-a"}]},
          "counts": {"groups": 3, "ready": 2, "found": 1, "modes": {"In order": 2, "Quota first": 1}},
          "names": {"acme": "Acme Cloud", "beta": "Beta AI"},
          "routings": {"order": {"label": "In order", "line": "The first member answers until it can't."}, "auto": {"label": "Quota first", "line": "Quota to spare first."}},
          "stays": {"off": {"label": "Off", "hint": "Every request is routed afresh."}},
          "groups": [
            {"id": "alpha", "name": "Alpha", "routing": "order", "affinity": "off", "context": 200000, "levels": ["low", "high"],
             "members": [{"id": "acme/model-a", "accounts": 2, "billing": "plan", "used": {"calls": 30, "cost": 0.42}},
                         "beta/model-b",
                         {"id": "beta/model-c", "off": "not ready", "billing": "payg"}],
             "hermes": {"roles": ["Main model", "Helper · vision", "Helper · title generation"], "calls": 30, "cost": 0.42, "last": "2026-01-02T03:00:00Z"},
             "gateway": {"calls": 500, "cost": 4.0, "alone": 6.0, "saved": 2.0, "priciest": "acme/model-a", "tokens_days": [1, 2, 3]},
             "ref": "group/alpha", "former": ["alpha-old"], "members_total": 5},
            {"id": "beta", "name": "Beta", "members": ["beta/model-b"], "gateway": {"calls": 900}, "auto": true},
            {"id": "gamma", "name": "Gamma", "members": [], "down": true, "hidden": false, "hermes": {"calls": 2, "errors": 1}},
            {"id": "delta", "name": "Delta", "members": ["acme/model-d"], "hidden": true}
          ],
          "speeds": [{"member": "acme/model-a", "hermes": true, "groups": ["alpha"], "p50_ms": 1200, "p90_ms": 3000, "row_tps": 50.5, "row_n": 6},
                     {"member": "beta/model-b", "groups": ["beta"], "ttft_ms": 900.5, "tps": 80, "n": 40}]
        }
    """.trimIndent()

    private fun groups(): RoutingGroupsReply = MagpieApi.parseReply(groupsJson).decodeMagpie()

    @Test
    fun decodesGroupsWithBareAndObjectMembers() {
        val reply = groups()
        assertEquals(4, reply.groups.size)
        val alpha = reply.groups.first()
        assertEquals(3, alpha.members.size)
        assertEquals("beta/model-b", alpha.members[1].id)
        assertEquals("beta", alpha.members[1].providerId)
        assertEquals("model-b", alpha.members[1].modelName)
        assertEquals(30L, alpha.members[0].used?.calls)
        assertTrue(alpha.members[2].payAsYouGo)
        assertEquals(5, alpha.memberCount)
        assertEquals(2, alpha.readyMembers)
        assertTrue(alpha.ordered)
        assertTrue(alpha.namedByHermes)
        assertEquals(listOf(1L, 2L, 3L), alpha.gateway.tokensDays)
        assertEquals("group/beta", reply.groups[1].modelRef)
        assertEquals(1000L, reply.scope.rows)
        assertTrue(reply.scope.isHermes)
        assertEquals(3.5, reply.hermes.subscription.listCost)
        assertEquals("gone", reply.hermes.missing.single().group)
        assertEquals(2, reply.counts.modes["In order"])
        assertEquals(1200.0, reply.speeds[0].p50Ms)
        assertEquals(50.5, reply.speeds[0].tokensPerSecond)
        assertEquals(80.0, reply.speeds[1].tokensPerSecond)
    }

    @Test
    fun savingsDaysNeverGoNegative() {
        val days = groups().savings.days
        assertEquals(0.5, days[0].saved)
        assertEquals(0.0, days[1].saved)
    }

    @Test
    fun modeAndStayFallBackToTheirIds() {
        val reply = groups()
        assertEquals("In order", reply.modeOf(reply.groups[0]).label)
        // No routing given: "auto".
        assertEquals("Quota first", reply.modeOf(reply.groups[1]).label)
        assertEquals("Off", reply.stayOf(reply.groups[0]).label)
        assertEquals("auto", reply.stayOf(reply.groups[1]).label)
        assertEquals("Acme Cloud", reply.providerName("acme"))
        assertEquals("zeta", reply.providerName("zeta"))
    }

    @Test
    fun filtersCountAndSort() {
        val list = groups().groups
        val counts = routingFilterCounts(list)
        assertEquals(2, counts[RoutingFilter.Hermes])
        assertEquals(3, counts[RoutingFilter.Used])
        // Alpha has a member off, Gamma is down; Delta is hidden.
        assertEquals(2, counts[RoutingFilter.Attention])
        assertEquals(4, counts[RoutingFilter.All])

        val hermesFirst = routingGroupList(list, RoutingFilter.All, RoutingSort.Hermes)
        assertEquals(listOf("alpha", "gamma", "beta", "delta"), hermesFirst.map { it.id })
        val busiest = routingGroupList(list, RoutingFilter.All, RoutingSort.Gateway)
        assertEquals(listOf("beta", "alpha", "gamma", "delta"), busiest.map { it.id })
        val byName = routingGroupList(list, RoutingFilter.All, RoutingSort.Name)
        assertEquals(listOf("alpha", "beta", "delta", "gamma"), byName.map { it.id })
        val members = routingGroupList(list, RoutingFilter.All, RoutingSort.Members)
        assertEquals("alpha", members.first().id)
    }

    @Test
    fun searchFindsMembersByProviderName() {
        val reply = groups()
        val hits = routingGroupList(reply.groups, RoutingFilter.All, RoutingSort.Name, "beta ai", reply.names)
        assertEquals(listOf("alpha", "beta"), hits.map { it.id })
        assertEquals(listOf("alpha"), routingGroupList(reply.groups, RoutingFilter.All, RoutingSort.Name, "MODEL-C").map { it.id })
        assertTrue(routingGroupList(reply.groups, RoutingFilter.All, RoutingSort.Name, "nothing-like-it").isEmpty())
    }

    @Test
    fun hermesGroupsPutNamedOnesFirst() {
        val mine = routingHermesGroups(groups().groups)
        assertEquals(listOf("alpha", "gamma"), mine.map { it.id })
    }

    @Test
    fun rolesCountHelpers() {
        val many = routingRoleSummary(listOf("Main model", "Helper · vision", "Helper · title generation"))
        assertEquals(listOf("Main model"), many.roles)
        assertEquals(2, many.helpers)
        val one = routingRoleSummary(listOf("Fallback", "Helper · vision"))
        assertEquals(listOf("Fallback", "Helper: vision"), one.roles)
        assertEquals(0, one.helpers)
    }

    @Test
    fun renamedGroups() {
        assertEquals(listOf("alpha"), routingRenamed(groups().groups).map { it.id })
    }

    @Test
    fun emptyOrOddRepliesDecodeToDefaults() {
        val empty: RoutingGroupsReply = MagpieApi.parseReply("""{"errors": ["groups: down"], "groups": [], "period": "7d"}""").decodeMagpie()
        assertTrue(empty.groups.isEmpty())
        assertFalse(empty.savings.available)
        val odd: RoutingGroupsReply = MagpieApi.parseReply("""{"groups": [{"id": "x", "members": [1, null, "a/b"], "hermes": null, "context": "12"}]}""").decodeMagpie()
        assertEquals(listOf("a/b"), odd.groups.single().members.map { it.id })
        assertNull(odd.groups.single().hermes)
        assertEquals(12L, odd.groups.single().context)
    }

    private val routingJson = """
        {
          "schema": 4, "errors": [], "day": "2026-01-02", "truncated": true, "gateway_rows": 2000,
          "filter": {"exact": true, "how": "Hermes's own key"},
          "counts": {"rerouted": 1, "retries": 2, "errors": 1, "canceled": 0, "choices": 3, "requests": 4},
          "accounts": [{"who": "Acme plan", "requests": 3}, {"who": "Beta key", "requests": 1}],
          "decisions": [
            {"id": "d1", "time": "2026-01-02T10:00:00Z", "model": "group/alpha", "served_model": "model-a", "group": "Alpha",
             "routing": "order", "chosen": "Acme plan", "served_by": "Acme plan",
             "reason": "Acme plan goes first: 32% used, renews in 3 h.",
             "candidates": [{"who": "Acme plan", "model": "model-a", "used": 32.0, "known": true, "renews": "2026-01-03T00:00:00Z", "resting": false, "note": "chosen"},
                            {"who": "Beta key", "model": "model-b", "used": 99.0, "known": true, "note": "used up"}],
             "retries": 0, "rerouted": false, "status": 200, "ms": 8000, "ttft_ms": 3000, "error": "", "canceled": false},
            {"id": "d2", "time": "2026-01-02T09:00:00Z", "model": "group/alpha", "group": "Alpha", "chosen": "Acme plan",
             "reason": "Acme plan goes first: 31% used, renews in 4 h.", "candidates": [], "status": 200},
            {"id": "d3", "time": "2026-01-02T08:00:00Z", "model": "model-z", "chosen": "Beta key", "served_by": "",
             "reason": "Only Beta key can serve model-z.", "status": 500, "retries": 2, "rerouted": true}
          ]
        }
    """.trimIndent()

    @Test
    fun decodesDecisionsAndGroupsReasons() {
        val reply: RoutingDecisionsReply = MagpieApi.parseReply(routingJson).decodeMagpie()
        assertEquals(4L, reply.counts?.requests)
        assertTrue(reply.filter?.exact == true)
        assertEquals(3, reply.decisions.size)
        val first = reply.decisions.first()
        assertEquals("Alpha", first.target)
        assertTrue(first.succeeded)
        assertEquals(2, first.candidates.size)
        assertEquals(32.0, first.candidates[0].used)
        val third = reply.decisions[2]
        assertEquals("model-z", third.target)
        assertEquals("Beta key", third.answeredBy)
        assertFalse(third.succeeded)
        // d1 and d2 differ only in their numbers.
        val reasons = routingReasonGroups(reply.decisions)
        assertEquals(2, reasons.size)
        assertEquals(2, reasons[0].decisions.size)
        assertEquals("Only Beta key can serve model-z.", reasons[1].reason)
    }

    @Test
    fun missingCountsStayNull() {
        val reply: RoutingDecisionsReply = MagpieApi.parseReply("""{"errors": ["routing: timed out"]}""").decodeMagpie()
        assertNull(reply.counts)
        assertTrue(reply.decisions.isEmpty())
    }
}
