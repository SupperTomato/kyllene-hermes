package dev.hermeskotlin.core.magpie

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.plugins.PluginsApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlin.time.ExperimentalTime::class)
class QuotasReplyTest {

    private val now = 1_800_000_000_000L
    private fun iso(ms: Long) = kotlin.time.Instant.fromEpochMilliseconds(ms).toString()
    private val hour = 3_600_000L
    private fun ms(text: String?): Long? = text?.let { runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull() }

    private val summary = """
        {"schema":4,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],
         "accounts":[
          {"id":"acme/a1","provider":"acme","name":"Acme","plan":"Pro","kind":"subscription","user":"ab…","serving":true,
           "hermes":true,"read_at":"${iso(now - 60_000)}","last_served_at":"${iso(now - 120_000)}","until":null,"balance":null,
           "error":null,"resets":null,"resets_used":null,
           "windows":[
             {"name":"5 hours","used":42.5,"resets_at":"${iso(now + 2 * hour)}","display":"42.5%","unit":"%","stale":false,"aside":false,"text":false,"unlimited":false},
             {"name":"Weekly","used":"81","resets_at":"${iso(now + 72 * hour)}","display":"81%","stale":false,"aside":false},
             {"name":"model-a cap","used":99.0,"resets_at":"${iso(now + hour)}","aside":true},
             {"name":"Credits","used":null,"display":"12 left","text":true}
           ]},
          {"id":"acme/a2","provider":"acme","name":"Acme","plan":"Team","kind":"subscription","user":"cd…",
           "windows":[{"name":"5 hours","used":5,"resets_at":"${iso(now + 30 * 60_000)}"}]},
          {"id":"bolt/k1","provider":"bolt","name":"Bolt","plan":"","kind":"balance","balance":"$4.20 left","windows":[]},
          {"id":"cove/x","provider":"cove","name":"Cove","kind":"subscription","error":"signed out","windows":[{"name":"Daily","used":10,"stale":true}]}
         ],
         "inventory":{"total":9,"on":7,"providers":[{"provider":"acme","name":"Acme","accounts":2,"keys":0,"on":2}]},
         "magpie":{"version":"1"}}
    """.trimIndent()

    private val cards = """
        {"schema":4,"errors":[],"accounts":[
          {"id":"acme/a1","windows":[
            {"name":"5 hours","aside":false,"elapsed":40.0,"pace":3,"forecast":{"kind":"lasts"},
             "size":{"tokens":1200000.0,"cost":3.4,"priced":true,"measured_at_used":42.5},
             "routed":{"calls":12,"tokens":340000,"cache_read":1000,"cost":0.5,"since":"${iso(now - hour)}","this_window":true}},
            {"name":"Weekly","aside":false,"elapsed":50.0,"pace":31,"forecast":{"kind":"runs_out","runs_out_at":"${iso(now + 24 * hour)}"}},
            {"name":"model-a cap","aside":true}
          ],
          "resets":{"count":2,"until":"${iso(now + 48 * hour)}","each":[{"id":"h1","n":1,"until":"${iso(now + 48 * hour)}"},{"id":"h2","n":2,"until":null}],
                    "usable":true,"last_used":{"at":"${iso(now - 96 * hour)}","why":"by hand"},"where":""}},
          {"id":"acme/a2","windows":[{"name":"5 hours","aside":false,"pace":-4}],"resets":null}
        ],"totals":{"over_pace":1,"runs_out":1,"reset_cards":2}}
    """.trimIndent()

    private val history = """
        {"schema":4,"days":3,"start":${now / 1000 - 3 * 86400},"now":${now / 1000},"idle_accounts":2,"accounts":[
          {"id":"acme/a2","name":"Acme","plan":"Team","user":"cd…","windows":[{"name":"5 hours","points":[[${now / 1000 - 3600},5.0]],"peak":20.0,"resets":[],"current":null}]},
          {"id":"acme/a1","name":"Acme","plan":"Pro","user":"ab…","windows":[
            {"name":"Weekly","points":[[${now / 1000 - 7200},70],[${now / 1000 - 3600},81.0],[${now / 1000}]],"peak":81.0,"resets":[${now / 1000 - 86400}],
             "current":{"reset":${now / 1000 + 72 * 3600},"used":81.0,"at":${now / 1000 - 3600},"projected":140.2,"runs_out_at":${now / 1000 + 20 * 3600}}}
          ]}
        ]}
    """.trimIndent()

    private fun summary() = MagpieApi.parseReply(summary).decodeMagpie<QuotasSummary>()

