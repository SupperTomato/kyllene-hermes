package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.LiveHealthReply
import dev.hermeskotlin.core.magpie.LiveReply
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.overviewEpochMs
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Live tab drawn from synthetic replies: busy (phone light, dark, desktop) and idle. */
class MagpieLiveSnapshotTest {

    private val now = overviewEpochMs(FETCHED)!! + 2_000

    private val busy = MagpieApi.parseReply(busySample()).decodeMagpie<LiveReply>()
    private val health = MagpieApi.parseReply(healthSample()).decodeMagpie<LiveHealthReply>()

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("live-phone-light", heightDp = 4000, page = MagpieTab.Live) { MagpieLiveView(busy, health, now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("live-phone-dark", heightDp = 4000, dark = true, page = MagpieTab.Live) {
            MagpieLiveView(busy, health, now, controls = MagpieLiveControls(others = true, wholeGateway = true))
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("live-desktop", widthDp = 1100, heightDp = 2600) { MagpieLiveView(busy, health, now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneIdle() {
        val idle = MagpieApi.parseReply(
            """{"fetched_at":"$FETCHED","configured":true,"gateway":{"inflight":0,"waiting":0,"tools":0},"limit":{"known":true,"limited":false,"key_name":"acme-key"},
               "hour":{"since":"2026-12-16T17:00:00Z","hermes":{"calls":12},"gateway":{"calls":40}},"samples":[]}""",
        ).decodeMagpie<LiveReply>()
        val clean = MagpieApi.parseReply(
            """{"days":7,"hermes":{"calls":300,"series":[{"label":"Dec 15","calls":150},{"label":"Dec 16","calls":150}]},
               "gateway":{"calls":900,"errors":2,"error_rate":0.0022},"apps":[]}""",
        ).decodeMagpie<LiveHealthReply>()
        val file = magpieLunaSnapshot("live-phone-idle", heightDp = 2200) { MagpieLiveView(idle, clean, now) }
        assertTrue(file.length() > 1000)
    }

    private companion object {
        const val FETCHED = "2026-12-16T18:00:00Z"
        val at = overviewEpochMs(FETCHED)!!

        fun busySample(): String {
            val samples = (0 until 60).joinToString(",") { i ->
                val t = at - (60 - i) * 10_000L
                "[$t,${1 + (i / 7) % 3},${3 + (i / 5) % 4},${if (i > 50) 1 else 0}]"
            }
            return """
                {"schema":4,"fetched_at":"$FETCHED","errors":[],"configured":true,
                 "filter":{"how":"Hermes has its own key: the counts are Hermes’s alone."},
                 "hermes":{"count":4,"inflight":[
                   {"id":"i1","phase":"thinking","phase_text":"Sent to the model","elapsed_ms":212000,"model":"Model A","provider_name":"Acme","account":"sam…",
                    "attempt":2,"fallback":true,"ttft_ms":null,"agent":"hermes","match":"chat","chat":"c1","speed":null},
                   {"id":"i2","phase":"answering","elapsed_ms":48000,"model":"Model B","provider_name":"Beta Cloud","account":"kim…","ttft_ms":6200,"match":"chat","chat":"c2",
                    "speed":{"live":true,"rated":true,"now":131.4,"avg":118.2,"peak":171,"output":2100,"curve":[0,40,90,120,131,128,140,131]}},
                   {"id":"i3","phase":"tool","elapsed_ms":9000,"model":"Model B","provider_name":"Beta Cloud","match":"chat","chat":"c2",
                    "speed":{"live":false,"rated":true,"now":0,"avg":96.5,"peak":150,"output":900,"curve":[50,90,96]}},
                   {"id":"i4","phase":"waiting","elapsed_ms":3000,"model":"","match":"client","chat":"c3"}]},
                 "others":{"count":1,"inflight":[{"id":"o1","phase":"answering","elapsed_ms":15000,"model":"Model C","provider_name":"Gamma","agent":"other-app","match":""}]},
                 "gateway":{"inflight":5,"waiting":2,"tools":1},
                 "lanes":[{"provider_name":"Acme","account":"sam…","busy":3,"waiting":2,"limit":3},{"provider_name":"Beta Cloud","account":"kim…","busy":2,"waiting":0,"limit":null}],
                 "limit":{"known":true,"limited":true,"key_name":"acme-key"},
                 "hour":{"since":"2026-12-16T17:00:00Z","hermes":{"calls":184,"errors":3,"retried":4,"canceled":2,"loops":2,"handed_on":1},
                         "gateway":{"calls":620,"errors":9,"retried":11,"canceled":5,"loops":3},"rows_read":184,"complete":false},
                 "recent":[
                   {"id":"e1","t":"2026-12-16T17:58:00Z","kind":"loop","status":500,"model":"Model A","provider_name":"Acme","tries":1,"ms":64000,"text":"stuck in a loop"},
                   {"id":"e2","t":"2026-12-16T17:52:00Z","kind":"error","status":429,"model":"Model B","provider_name":"Beta Cloud","tries":3,"ms":1200,"text":"rate limited upstream"},
                   {"id":"e3","t":"2026-12-16T17:41:00Z","kind":"error","status":429,"model":"Model B","provider_name":"Beta Cloud","tries":3,"ms":1100,"text":"rate limited upstream"},
                   {"id":"e4","t":"2026-12-16T17:30:00Z","kind":"handed_on","status":502,"model":"Model A","provider_name":"Acme","tries":2,"ms":3000,"text":"bad gateway"},
                   {"id":"e5","t":"2026-12-16T17:12:00Z","kind":"canceled","status":499,"model":"Model C","provider_name":"Gamma","tries":1,"ms":900,"text":""}],
                 "loops":{"now":true,"window_min":15,"chats":[{"chat":"c1abcdef","title":"Refactor the parser","loops":2,"caught":1,"last":"2026-12-16T17:58:00Z","model":"Model A",
                          "text":"Magpie stopped a reply that kept repeating itself."}]},
                 "chats":[
                   {"chat":"c1abcdef","title":"Refactor the parser","requests":14,"in_flight":1,"last":"2026-12-16T17:59:00Z","state":"working","looping":true,"avg_tps":null},
                   {"chat":"c2bcdefa","title":"Weekly report","requests":9,"in_flight":2,"last":"2026-12-16T17:59:40Z","state":"working","looping":false,"avg_tps":118.2},
                   {"chat":"c3cdefab","title":"","requests":3,"in_flight":0,"last":"2026-12-16T17:53:00Z","state":"between","looping":false,"avg_tps":84.0}],
                 "samples":[$samples]}
            """.trimIndent()
        }

        fun healthSample(): String {
            fun series(scale: Int) = (1..7).joinToString(",") { i ->
                """{"label":"Dec ${9 + i}","calls":${(400 + i * 30) * scale},"errors":${(if (i == 3) 4 else i % 2) * scale},"retried":${(i % 3) * scale},"canceled":${(i % 2) * scale},"loops":${if (i == 5) scale else 0}}"""
            }
            return """{"days":7,
              "hermes":{"calls":3200,"errors":7,"retried":6,"canceled":4,"loops":1,"error_rate":0.0022,"retry_rate":0.0019,"cancel_rate":0.0013,"loop_rate":0.0003,"series":[${series(1)}]},
              "gateway":{"calls":41000,"errors":210,"retried":240,"canceled":150,"loops":14,"error_rate":0.0051,"retry_rate":0.0059,"cancel_rate":0.0037,"loop_rate":0.0003,"series":[${series(9)}]},
              "apps":[{"id":"other-app","name":"Other app","calls":7600,"errors":420,"retried":23,"canceled":22,"loops":13,"hermes":false},
                      {"id":"hermes","name":"Hermes","calls":3200,"errors":7,"retried":6,"canceled":4,"loops":1,"hermes":true}]}"""
        }
    }
}
