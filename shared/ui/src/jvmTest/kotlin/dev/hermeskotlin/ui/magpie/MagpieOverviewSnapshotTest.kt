package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.LiveHealthReply
import dev.hermeskotlin.core.magpie.LiveReply
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.OverviewKeyReply
import dev.hermeskotlin.core.magpie.OverviewReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.magpie.overviewEpochMs
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Overview tab drawn from synthetic replies, phone light and dark and a desktop window. */
class MagpieOverviewSnapshotTest {

    private val now = overviewEpochMs(FETCHED)!!

    private fun summary(text: String): OverviewReply = MagpieApi.parseReply(text).let { it.decodeMagpie<OverviewReply>().copy(errors = it.magpieErrors) }

    private val reply = summary(overviewSample())
    private val health = MagpieApi.parseReply(healthSample()).decodeMagpie<LiveHealthReply>()
    private val live = MagpieApi.parseReply(liveStripSample()).decodeMagpie<LiveReply>()
    private val key = MagpieApi.parseReply(keySample()).decodeMagpie<OverviewKeyReply>().key

    @Test
    fun phoneViewport() {
        val longLabels = live.copy(hermes = live.hermes.copy(inflight = live.hermes.inflight.map {
            it.copy(model = "Aurora Multilingual Reasoning Preview 2026-12")
        }))
        magpieLunaPhoneSnapshots(MagpieTab.Overview) { MagpieOverviewView(reply, health, longLabels, key, nowMs = now) }
    }

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("overview-phone-light", heightDp = 3900, page = MagpieTab.Overview) { MagpieOverviewView(reply, health, live, key, nowMs = now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("overview-phone-dark", heightDp = 3900, dark = true, page = MagpieTab.Overview) { MagpieOverviewView(reply, health, live, key, nowMs = now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("overview-desktop", widthDp = 1100, heightDp = 2300) { MagpieOverviewView(reply, health, live, key, nowMs = now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneWithoutTraffic() {
        val bare = summary(
            """{"schema":4,"fetched_at":"$FETCHED","errors":["requests: timed out"],"magpie":{"online":true,"version":"1.0"},
               "hermes":null,"section_errors":{"requests":"timed out"},"accounts":[]}""",
        )
        val healthy = MagpieApi.parseReply(
            """{"days":7,"hermes":{"calls":420,"series":[${(1..7).joinToString(",") { """{"label":"Dec ${9 + it}","calls":${40 + it * 7}}""" }}]},
               "gateway":{"calls":1200,"errors":0}}""",
        ).decodeMagpie<LiveHealthReply>()
        val file = magpieLunaSnapshot("overview-phone-bare", heightDp = 1500) { MagpieOverviewView(bare, healthy, null, null, nowMs = now) }
        assertTrue(file.length() > 1000)
    }

    private companion object {
        const val FETCHED = "2026-12-16T18:00:00Z"

        fun overviewSample(): String {
            val models = listOf("model-a" to "Model A", "model-b" to "Model B", "model-c" to "Model C")
            val series = (0 until 30).joinToString(",") { i ->
                val calls = if (i < 4) 0 else 60 + (i * 37 % 50) + i * 3
                val errors = if (i % 9 == 0 && calls > 0) 3 else 0
                """{"time":"2026-11-${(i + 17).coerceAtMost(30)}","label":"${if (i < 14) "Nov ${17 + i}" else "Dec ${i - 13}"}","calls":$calls,"errors":$errors,
                   "input":${calls * 20},"output":${calls * 900},"cache_read":${calls * 40000},"cache_write":${calls * 300},"reasoning":${calls * 200},
                   "cost":${calls * 0.09},"cache_hit":${if (calls > 0) 0.97 else null},"ttft_ms":${if (calls > 0) 3800 + i * 40 else null},"tps":${if (calls > 0) 110 + i else null}}"""
            }
            val stackDays = (0 until 30).joinToString(",") { i ->
                val calls = if (i < 4) 0 else 60 + (i * 37 % 50) + i * 3
                if (calls == 0) "{}" else {
                    val a = calls * 6 / 10
                    val b = calls * 3 / 10
                    val c = calls - a - b
                    """{"model-a":[$a,${a * 41000},${a * 0.1}],"model-b":[$b,${b * 30000},${b * 0.07}],"__other__":[$c,${c * 20000},${c * 0.02}]}"""
                }
            }
            val recent = listOf(
                Triple("model-a", 200, "high"), Triple("model-b", 200, ""), Triple("model-a", 429, "medium"),
                Triple("model-c", 200, ""), Triple("model-a", 200, "high"), Triple("model-b", 200, "low"),
            ).mapIndexed { i, (m, status, effort) ->
                """{"id":"r$i","t":"2026-12-16T17:${(59 - i * 4).toString().padStart(2, '0')}:00Z","model":"$m","model_name":"${models.first { it.first == m }.second}",
                   "in":${12 + i},"out":${900 + i * 130},"cache_read":${480_000 - i * 9000},"cache_write":${3000 + i},"effort":"$effort","ms":${8000 + i * 1500},
                   "status":$status,"cost":${0.12 + i * 0.01},"served_by":"${if (i % 2 == 0) "Acme" else "Beta Cloud"}","access":"${if (i % 2 == 0) "subscription" else "key"}"}"""
            }.joinToString(",")
            return """
                {"schema":4,"fetched_at":"$FETCHED","errors":[],
                 "settings":{"model":"model-a","client":"hermes"},
                 "identity":{"key_name":"acme-key","client":"hermes","exact":true,"shared":false},
                 "scope":{"id":"hermes","kind":"hermes","label":"Hermes"},
                 "magpie":{"online":true,"version":"0.42.1","models":120,"apis":12,"mcp_servers":[{"name":"files"},{"name":"search"},{"name":"notes"}]},
                 "inventory":{"total":14,"on":12},
                 "accounts":[
                   {"id":"a1","provider":"acme","name":"Acme","plan":"Pro","user":"sam…","serving":true,"hermes":true,
                    "read_at":"2026-12-16T17:52:00Z","last_served_at":"2026-12-16T17:59:00Z",
                    "windows":[{"name":"5 hours","used":42,"resets_at":"2026-12-16T20:10:00Z","routed_calls":312},
                               {"name":"Weekly","used":86,"resets_at":"2026-12-19T09:00:00Z","routed_calls":2140},
                               {"name":"Bonus credits","used":5,"aside":true}]},
                   {"id":"a2","provider":"beta","name":"Beta Cloud","plan":"Team","user":"kim…","windows":[{"name":"Daily","used":97,"resets_at":"2026-12-17T00:00:00Z"}]},
                   {"id":"a3","provider":"gamma","name":"Gamma","plan":"","windows":[{"name":"Monthly","used":23,"stale":true,"resets_at":"2027-01-01T00:00:00Z"}]},
                   {"id":"a4","provider":"delta","name":"Delta","plan":"Free","error":"token expired","windows":[]}
                 ],
                 "hermes":{"period":"30d","key_name":"acme-key",
                   "totals":{"calls":3240,"errors":27,"retried":11,"input":64800,"output":2916000,"cache_read":129600000,"cache_write":972000,"reasoning":648000,
                             "cost":291.6,"ttft_ms":4380,"tps":124.6,"error_rate":0.0083},
                   "series":[$series],
                   "stack":{"model":{"keys":[{"id":"model-a","name":"Model A"},{"id":"model-b","name":"Model B"},{"id":"__other__","name":"Other"}],"days":[$stackDays]}},
                   "by_model":[{"model":"model-a","name":"Model A","calls":1950,"cost":201.4,"tokens":80000000},{"model":"model-b","name":"Model B","calls":970,"cost":71.1,"tokens":31000000},
                               {"model":"model-c","name":"Model C","calls":310,"cost":18.9,"tokens":9000000},{"model":"model-d","name":"Model D","calls":10,"cost":0.2,"tokens":90000}],
                   "recent":[$recent]},
                 "model":{"id":"model-a","name":"Model A","context":1000000,"max_output":128000,"price":{"prompt":4,"completion":20,"cache_read":0.2,"cache_write":5}},
                 "section_errors":{}}
            """.trimIndent()
        }

        fun healthSample(): String {
            val series = (1..7).joinToString(",") { i ->
                """{"label":"Dec ${9 + i}","calls":${400 + i * 30},"errors":${if (i == 3) 4 else if (i == 6) 1 else 0},"retried":${if (i % 2 == 0) 2 else 0},"canceled":${i % 3},"loops":0}"""
            }
            return """{"days":7,"hermes":{"calls":3200,"errors":5,"retried":6,"canceled":7,"loops":0,"error_rate":0.0016,"retry_rate":0.0019,"cancel_rate":0.0022,"loop_rate":0,
                       "series":[$series]},
                       "gateway":{"calls":41000,"errors":210,"retried":240,"canceled":150,"loops":14,"error_rate":0.0051},"apps":[]}"""
        }

        fun liveStripSample(): String = """
            {"fetched_at":"$FETCHED","configured":true,
             "hermes":{"count":2,"inflight":[
               {"id":"i1","phase":"thinking","elapsed_ms":95000,"model":"Model A","match":"chat","chat":"c1"},
               {"id":"i2","phase":"answering","elapsed_ms":21000,"model":"Model B","ttft_ms":2400,"match":"chat","chat":"c2",
                "speed":{"live":true,"rated":true,"now":131.2,"avg":118,"peak":160,"output":1400,"curve":[90,120,131]}}]},
             "gateway":{"inflight":5,"waiting":1,"tools":2},"limit":{"known":true,"limited":false},
             "loops":{"now":false,"chats":[]}}
        """.trimIndent()

        fun keySample(): String = """
            {"key":{"name":"acme-key","exact":true,"shared":false,"rate_limited":false,
              "tiers":[{"tier":"fast","provider":"Acme","model":"Model B"},{"tier":"smart","provider":"Acme","model":"Model A"},{"tier":"cheap","provider":"Beta Cloud","model":"Model C"}],
              "usage":{"today":{"calls":214,"errors":1,"tokens":9100000,"cost":18.4},"7d":{"calls":1500},"30d":{"calls":3240,"errors":27,"tokens":133000000,"cost":291.6}}}}
        """.trimIndent()
    }
}
