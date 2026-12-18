package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.QuotasCardsReply
import dev.hermeskotlin.core.magpie.QuotasHistoryReply
import dev.hermeskotlin.core.magpie.QuotasSummary
import dev.hermeskotlin.core.magpie.QuotasUseResetReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertTrue

/** Synthetic Quotas replies shaped like the plugin's, around [now]. */
internal object QuotasSamples {
    val now: Long = System.currentTimeMillis()
    private const val H = 3_600_000L
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()
    private val s = now / 1000

    val summary: QuotasSummary = MagpieApi.parseReply(
        """
        {"accounts":[
          {"id":"acme/a1","provider":"acme","name":"Acme","plan":"Pro","kind":"subscription","user":"ab…","serving":true,"hermes":true,
           "read_at":"${iso(now - 60_000)}","last_served_at":"${iso(now - 120_000)}",
           "windows":[
             {"name":"5 hours","used":42.5,"resets_at":"${iso(now + 2 * H)}","display":"","stale":false},
             {"name":"Weekly","used":86,"resets_at":"${iso(now + 70 * H)}","display":""},
             {"name":"model-a cap","used":12,"resets_at":"${iso(now + 3 * H)}","aside":true},
             {"name":"Credits","display":"120 credits left","text":true}
           ]},
          {"id":"acme/a2","provider":"acme","name":"Acme","plan":"Team","kind":"subscription","user":"cd…",
           "last_served_at":"${iso(now - 5 * H)}",
           "windows":[{"name":"5 hours","used":7,"resets_at":"${iso(now + 4 * H)}"},{"name":"Weekly","used":31,"resets_at":"${iso(now + 100 * H)}"}]},
          {"id":"bolt/k1","provider":"bolt","name":"Bolt","kind":"balance","balance":"$4.20 left · 2 top-ups","windows":[],"read_at":"${iso(now - 20 * 60_000)}"},
          {"id":"cove/x","provider":"cove","name":"Cove","plan":"Plus","kind":"subscription","user":"ef…","error":"Signed out: sign in again in Magpie",
           "windows":[{"name":"Daily","used":100,"resets_at":"${iso(now + 9 * H)}","stale":true}]},
          {"id":"dune/u","provider":"dune","name":"Dune","plan":"Max","kind":"plan","user":"gh…","resets":3,"resets_used":1,
           "windows":[{"name":"Monthly","unlimited":true},{"name":"Daily","used":64,"resets_at":"${iso(now + 20 * H)}"}]}
        ],"inventory":{"total":9,"on":7,"providers":[{"provider":"acme"},{"provider":"bolt"},{"provider":"cove"},{"provider":"dune"}]}}
        """.trimIndent(),
    ).decodeMagpie()

    val cards: QuotasCardsReply = MagpieApi.parseReply(
        """
        {"accounts":[
          {"id":"acme/a1","windows":[
            {"name":"5 hours","elapsed":60.0,"pace":-17,"forecast":{"kind":"lasts"},"size":{"tokens":2400000,"cost":6.3,"priced":true},
             "routed":{"calls":184,"tokens":1250000,"this_window":true}},
            {"name":"Weekly","elapsed":58.0,"pace":28,"forecast":{"kind":"runs_out","runs_out_at":"${iso(now + 22 * H)}"}},
            {"name":"model-a cap","aside":true}],
           "resets":{"count":2,"until":"${iso(now + 50 * H)}","each":[{"id":"h1","n":1,"until":"${iso(now + 50 * H)}"},{"id":"h2","n":2}],
                     "usable":true,"last_used":{"at":"${iso(now - 80 * H)}","why":"by hand"}}},
          {"id":"acme/a2","windows":[{"name":"5 hours","elapsed":20.0,"pace":-13,"forecast":{"kind":"lasts"}},{"name":"Weekly","elapsed":40,"pace":-9}]},
          {"id":"cove/x","windows":[{"name":"Daily","elapsed":62,"pace":35,"forecast":{"kind":"used_up"}}]}
        ],"totals":{"over_pace":2,"runs_out":1,"reset_cards":2}}
        """.trimIndent(),
    ).decodeMagpie()

    private fun series(from: Double, to: Double, n: Int, startS: Long, stepS: Long): String =
        (0 until n).joinToString(",") { i -> "[${startS + i * stepS},${from + (to - from) * i / (n - 1)}]" }

    val history: QuotasHistoryReply = MagpieApi.parseReply(
        """
        {"days":7,"start":${s - 7 * 86400},"now":$s,"idle_accounts":3,"accounts":[
          {"id":"acme/a1","name":"Acme","plan":"Pro","user":"ab…","windows":[
            {"name":"Weekly","points":[${series(0.0, 55.0, 20, s - 7 * 86400, 9000)},${series(5.0, 86.0, 30, s - 4 * 86400, 11500)}],"peak":86,
             "resets":[${s - 4 * 86400}],"current":{"reset":${s + 70 * 3600},"used":86,"at":${s - 600},"projected":131,"runs_out_at":${s + 22 * 3600}}},
            {"name":"5 hours","points":[${series(0.0, 42.5, 25, s - 6 * 86400, 20000)}],"peak":60,"resets":[],
             "current":{"reset":${s + 2 * 3600},"used":42.5,"at":${s - 300},"projected":70}}
          ]},
          {"id":"cove/x","name":"Cove","plan":"Plus","user":"ef…","windows":[{"name":"Daily","points":[${series(10.0, 97.0, 30, s - 6 * 86400, 17000)}],"peak":97,"resets":[],
            "current":{"reset":${s + 9 * 3600},"used":97,"at":${s - 900},"projected":160,"runs_out_at":${s + 3600}}}]},
          {"id":"acme/a2","name":"Acme","plan":"Team","user":"cd…","windows":[{"name":"Weekly","points":[${series(2.0, 31.0, 25, s - 6 * 86400, 20000)}],"peak":31,"resets":[],"current":null}]}
        ]}
        """.trimIndent(),
    ).decodeMagpie()
}

class MagpieQuotasSnapshotTest {

    @androidx.compose.runtime.Composable
    private fun View() = MagpieQuotasView(
        summary = QuotasSamples.summary,
        cards = QuotasSamples.cards,
        history = QuotasSamples.history,
        historyDays = 7,
        onHistoryDays = {},
        nowMs = QuotasSamples.now,
        notes = listOf("quota cards: timed out"),
        fetchedAt = Instant.ofEpochMilli(QuotasSamples.now - 90_000).toString(),
        onUseReset = { _, _, _ -> QuotasUseResetReply(true, "reset", "done") },
    )

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("quotas-phone-light", heightDp = 3000, page = MagpieTab.Quotas) { View() }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("quotas-phone-dark", heightDp = 3000, dark = true, page = MagpieTab.Quotas) { View() }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("quotas-desktop", widthDp = 1100, heightDp = 2200) { View() }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun stillReading() {
        val file = magpieLunaSnapshot("quotas-phone-loading", heightDp = 1200) {
            MagpieQuotasView(QuotasSamples.summary, null, null, 1, {}, QuotasSamples.now, historyError = "quota history: timed out")
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun resetDialog() {
        val a = QuotasSamples.summary.accounts.first()
        val resets = QuotasSamples.cards.accounts.first().resets!!
        val file = magpieLunaSnapshot("quotas-reset-dialog", heightDp = 800) {
            QuotasResetDialog(true, a, resets, QuotasSamples.now, onDismiss = {}, onUseReset = { _, _, _ -> QuotasUseResetReply() })
        }
        assertTrue(file.length() > 1000)
    }
}
