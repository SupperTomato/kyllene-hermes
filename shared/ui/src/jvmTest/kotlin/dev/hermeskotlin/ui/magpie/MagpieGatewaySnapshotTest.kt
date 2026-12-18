package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.MagpieGatewayAccessReply
import dev.hermeskotlin.core.magpie.MagpieGatewayKeyReply
import dev.hermeskotlin.core.magpie.MagpieGatewayStatusReply
import dev.hermeskotlin.core.magpie.MagpieGatewayTotalsReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

/** The Gateway tab drawn from made-up replies, phone light and dark and a desktop window. */
@OptIn(ExperimentalTime::class)
class MagpieGatewaySnapshotTest {

    private val status: MagpieGatewayStatusReply = MagpieApi.parseReply(
        """
        {
          "dashboard_url": "http://magpie.example:3000", "up": true, "latency_ms": 4,
          "server": {"name": "magpie", "version": "1.2.3", "models": 458, "apis": 38, "hub": true},
          "hub": {"servers": 9, "names": ["Search", "Files", "Notes"]},
          "load": {"in_flight": 2, "tools": 1, "waiting": 0},
          "today": {"calls": 9117, "errors": 3, "cost": 932.10, "tokens": 1546506660},
          "api": {"host": "magpie.example", "port": 3001},
          "update": {"current": "1.2.3", "latest": "1.2.4", "channel": "daily", "available": true},
          "vendors": [{"vendor": "acme", "name": "Acme", "level": "ok", "page": "https://status.acme.example"},
                      {"vendor": "beta", "name": "Beta AI", "level": "minor", "page": "https://status.beta.example"}],
          "vendors_watched": 3,
          "gateway": {"address": {"host": "localhost", "port": 3001}, "mode": true, "served": 367, "agents": 16},
          "settings": {"lan": true, "auto_restart": true, "update_every_min": 360, "masking": true, "masking_personal": true,
                       "masking_model": false, "keep_awake": true, "session_reads": false, "currency": "usd"},
          "dashboard": {"host": "magpie.example", "port": 3000},
          "checks": [
            {"id": "server", "tone": "good", "title": "Magpie answers", "detail": "in 4 ms"},
            {"id": "sync", "tone": "warn", "title": "Usage sync is behind", "detail": "The last sync finished 3 hours ago; usage numbers may lag.", "view": "settings", "alert": "info"},
            {"id": "update", "tone": "good", "title": "Magpie is up to date"},
            {"id": "voice", "tone": "bad", "title": "A voice provider fails", "detail": "Speech requests to one provider failed 5 times today.", "view": "voice", "alert": "warn"},
            {"id": "vendors", "tone": "info", "title": "A provider reports minor issues", "detail": "Beta AI: minor", "url": "https://status.beta.example"},
            {"id": "hub", "tone": "good", "title": "MCP hub answers", "detail": "9 servers"}
          ]
        }
        """.trimIndent(),
    ).decodeMagpie()

    private val totals: MagpieGatewayTotalsReply = MagpieApi.parseReply(
        """{"totals": {"calls": 194150, "cost": 12521.18, "tokens": 20947986892, "errors": 1010, "clients": 29, "keys": 11, "providers": 73, "models": 534},
            "clients": [], "keys": [{"hermes": true, "calls": 4023, "errors": 3, "cost": 391.17}]}""",
    ).decodeMagpie()

    private val key: MagpieGatewayKeyReply = MagpieApi.parseReply(
        """
        {"key": {"name": "agent-key", "exact": true, "shared": false, "client": "", "read_only": false, "version": "1.2.3", "models": 458,
          "tiers": [{"tier": "small", "provider": "acme", "model": "model-a-mini"}, {"tier": "medium", "provider": "acme", "model": "model-a"},
                    {"tier": "large", "provider": "acme", "model": "model-a-max"}],
          "top_models": [
            {"id": "model-a", "calls": 3072, "tokens": 776536319, "cost": 350.39},
            {"id": "model-b-long-model-name-preview", "calls": 420, "tokens": 20000000, "cost": 24.1},
            {"id": "model-c", "calls": 230, "cost": 9.2}, {"id": "model-d", "calls": 120, "cost": 4.4},
            {"id": "model-e", "calls": 80, "cost": 2.0}, {"id": "model-f", "calls": 60, "cost": 0.8}, {"id": "model-g", "calls": 41, "cost": 0.3}],
          "usage": {"today": {"calls": 4005, "errors": 3, "tokens": 816817759, "cost": 391.16},
                    "7d": {"calls": 4005, "errors": 3, "tokens": 816817759, "cost": 391.16},
                    "30d": {"calls": 4023, "errors": 3, "tokens": 817023621, "cost": 391.17}},
          "spend": {"today": {"calls": 4005, "tokens": 21490121, "cost": 391.16}, "month": {"calls": 4005, "tokens": 21490121, "cost": 391.16},
                    "total": {"calls": 7728, "tokens": 28408375, "cost": 400.26}},
          "rate_limited": false, "self_service_url": "http://magpie.example:3001/me"}}
        """.trimIndent(),
    ).decodeMagpie()

    private val access: MagpieGatewayAccessReply = MagpieApi.parseReply(
        """{"found": true,
            "models": {"mode": "all", "reachable": 663, "groups": 91, "providers": 61, "picked": []},
            "accounts": {"mode": "all", "total": 72, "providers": 60, "held": [], "kept_out": []},
            "mcp": {"mode": "all", "servers": 21, "tools": 70, "picked": []},
            "kinds": "chat", "quotas": false, "read_only": false,
            "limits": [{"period": "month", "days": 30, "cost": 500.0, "tokens": null}], "concurrency": 8, "sessions": null, "expires": ""}""",
    ).decodeMagpie()

    private fun draw(name: String, width: Int, height: Int, dark: Boolean) {
        val file = magpieLunaSnapshot(name, widthDp = width, heightDp = height, dark = dark, page = MagpieTab.Gateway.takeIf { "phone" in name }) {
            MagpieGatewayView(
                status = MagpieLoad(status, fetchedAt = (Clock.System.now() - 2.minutes).toString()),
                totals = MagpieLoad(totals),
                key = MagpieLoad(key),
                access = MagpieLoad(access),
            )
        }
        assertTrue(file.length() > 1000, "nothing drawn to $file")
    }

    @Test fun phoneLight() = draw("gateway-phone-light", 360, 3600, dark = false)

    @Test fun phoneDark() = draw("gateway-phone-dark", 360, 3600, dark = true)

    @Test fun desktop() = draw("gateway-desktop", 1100, 2000, dark = false)

    @Test
    fun sharedKeyAndFailures() {
        val shared: MagpieGatewayKeyReply = MagpieApi.parseReply(
            """{"key": {"name": "team-key", "exact": false, "shared": true, "client": "agent-client", "rate_limited": true, "read_only": true,
                "usage": {"today": {"calls": 0}, "30d": {"calls": 12, "tokens": 3000, "cost": 0.42}}, "top_models": []}}""",
        ).decodeMagpie()
        val file = magpieLunaSnapshot("gateway-phone-failures", heightDp = 1600) {
            MagpieGatewayView(
                status = MagpieLoad(error = "Magpie didn’t answer."),
                totals = MagpieLoad(notes = listOf("clients and keys: timed out")),
                key = MagpieLoad(shared),
                access = MagpieLoad(MagpieApi.parseReply("""{"found": false, "errors": ["key-access: 404"]}""").decodeMagpie(), notes = listOf("key-access: 404")),
            )
        }
        assertTrue(file.length() > 1000, "nothing drawn to $file")
    }
}