    @Test
    fun decodesTheSummaryAccountsAndTheirWindows() {
        val s = summary()
        assertEquals(4, s.accounts.size)
        val a = s.accounts[0]
        assertEquals("Acme", a.groupName)
        assertEquals("ab", a.userTag)
        assertTrue(a.hermes && a.serving)
        assertEquals(81.0, a.windows[1].used, "a quoted number reads as a number")
        assertNull(a.windows[3].used)
        assertTrue(a.windows[3].text)
        assertEquals(9, s.inventory?.total)
        assertEquals("$4.20 left", s.accounts[2].balance)
    }

    @Test
    fun theWorstWindowSkipsAsideTextAndUnlimitedOnes() {
        val s = summary()
        assertEquals(81.0, s.accounts[0].quotasWorstUsed())
        assertNull(s.accounts[2].quotasWorstUsed())
        assertTrue(s.accounts[0].quotasNeedsAttention())
        assertFalse(s.accounts[1].quotasNeedsAttention())
        assertTrue(s.accounts[3].quotasNeedsAttention(), "an error or a stale window needs attention")
    }

    @Test
    fun filtersAndSearch() {
        val s = summary()
        assertEquals(listOf("bolt/k1"), s.accounts.filter { QuotasFilter.Balances.test(it) }.map { it.id })
        assertEquals(3, s.accounts.count { QuotasFilter.Subscriptions.test(it) })
        assertEquals(listOf("acme/a1", "cove/x"), s.accounts.filter { QuotasFilter.Attention.test(it) }.map { it.id })
        assertEquals(listOf("acme/a1"), s.accounts.filter { it.quotasMatches("weekly") }.map { it.id })
        assertEquals(4, s.accounts.count { it.quotasMatches("  ") })
    }

    @Test
    fun groupsPutHermesFirstThenTheChosenOrder() {
        val s = summary()
        val byUsage = quotasGroups(s.accounts, QuotasSort.Usage, now, ::ms)
        assertEquals(listOf("Acme", "Cove", "Bolt"), byUsage.map { it.name })
        assertEquals(listOf("acme/a1", "acme/a2"), byUsage[0].accounts.map { it.id })
        assertEquals(81.0, byUsage[0].worst)
        assertTrue(byUsage[0].serving)
        assertEquals(1, byUsage[1].problems)
        val byName = quotasGroups(s.accounts, QuotasSort.Name, now, ::ms)
        assertEquals(listOf("Acme", "Bolt", "Cove"), byName.map { it.name })
        val bySoonest = quotasGroups(s.accounts.drop(1), QuotasSort.Reset, now, ::ms)
        assertEquals("Acme", bySoonest.first().name)
    }

    @Test
    fun pairsWindowsWithTheirCardsExtras() {
        val s = summary()
        val c = MagpieApi.parseReply(cards).decodeMagpie<QuotasCardsReply>()
        assertEquals(1, c.totals?.runsOut)
        val pairs = s.accounts[0].quotasPaired(c.accounts.first { it.id == "acme/a1" })
        assertEquals(4, pairs.size)
        assertEquals(3, pairs[0].second?.pace)
        assertEquals("runs_out", pairs[1].second?.forecast?.kind)
        assertNull(pairs[3].second, "a window /cards doesn't list has no extras")
        assertEquals(3, s.accounts[0].quotasPaired(null, aside = false).size)
        val resets = c.accounts[0].resets!!
        assertEquals(2, resets.count)
        assertTrue(resets.usable)
        assertEquals("by hand", resets.lastUsed?.why)
        assertEquals(12, pairs[0].second?.routed?.calls)
        assertTrue(pairs[0].second?.routed?.thisWindow == true)
    }

    @Test
    fun upcomingResetsSoonestFirstOnAFittingLine() {
        val s = summary()
        val up = quotasUpcoming(s.accounts, now, ::ms)
        assertEquals(listOf("5 hours" to "acme/a2", "5 hours" to "acme/a1", "Weekly" to "acme/a1"), up.map { it.window.name to it.account.id })
        assertEquals(7, quotasHorizonDays(up, now))
        assertEquals(7, quotasHorizonDays(emptyList(), now))
        val far = listOf(QuotasUpcoming(s.accounts[0], s.accounts[0].windows[0], now + 10 * 86_400_000L))
        assertEquals(14, quotasHorizonDays(far, now))
    }

