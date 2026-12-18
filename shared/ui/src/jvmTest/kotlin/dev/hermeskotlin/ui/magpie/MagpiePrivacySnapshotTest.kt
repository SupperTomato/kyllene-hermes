package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.PrivacyAction
import dev.hermeskotlin.core.magpie.PrivacyApp
import dev.hermeskotlin.core.magpie.PrivacyClient
import dev.hermeskotlin.core.magpie.PrivacyDay
import dev.hermeskotlin.core.magpie.PrivacyFoundBy
import dev.hermeskotlin.core.magpie.PrivacyGridDay
import dev.hermeskotlin.core.magpie.PrivacyImages
import dev.hermeskotlin.core.magpie.PrivacyKind
import dev.hermeskotlin.core.magpie.PrivacyModel
import dev.hermeskotlin.core.magpie.PrivacyMore
import dev.hermeskotlin.core.magpie.PrivacyPeak
import dev.hermeskotlin.core.magpie.PrivacyPrevious
import dev.hermeskotlin.core.magpie.PrivacyProvider
import dev.hermeskotlin.core.magpie.PrivacyRange
import dev.hermeskotlin.core.magpie.PrivacyReply
import dev.hermeskotlin.core.magpie.PrivacySetup
import dev.hermeskotlin.core.magpie.PrivacyTotals
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws the Privacy tab from made-up data, on a phone (light and dark) and a desktop window. */
class MagpiePrivacySnapshotTest {

    private val days = (10..16).map { "2026-12-$it" }
    private val daily = listOf(120L, 340, 90, 510, 260, 180, 75)

    private val reply = PrivacyReply(
        since = "2026-11-01",
        hermesClient = "OpenAI",
        setup = PrivacySetup(
            secrets = true,
            personal = true,
            model = PrivacyModel(on = true, name = "model-a", auto = true, device = "gpu"),
            words = 3,
            allow = 1,
            actions = listOf(PrivacyAction("API key", "block")),
            images = PrivacyImages(on = true, reader = "reader-a"),
        ),
        dashboardUrl = "https://magpie.example.test",
        totals = PrivacyTotals(n = daily.sum(), distinct = 142, requests = 820, putBack = 1210, notPutBack = 42, blocked = 3),
        series = days.mapIndexed { i, d -> PrivacyDay(d, requests = 100L + i * 5, n = daily[i], distinct = daily[i] / 9) },
        hours = List(24) { h -> if (h in 8..20) (h * 7L) % 50 + 10 else 0L },
        kinds = listOf(
            PrivacyKind("PERSON", "Person", 620, 40),
            PrivacyKind("API_KEY", "API key", 310, 4, secret = true),
            PrivacyKind("EMAIL", "E-mail", 180, 22),
            PrivacyKind("ADDRESS", "Address", 140, 18),
            PrivacyKind("PHONE", "Phone", 140, 30),
            PrivacyKind("TOKEN", "Token", 120, 9, secret = true),
            PrivacyKind("IBAN", "IBAN", 40, 3, secret = true),
            PrivacyKind("MAC", "MAC", 15, 2),
            PrivacyKind("SERIAL", "Serial", 10, 1),
        ),
        clients = listOf(PrivacyClient("OpenAI", 900, true), PrivacyClient("app-b", 500), PrivacyClient("app-c", 175)),
        providers = (1..9).map { PrivacyProvider("provider-$it", 700L / it) },
        by = PrivacyFoundBy(known = 60, model = 52, rule = 30),
        fetchedAt = "2026-12-16T10:00:00Z",
    )

    private val more = PrivacyMore(
        coveredDays = 7,
        grid = listOf(PrivacyGridDay("2026-12-09", emptyList(), known = false)) + days.mapIndexed { i, d ->
            PrivacyGridDay(d, List(24) { h -> if (h in 7..22) ((h * 13L + i * 29) % 40) else 0L }, known = true)
        },
        previous = PrivacyPrevious(n = 1300, notPutBack = 30, agents = mapOf("OpenAI" to 820), daysCovered = 7),
        apps = listOf(
            PrivacyApp("OpenAI", 900, 820, listOf(100, 200, 50, 250, 150, 100, 50), looked = 400, masked = 180, rules = 4, hermes = true),
            PrivacyApp("app-b", 500, 0, listOf(20, 100, 30, 200, 80, 50, 20), looked = 210, masked = 120),
            PrivacyApp("app-c", 175, null, listOf(0, 40, 10, 60, 30, 30, 5), looked = 90, masked = 12, rules = 1),
        ),
        peak = PrivacyPeak("2026-12-13", 15, 39),
    )

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("privacy-phone-light", heightDp = 3000, page = MagpieTab.Privacy) { MagpiePrivacyView(reply, more, PrivacyRange.Week, hourNow = 11) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("privacy-phone-dark", heightDp = 3000, dark = true, page = MagpieTab.Privacy) { MagpiePrivacyView(reply, more, PrivacyRange.Week, hourNow = 11) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("privacy-desktop", widthDp = 1100, heightDp = 2400) { MagpiePrivacyView(reply, more, PrivacyRange.Week, hourNow = 11) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun withoutTheGrid() {
        val file = magpieLunaSnapshot("privacy-phone-summary-only", heightDp = 3300) {
            MagpiePrivacyView(reply.copy(setup = PrivacySetup()), null, PrivacyRange.Month, moreError = "timed out")
        }
        assertTrue(file.length() > 1000)
    }
}
