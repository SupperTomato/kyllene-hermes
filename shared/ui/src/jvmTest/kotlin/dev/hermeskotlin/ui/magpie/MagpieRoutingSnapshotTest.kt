package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.RoutingDecisionsReply
import dev.hermeskotlin.core.magpie.RoutingGroupsReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

/** The Routing tab drawn from made-up replies, phone light and dark and a desktop window. */
@OptIn(ExperimentalTime::class)
class MagpieRoutingSnapshotTest {

    private val now = Clock.System.now()

    /** [minutes] ago, as the plugin writes times. */
    private fun ago(minutes: Int): String = (now - minutes.minutes).toString()

    /** [hours] from now. */
    private fun ahead(hours: Int): String = (now + hours.hours).toString()

    private val groups: RoutingGroupsReply = MagpieApi.parseReply(
        """
        {
          "period": "30d", "dashboard_url": "http://magpie.example:3000",
          "scope": {"kind": "hermes", "exact": true, "rows": 1000, "rows_total": 4200, "capped": true},
          "hermes": {"tiers": [{"tier": "small", "model": "acme/model-a-mini"}, {"tier": "large", "model": "acme/model-a"}],
                     "subscription": {"calls": 990, "list_cost": 94.68}, "missing": []},
          "savings": {"cost": 790.5, "alone": 851.2, "saved": 60.7, "pct": 0.071, "calls": 13250, "unpriced": 187, "available": true,
            "days": [${(1..30).joinToString(",") { d -> """{"day": "2026-01-${d.toString().padStart(2, '0')}", "cost": ${10 + d % 7}, "alone": ${12 + (d * 7) % 11}}""" }}],
            "top": [{"id": "alpha", "name": "Model Alpha", "saved": 41.2, "cost": 60.1, "alone": 101.3, "calls": 3200, "priciest": "acme/model-a"},
                    {"id": "beta", "name": "Model Beta", "saved": 15.0, "cost": 20.0, "alone": 35.0, "calls": 900, "priciest": "beta/model-b"},
                    {"id": "gamma", "name": "Model Gamma Long Name", "saved": 4.5, "cost": 3.0, "alone": 7.5, "calls": 120, "priciest": "acme/model-g"}]},
          "counts": {"groups": 12, "ready": 10, "found": 3, "modes": {"Quota priority": 4, "Quota first": 3, "In order": 5}},
          "names": {"acme": "Acme Cloud", "beta": "Beta AI", "gamma": "Gamma Labs", "delta": "Delta"},
          "routings": {
            "quota-priority/available": {"label": "Quota priority", "plugin": true, "line": "A gateway plugin ranks the members on every request."},
            "order": {"label": "In order", "line": "The first member answers until it can’t, then the next."},
            "auto": {"label": "Quota first", "line": "Of the accounts with quota to spare, the one that renews soonest."}},
          "stays": {"off": {"label": "Off"}, "session": {"label": "Whole chat"}, "auto": {"label": "Auto"}},
          "groups": [
            {"id": "alpha", "name": "Model Alpha", "routing": "quota-priority/available", "affinity": "off", "context": 1000000,
             "levels": ["low", "medium", "high"],
             "members": [{"id": "acme/model-a", "accounts": 2, "billing": "plan", "used": {"calls": 610, "cost": 61.2}},
                         {"id": "beta/model-a", "billing": "payg", "used": {"calls": 280, "cost": 27.4}},
                         {"id": "gamma/model-a", "off": "not ready"}, "delta/model-a", "acme/model-a-fast"],
             "hermes": {"roles": ["Main model"], "calls": 890, "cost": 88.6, "last": "${ago(3)}",
                        "other_members": [{"id": "old/model-a", "name": "Old", "calls": 40}]},
             "gateway": {"calls": 61000, "cost": 712.5, "alone": 753.7, "saved": 41.2, "priciest": "acme/model-a",
                         "tokens_days": [9, 12, 8, 15, 22, 18, 25, 30, 21, 19, 26, 31, 28, 35]},
             "ref": "group/alpha", "former": ["alpha-preview"], "members_total": 7},
            {"id": "beta", "name": "Model Beta", "routing": "order", "affinity": "session",
             "members": ["beta/model-b", {"id": "acme/model-b", "accounts": 3, "used": {"calls": 12, "cost": 0.4}}],
             "hermes": {"roles": ["Helper · vision", "Helper · compression", "Helper · title generation"], "calls": 12, "cost": 0.4, "last": "${ago(95)}", "errors": 2},
             "gateway": {"calls": 9000, "cost": 20.0, "alone": 35.0, "saved": 15.0, "tokens_days": [3, 4, 5, 4, 6, 7, 5, 4, 6, 8, 7, 6, 9, 10]},
             "first_token_s": 20, "rules": 2},
            {"id": "gamma", "name": "Model Gamma Long Name", "routing": "auto", "affinity": "auto", "down": true,
             "members": [{"id": "gamma/model-g", "off": "provider switched off"}, {"id": "delta/model-g", "off": "not ready"}],
             "hermes": {"roles": ["Fallback"], "calls": 0}, "gateway": {"calls": 0}},
            {"id": "delta", "name": "Model Delta", "routing": "order", "affinity": "off", "auto": true,
             "members": ["delta/model-d", "acme/model-d"], "gateway": {"calls": 2400, "cost": 3.1, "tokens_days": [1, 2, 1, 3, 2, 2, 4, 3, 2, 1, 2, 3, 2, 1]}},
            {"id": "epsilon", "name": "Model Epsilon", "routing": "order", "hidden": true, "members": ["acme/model-e"], "gateway": {"calls": 15}}
          ],
          "speeds": [
            {"member": "acme/model-a", "hermes": true, "groups": ["alpha"], "p50_ms": 1263, "p90_ms": 3448, "row_tps": 56.8, "row_n": 6, "ttft_ms": 1500},
            {"member": "beta/model-a", "hermes": true, "groups": ["alpha"], "p50_ms": 2400, "p90_ms": 5200, "row_tps": 40.2, "row_n": 3},
            {"member": "beta/model-b", "groups": ["beta", "delta"], "ttft_ms": 900, "tps": 80, "n": 40}
          ]
        }
        """.trimIndent(),
    ).decodeMagpie()

