package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.ProvidersDetail
import dev.hermeskotlin.core.magpie.ProvidersIconsReply
import dev.hermeskotlin.core.magpie.ProvidersReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.providersItem
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertTrue

/** Synthetic Providers replies shaped like the plugin's. */
internal object ProvidersSamples {
    private val now = System.currentTimeMillis()
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

    val reply: ProvidersReply = MagpieApi.parseReply(
        """
        {"dashboard_url":"http://magpie.example","scope":{"label":"Hermes · test","exact":true},
         "totals":{"providers":6,"on":5,"off":1,"accounts":9,"accounts_on":7,"keys":3,"sign_ins":6,"serving":2,"in_flight":3,"waiting":1,
                   "models":48,"media":6,"hermes_calls":1240,"hermes_cost":12.5,"gateway_calls":9120,"gateway_cost":83.1,"gateway_errors":310,
                   "kinds":{"subscription":3,"key":1,"local":1,"free":1},"available":2},
         "vendors":[{"name":"Acme","level":"ok"},{"name":"Bolt","level":"degraded"}],
         "providers":[
           {"id":"acme","name":"Acme","icon":"acme","kind":"subscription","billing":"Plan","plan":"Pro","user":"ab…",
            "quota_n":2,"models":{"chat":12,"image":2},"model_ids":["model-a","model-b","model-c"],
            "speed":{"ttft_ms":820.0,"tps":64.0},"gateway":{"calls":5200,"errors":52,"tokens":9000000,"cost":40.2},
            "hermes":{"calls":900,"errors":3,"tokens":1200000,"cost":8.1},"worst":{"name":"Weekly","used":86.0,"resets_at":"${iso(now + 70 * 3_600_000L)}","account":"ab…"},
            "serving":true,"live":2,"busy":2,"waiting":1,"sticky":true},
           {"id":"bolt","name":"Bolt Cloud","icon":"bolt","kind":"key","billing":"Pay as you go","host":"api.bolt.example",
            "problems":[{"tone":"bad","text":"The API key was refused (401): check it in Magpie"}],"balance":"$0.00","models":{"chat":20},
            "gateway":{"calls":2100,"errors":240,"tokens":3000000,"cost":30.0}},
           {"id":"cove","name":"Cove","kind":"local","bridge":true,"models":{"chat":4,"embedding":2},"hermes":{"calls":340,"errors":0},
            "gateway":{"calls":1700,"errors":3},"speed":{"ttft_ms":2400.0,"tps":18.0},"serving":true,"live":1,"busy":1},
           {"id":"dune","name":"dune-ai","kind":"subscription","plan":"Max","user":"gh…","models":{"chat":8},"balance":"1,200 credits","balance_more":1,
            "gateway":{"calls":120,"errors":18}},
           {"id":"echo","name":"Echo Free","kind":"free","models":{"chat":4}},
           {"id":"fern","name":"Fern","kind":"subscription","off":true,"signed_out":true,"user":"zz…","models":{"none":1}}
         ],
         "available":[{"id":"glow","name":"Glow","signed_in":true,"models":3},{"id":"hush","name":"Hush AI","signed_in":false}]}
        """.trimIndent(),
    ).decodeMagpie()

    val icons: ProvidersIconsReply = MagpieApi.parseReply(
        """
        {"icons":{
          "acme":{"vb":"0 0 24 24","els":[{"t":"path","a":{"d":"M12 2 L22 20 H2 Z M12 8 L7 17 H17 Z","fill-rule":"evenodd"}}]},
          "bolt":{"vb":"0 0 64 64","bg":true,"els":[{"t":"rect","a":{"width":"64","height":"64","rx":"14"}},{"t":"circle","a":{"cx":"32","cy":"32","r":"14"}},
                   {"t":"path","a":{"d":"M10 54 L54 10","stroke":"1","stroke-width":"6","fill":"none","stroke-linecap":"round"}}]}
        }}
        """.trimIndent(),
    ).decodeMagpie()

    val detail: ProvidersDetail = MagpieApi.parseReply(
        """
        {"id":"acme","accounts":[{"label":"ab…","on":true,"plan":"Pro"},{"label":"cd…","on":false,"plan":"Team"}],
         "quotas":[
           {"label":"ab…","plan":"Pro","serving":true,"last_served_at":"${iso(now - 60_000)}",
            "windows":[{"name":"5 hours","used":42.0,"resets_at":"${iso(now + 7_200_000)}"},{"name":"Weekly","used":86.0,"resets_at":"${iso(now + 70 * 3_600_000L)}"}]},
           {"label":"cd…","plan":"Team","error":"Signed out","balance":"$3.10 · 40 credits"}
         ],
         "lanes":[{"busy":2,"waiting":1,"limit":4}],"vendor":{"name":"Acme","level":"ok"},
         "last_served_at":"${iso(now - 60_000)}","models_fetched_at":"${iso(now - 3_600_000)}",
         "recent_errors":[
           {"t":"${iso(now - 600_000)}","status":429,"model":"model-a","text":"Rate limited by the vendor","app":"app-x"},
           {"t":"${iso(now - 1_200_000)}","status":429,"model":"model-b","text":"Rate limited by the vendor","app":"app-x"},
           {"t":"${iso(now - 7_200_000)}","status":"timeout","model":"model-a","text":""}
         ]}
        """.trimIndent(),
    ).decodeMagpie()
}

class MagpieProvidersSnapshotTest {

    @androidx.compose.runtime.Composable
    private fun View() = MagpieProvidersView(ProvidersSamples.reply, ProvidersSamples.icons.icons, fetchedAt = Instant.now().minusSeconds(40).toString())

    @Test
    fun phoneLight() {
        assertTrue(magpieLunaSnapshot("providers-phone-light", heightDp = 3200, page = MagpieTab.Providers) { View() }.length() > 1000)
    }

    @Test
    fun phoneDark() {
        assertTrue(magpieLunaSnapshot("providers-phone-dark", heightDp = 3200, dark = true, page = MagpieTab.Providers) { View() }.length() > 1000)
    }

    @Test
    fun desktop() {
        assertTrue(magpieLunaSnapshot("providers-desktop", widthDp = 1100, heightDp = 2000) { View() }.length() > 1000)
    }

    @Test
    fun detail() {
        val p = ProvidersSamples.reply.providers.first()
        val file = magpieLunaSnapshot("providers-detail-phone", heightDp = 1500) {
            Box(Modifier.padding(16.dp)) {
                MagpieProvidersDetailView(p.providersItem(), ProvidersSamples.icons.icons["acme"], ProvidersSamples.detail, null, ProvidersSamples.reply.dashboardUrl)
            }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun detailDark() {
        val p = ProvidersSamples.reply.providers[1]
        val file = magpieLunaSnapshot("providers-detail-dark", heightDp = 1100, dark = true) {
            Box(Modifier.padding(16.dp)) {
                MagpieProvidersDetailView(p.providersItem(), ProvidersSamples.icons.icons["bolt"], null, "provider: timed out", "")
            }
        }
        assertTrue(file.length() > 1000)
    }
}