    @Test
    fun decodesHistoryAndPicksHermesAccountFirst() {
        val h = MagpieApi.parseReply(history).decodeMagpie<QuotasHistoryReply>()
        assertEquals(3, h.days)
        assertEquals(2, h.idleAccounts)
        val a1 = h.accounts[1]
        assertEquals(listOf((now / 1000 - 7200) * 1000 to 70.0, (now / 1000 - 3600) * 1000 to 81.0), a1.windows[0].readings, "a malformed point is dropped")
        assertEquals(140.2, a1.windows[0].current?.projected)
        assertEquals(81.0, a1.peak)
        val s = summary()
        assertEquals("acme/a1", quotasHistoryPick(h.accounts, null, s.accounts)?.id)
        assertEquals("acme/a2", quotasHistoryPick(h.accounts, "acme/a2", s.accounts)?.id)
        assertEquals("acme/a2", quotasHistoryPick(h.accounts, null, emptyList())?.id)
        assertNull(quotasHistoryPick(emptyList(), null, s.accounts))
    }

    @Test
    fun theResetBodyAlwaysConfirmsAndNamesOnlyALaterCard() {
        val resets = QuotasResets(count = 2, each = listOf(QuotasResetCard("h1", 1), QuotasResetCard("h2", 2)), usable = true)
        val first = quotasUseResetBody("acme/a1", resets, null)
        assertEquals(true, first["confirm"]?.jsonPrimitive?.boolean)
        assertEquals("acme/a1", first["account_id"]?.jsonPrimitive?.content)
        assertEquals("", first["card_id"]?.jsonPrimitive?.content)
        assertEquals("", quotasUseResetBody("acme/a1", resets, "h1")["card_id"]?.jsonPrimitive?.content)
        assertEquals("h2", quotasUseResetBody("acme/a1", resets, "h2")["card_id"]?.jsonPrimitive?.content)
        assertEquals("", quotasUseResetBody("acme/a1", resets, "gone")["card_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun usesAResetCardThroughThePluginAndReadsItsAnswer() = runTest {
        var path: String? = null
        var sent: String? = null
        val engine = MockEngine {
            path = "${it.method.value} ${it.url.encodedPath}"
            sent = (it.body as? TextContent)?.text
            respond(
                """{"ok":true,"code":"reset","message":"Acme Pro (ab…): 2 windows started again"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val api = createHttpClient(engine).let { MagpieApi(it, PluginsApi(it)) }
        val resets = QuotasResets(count = 2, each = listOf(QuotasResetCard("h1", 1), QuotasResetCard("h2", 2)), usable = true)
        val result = api.post(GatewayUrl.parse("https://hermes.example.ts.net"), "cards/use-reset", quotasUseResetBody("acme/a1", resets, "h2"))
        val reply = assertIs<ApiResult.Success<JsonObject>>(result).value.decodeMagpie<QuotasUseResetReply>()

        assertEquals("POST /api/plugins/magpie-stats/cards/use-reset", path)
        val body = MagpieApi.parseReply(sent.orEmpty())
        assertEquals(true, body["confirm"]?.jsonPrimitive?.boolean)
        assertEquals("acme/a1", body["account_id"]?.jsonPrimitive?.content)
        assertEquals("h2", body["card_id"]?.jsonPrimitive?.content)
        assertTrue(reply.ok)
        assertEquals("reset", reply.code)
        assertTrue(reply.message.endsWith("2 windows started again"))
    }

    @Test
    fun aRefusedResetKeepsItsMessage() = runTest {
        val engine = MockEngine {
            respond("""{"ok":false,"message":"Not done: using a reset card needs confirm: true."}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = createHttpClient(engine).let { MagpieApi(it, PluginsApi(it)) }
        val result = api.post(GatewayUrl.parse("https://hermes.example.ts.net"), "cards/use-reset", quotasUseResetBody("x", null, null))
        val reply = assertIs<ApiResult.Success<JsonObject>>(result).value.decodeMagpie<QuotasUseResetReply>()
        assertFalse(reply.ok)
        assertTrue(reply.message.startsWith("Not done"))
    }

    @Test
    fun oddRepliesDecodeToDefaults() {
        val s = MagpieApi.parseReply("""{"accounts":[{"windows":[{"used":null,"name":null}]},{"id":null}],"inventory":null}""").decodeMagpie<QuotasSummary>()
        assertEquals(2, s.accounts.size)
        assertNull(s.accounts[0].quotasWorstUsed())
        val c = MagpieApi.parseReply("{}").decodeMagpie<QuotasCardsReply>()
        assertTrue(c.accounts.isEmpty())
        assertNull(c.totals)
    }

    @Test
    fun percentWordsKeepADecimalOnlyBelowTen() {
        assertEquals("4.2%", quotasPct(4.24))
        assertEquals("42%", quotasPct(42.4))
        assertEquals("0%", quotasPct(0.0))
        assertEquals("100%", quotasPct(100.0))
        assertEquals("43%", quotasPct(42.5), "halves round up, as the page's own numbers do")
    }
}