    private val decisions: RoutingDecisionsReply = MagpieApi.parseReply(
        """
        {
          "day": "2026-01-30", "truncated": true, "gateway_rows": 2000, "filter": {"exact": true, "how": "Hermes’s own key"},
          "counts": {"requests": 1277, "choices": 1211, "rerouted": 1, "retries": 3, "errors": 9, "canceled": 10},
          "accounts": [{"who": "Acme plan", "requests": 1211}, {"who": "Beta key", "requests": 66}],
          "decisions": [
            {"id": "d1", "time": "${ago(3)}", "model": "group/alpha", "served_model": "model-a", "group": "Model Alpha",
             "routing": "quota-priority/available", "chosen": "Acme plan", "served_by": "Acme plan",
             "reason": "Acme plan goes first: of those with quota to spare, it renews soonest (32% used).",
             "candidates": [{"who": "Acme plan", "model": "model-a", "used": 32, "known": true, "renews": "${ahead(5)}", "note": "chosen"},
                            {"who": "Acme team", "model": "model-a", "used": 64, "known": true, "renews": "${ahead(29)}", "note": "renews later — kept for now"},
                            {"who": "Beta key", "model": "model-a", "used": 100, "known": true, "resting": true, "note": "used up"}],
             "status": 200, "ms": 8987, "ttft_ms": 3391},
            {"id": "d2", "time": "${ago(12)}", "model": "group/alpha", "group": "Model Alpha", "chosen": "Acme plan", "served_by": "Acme plan",
             "reason": "Acme plan goes first: of those with quota to spare, it renews soonest (31% used).", "candidates": [], "status": 200},
            {"id": "d3", "time": "${ago(40)}", "model": "group/beta", "group": "Model Beta", "chosen": "Beta key", "served_by": "Acme plan",
             "reason": "Beta key was tried first and failed; Acme plan answered.", "status": 200, "retries": 1, "rerouted": true},
            {"id": "d4", "time": "${ago(75)}", "model": "model-z", "chosen": "", "reason": "No account can serve model-z.", "status": 503},
            {"id": "d5", "time": "${ago(130)}", "model": "group/alpha", "group": "Model Alpha", "chosen": "Acme plan",
             "reason": "Hermes stopped the request.", "status": 499, "canceled": true}
          ]
        }
        """.trimIndent(),
    ).decodeMagpie()

    private fun draw(name: String, width: Int, height: Int, dark: Boolean) {
        val file = magpieLunaSnapshot(name, widthDp = width, heightDp = height, dark = dark, page = MagpieTab.Routing.takeIf { "phone" in name }) {
            MagpieRoutingView(groups, MagpieLoad(decisions), openGroups = setOf("alpha"), expandDecisions = true)
        }
        assertTrue(file.length() > 1000, "nothing drawn to $file")
    }

    @Test fun phoneLight() = draw("routing-phone-light", 360, 5200, dark = false)

    @Test fun phoneDark() = draw("routing-phone-dark", 360, 5200, dark = true)

    @Test fun desktop() = draw("routing-desktop", 1100, 3600, dark = false)

    @Test
    fun loadingAndFailedDecisions() {
        val file = magpieLunaSnapshot("routing-phone-partial", heightDp = 1400) {
            MagpieRoutingView(
                MagpieApi.parseReply("""{"groups": [], "period": "7d"}""").decodeMagpie(),
                MagpieLoad(error = "Magpie didn’t answer."),
                notes = listOf("groups: timed out"),
            )
        }
        assertTrue(file.length() > 1000, "nothing drawn to $file")
    }
}
