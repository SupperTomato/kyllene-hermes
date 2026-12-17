package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProvidersReplyTest {

    private val reply = """
        {"schema":4,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],
         "dashboard_url":"http://magpie.example/","scope":{"label":"Hermes · test","exact":true},
         "totals":{"providers":4,"on":3,"off":1,"accounts":5,"accounts_on":4,"keys":2,"sign_ins":3,"serving":1,"in_flight":2,"waiting":1,
                   "models":30,"media":4,"hermes_calls":120,"hermes_cost":1.5,"gateway_calls":900,"gateway_cost":9.25,"gateway_errors":45,
                   "kinds":{"subscription":2,"key":1,"local":1,"free":0},"available":2},
         "vendors":[{"name":"Acme","level":"ok","read":"2026-12-16T09:00:00Z"},{"name":"Bolt","level":"degraded"}],
         "providers":[
           {"id":"acme","name":"Acme","icon":"acme","kind":"subscription","billing":"Plan","plan":"Pro","user":"ab…",
            "problems":[],"quota_n":2,"models":{"chat":3,"image":1},"model_ids":["model-b","model-a","model-c"],
            "speed":{"ttft_ms":850.0,"tps":42.0},"gateway":{"calls":500,"errors":5,"tokens":90000,"cost":5.0},
            "hermes":{"calls":100,"errors":1},"worst":{"name":"Weekly","used":91.0,"resets_at":"2026-12-18T00:00:00Z","account":"ab…"},
            "serving":true,"live":2,"busy":2,"sticky":true},
           {"id":"bolt","name":"Bolt Cloud","kind":"key","billing":"Pay as you go","host":"api.bolt.example",
            "problems":[{"tone":"bad","text":"Key refused"}],"balance":"$0.00","gateway":{"calls":400,"errors":40}},
           {"id":"cove","name":"Cove","kind":"local","bridge":true,"models":{"chat":1},"hermes":{"calls":20}},
           {"id":"dune","name":"dune-ai","kind":"subscription","off":true,"models":{"none":1},"signed_out":true,"user":"zz…"}
         ],
         "available":[{"id":"echo","name":"Echo","signed_in":true,"models":3,"icon":null}]}
    """.trimIndent()

    private fun decode() = MagpieApi.parseReply(reply).decodeMagpie<ProvidersReply>()

    @Test
    fun decodesTheProvidersReply() {
        val r = decode()
        assertEquals(4, r.providers.size)
        assertEquals(900, r.totals.gatewayCalls)
        assertEquals(2, r.totals.kinds["subscription"])
        assertTrue(r.scope.exact)
        val acme = r.providers[0]
        assertEquals(3, acme.chatModels)
        assertEquals(listOf("image" to 1), acme.mediaModels)
        assertEquals(850.0, acme.speed?.ttftMs)
        assertEquals(0.01, acme.gateway?.failRate)
        assertNull(r.providers[2].gateway)
        assertTrue(r.vendors[1].down)
        assertFalse(r.vendors[0].down)
        assertEquals("echo", r.available.single().id)
    }

    @Test
    fun problemsAddQuotaPressureAndSetTheState() {
        val r = decode()
        val items = r.providers.map { it.providersItem() }
        assertEquals(ProvidersState.Warn, items[0].state, "91% is past the warning level, under the critical one")
        assertEquals("Weekly 91% used", items[0].problems.single().text)
        assertEquals(ProvidersState.Bad, items[1].state)
        assertEquals(ProvidersState.Idle, items[2].state)
        assertEquals(ProvidersState.Off, items[3].state)
        val critical = r.providers[0].copy(worst = ProvidersWorst("5 hours", 97.0)).providersItem()
        assertEquals(ProvidersState.Bad, critical.state)
        val fine = r.providers[0].copy(worst = ProvidersWorst("5 hours", 10.0)).providersItem()
        assertEquals(ProvidersState.Serving, fine.state)
    }

    @Test
    fun filtersSortAndSearch() {
        val items = decode().providers.map { it.providersItem() }
        val all = items.providersFiltered(ProvidersKind.All, ProvidersStatus.All, ProvidersSort.Hermes, "")
        assertEquals(listOf("acme", "bolt", "cove", "dune"), all.map { it.p.id }, "problems first, switched off last")
        val byGateway = items.providersFiltered(ProvidersKind.All, ProvidersStatus.All, ProvidersSort.Gateway, "")
        assertEquals(listOf("acme", "bolt", "cove", "dune"), byGateway.map { it.p.id })
        val byName = items.providersFiltered(ProvidersKind.All, ProvidersStatus.All, ProvidersSort.Name, "")
        assertEquals(listOf("acme", "bolt", "cove", "dune"), byName.map { it.p.id })
        assertEquals(listOf("bolt"), items.providersFiltered(ProvidersKind.Key, ProvidersStatus.All, ProvidersSort.Hermes, "").map { it.p.id })
        assertEquals(listOf("acme", "bolt"), items.providersFiltered(ProvidersKind.All, ProvidersStatus.Attention, ProvidersSort.Name, "").map { it.p.id })
        assertEquals(listOf("acme", "cove"), items.providersFiltered(ProvidersKind.All, ProvidersStatus.Hermes, ProvidersSort.Name, "").map { it.p.id })
        assertEquals(listOf("dune"), items.providersFiltered(ProvidersKind.All, ProvidersStatus.Off, ProvidersSort.Name, "").map { it.p.id })
        assertEquals(listOf("acme"), items.providersFiltered(ProvidersKind.All, ProvidersStatus.All, ProvidersSort.Name, "MODEL-C").map { it.p.id })
        assertEquals(listOf("bolt"), items.providersFiltered(ProvidersKind.All, ProvidersStatus.All, ProvidersSort.Name, "refused").map { it.p.id })
    }

    @Test
    fun detailDecodesAndFoldsIdenticalFailures() {
        val d = MagpieApi.parseReply(
            """
            {"id":"acme","accounts":[{"label":"ab…","key":false,"on":true,"plan":"Pro"},{"label":"key 1","key":true,"on":false}],
             "quotas":[{"label":"ab…","plan":"Pro","serving":true,"windows":[{"name":"5 hours","used":12.0,"resets_at":"2026-12-17T00:00:00Z"}]}],
             "lanes":[{"busy":2,"waiting":1,"limit":4}],"vendor":{"name":"Acme","level":"ok"},
             "last_served_at":"2026-12-16T09:59:00Z","models_fetched_at":"2026-12-16T08:00:00Z",
             "recent_errors":[
               {"t":"2026-12-16T09:00:00Z","status":429,"model":"model-a","text":"rate limited","app":"app-x"},
               {"t":"2026-12-16T08:00:00Z","status":429,"model":"model-b","text":"rate limited","app":"app-x"},
               {"t":"2026-12-16T07:00:00Z","status":"timeout","model":"model-a","text":""}
             ]}
            """.trimIndent(),
        ).decodeMagpie<ProvidersDetail>()
        assertEquals(2, d.accounts.size)
        assertEquals(12.0, d.quotas.single().windows.single().used)
        assertEquals(4, d.lanes.single().limit)
        val groups = d.recentErrors.providersGrouped()
        assertEquals(2, groups.size)
        assertEquals("429", groups[0].status)
        assertEquals(2, groups[0].count)
        assertEquals(listOf("model-a", "model-b"), groups[0].models)
        assertEquals("timeout", groups[1].status)
        val failed = MagpieApi.parseReply("""{"id":"x","errors":["no provider 'x'"]}""").decodeMagpie<ProvidersDetail>()
        assertTrue(failed.quotas.isEmpty() && failed.recentErrors.isEmpty())
    }

    @Test
    fun decodesIconShapes() {
        val icons = MagpieApi.parseReply(
            """{"icons":{"acme":{"vb":"0 0 24 24","els":[{"t":"path","a":{"d":"M0 0h24v24H0z","fill-rule":"evenodd"}},{"t":"circle","a":{"cx":"12","cy":12,"r":"3.5"}}],"bg":true}}}""",
        ).decodeMagpie<ProvidersIconsReply>()
        val acme = icons.icons.getValue("acme")
        assertTrue(acme.bg)
        assertEquals("evenodd", acme.els[0].attr("fill-rule"))
        assertEquals(12f, acme.els[1].number("cy"))
        assertEquals(3.5f, acme.els[1].number("r"))
        assertNull(acme.els[1].number("x"))
    }

    @Test
    fun spacesOutArcFlagsAndRunTogetherNumbers() {
        assertEquals("M 20.6 10.8 a 14.1 14.1 0 0 1 -4.45 -3 .5 .5 0 0 0 -.975 0 z", providersSvgPath("M20.6 10.8a14.1 14.1 0 01-4.45-3 .5.5 0 00-.975 0z"))
        assertEquals("M 1 2 L 3 4 h 1e-3 V 5", providersSvgPath("M1,2L3,4h1e-3V5"))
        assertEquals("A 4.5 4.5 0 1 0 24 19.5", providersSvgPath("A4.5 4.5 0 1 0 24 19.5"))
    }

    @Test
    fun monogramsAndShares() {
        assertEquals("AC", providersMonogram("Acme Cloud"))
        assertEquals("DA", providersMonogram("dune-ai"))
        assertEquals("OR", providersMonogram("OpenRelay"))
        assertEquals("A", providersMonogram("a"))
        assertEquals("模", providersMonogram("模型 云"))
        assertEquals("?", providersMonogram("  "))
        assertEquals("13%", providersShare(120.0, 900.0))
        assertEquals("5.0%", providersShare(45.0, 900.0))
        assertEquals("<0.1%", providersShare(1.0, 10_000.0))
        assertEquals("—", providersShare(1.0, 0.0))
        assertEquals("<1%", providersFailPct(ProvidersUse(calls = 1000, errors = 1)))
        assertEquals("10%", providersFailPct(ProvidersUse(calls = 400, errors = 40)))
        assertEquals("—", providersFailPct(null))
    }
}
