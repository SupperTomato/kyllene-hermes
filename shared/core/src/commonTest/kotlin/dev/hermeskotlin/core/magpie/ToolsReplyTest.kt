package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToolsReplyTest {

    private val sample = """
        {"schema":1,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],"period":"7d",
         "dashboard_url":"https://magpie.example.test",
         "servers":[
           {"name":"acme-search","title":"Acme Search","where":"magpie","agent_names":[],"in_magpie_mcp":true,"unused":false,
            "stats":{"calls":120,"failed":12,"fail_rate":0.1,"p50":850.0,"p95":2400.0,"last":"2026-12-16T09:00:00+00:00",
                     "series":[10,20,30,0,20,20,20],"failed_series":[0,2,4,0,2,2,2]},
            "tools":[{"name":"web_search","calls":100,"failed":10,"fail_rate":0.1,"p50":900.0,"p95":2500.0,"last":"2026-12-16T09:00:00+00:00"},
                     {"name":"fetch_page","calls":20,"failed":2,"fail_rate":0.1,"p50":400.0,"p95":800.0,"last":"2026-12-15T09:00:00+00:00"}],
            "transport":"http","host":"","signed_in":null,"off":false},
           {"name":"widgets","title":"","where":"remote","agent_names":["app-b"],"in_magpie_mcp":false,"unused":true,
            "stats":null,"tools":[],"transport":"http","host":"widgets.example.test","signed_in":false,"off":false,"mystery":42}
         ],
         "calls":{"calls":120,"failed":12,"fail_rate":0.1,"p50":850.0,"p95":2400.0,"last":"2026-12-16T09:00:00+00:00",
                  "series":[10,20,30,0,20,20,20],"failed_series":[0,2,4,0,2,2,2],"bucket":"day",
                  "starts":["2026-12-10","2026-12-11","2026-12-12","2026-12-13","2026-12-14","2026-12-15","2026-12-16"],"prev_calls":96},
         "agents":[{"agent":"python-httpx","calls":90,"hermes_likely":true},{"agent":"app-b","calls":"30","hermes_likely":false}],
         "failures":[{"server":"acme-search","tool":"web_search","error":"timed out","count":3,"t":"2026-12-16T08:00:00+00:00","agents":["python-httpx"],"ms":30000.0,"hermes_likely":true}],
         "hub":{"on":true,"path":"/mcp/magpie/hub/","code":false,"on_demand_over":40,"finds_itself":["app-c"],"hermes_uses":true},
         "catalog":[{"id":"a","title":"Alpha Notes","maker":"Alpha","kind":"Remote","description":"Notes for teams","added":true,"needs_key":false,"homepage":"https://alpha.example.test","users":1200},
                    {"id":"b","title":"Beta","maker":"beta","kind":"Built into Magpie","description":"Calendars","added":false,"needs_key":true,"homepage":"","users":null}],
         "catalog_total":350,
         "hermes":[{"name":"magpie","transport":"http","via":"magpie","hub":true,"enabled":true,"include":null,"exclude":2}],
         "search":{"hermes":{"backend":"magpie","cache_min":15,"keyless_fallback":false},"mode":"auto","provider":"","auto":"model-a",
                   "now":"model-a","unused":"","then":[],"failed":null,"apis_first":false,
                   "apis":[{"name":"Search One","on":true,"ready":true,"key":"set"},{"name":"Search Two","on":false,"ready":false,"key":"missing"}],
                   "mix":"order","all_models":true,"count":8,"reader":"","fetch":true,"relays":["model-b"],"left_out":2}}
    """.trimIndent()

    private val reply = MagpieApi.parseReply(sample).decodeMagpie<ToolsReply>()

    @Test
    fun decodesTheRealShape() {
        assertEquals("7d", reply.period)
        assertEquals(2, reply.servers.size)
        assertEquals("Acme Search", reply.servers[0].displayName)
        assertEquals("widgets", reply.servers[1].displayName)
        assertNull(reply.servers[1].stats)
        assertEquals(false, reply.servers[1].signedIn)
        assertNull(reply.servers[0].signedIn)
        assertEquals(30L, reply.agents[1].calls, "a quoted number still reads")
        assertEquals(0L, reply.catalog[1].users, "null takes the default")
        assertEquals(350L, reply.catalogTotal)
        assertEquals(30000.0, reply.failures[0].ms)
        assertNull(reply.hermes[0].include)
        assertEquals(2L, reply.hermes[0].exclude)
        assertEquals(15L, reply.search?.hermes?.cacheMin)
        assertNull(reply.search?.failed)
        assertTrue(reply.hasData)
    }

    @Test
    fun anEmptyReplyHasNothingToShow() {
        val empty = MagpieApi.parseReply("""{"errors":["tools: timed out"],"period":"7d"}""").decodeMagpie<ToolsReply>()
        assertFalse(empty.hasData)
        assertTrue(empty.servers.isEmpty())
    }

    @Test
    fun splitsBusyAndIdleServersAndSharesOneScale() {
        assertEquals(listOf("acme-search"), reply.busyServers.map { it.name })
        assertEquals(listOf("widgets"), reply.idleServers.map { it.name })
        assertEquals(30L, reply.serverSeriesPeak)
        assertEquals(1, reply.builtInCount)
    }

    @Test
    fun statusOfAServer() {
        assertEquals(ToolsServerStatus.Failing, reply.servers[0].status)
        assertEquals(ToolsServerStatus.NotSignedIn, reply.servers[1].status)
        assertEquals(ToolsServerStatus.Off, ToolsServer(off = true).status)
        assertEquals(ToolsServerStatus.Working, ToolsServer(stats = ToolsStats(calls = 10, failRate = 0.01)).status)
    }

    @Test
    fun callsSlotsAndChange() {
        val c = reply.calls!!
        assertEquals(10L to 0L, c.slots[0])
        assertEquals(18L to 2L, c.slots[1])
        assertEquals(0.25, c.change!!, 1e-9)
        assertFalse(c.hourly)
        assertNull(ToolsCalls(calls = 5, prevCalls = 0).change)
        assertTrue(ToolsCalls(bucket = "hour").hourly)
    }

    @Test
    fun hermesReachesTheHubServersOrItsFilter() {
        assertTrue(reply.hermesReaches(reply.servers[0]), "built into Magpie, through the hub")
        assertFalse(reply.hermesReaches(reply.servers[1]))
        val filtered = reply.copy(hermes = listOf(ToolsHermesServer(name = "magpie", hub = true, include = listOf("widgets__list"))))
        assertTrue(filtered.hermesReaches(reply.servers[1]))
        assertFalse(filtered.hermesReaches(reply.servers[0]))
        val direct = reply.copy(hermes = listOf(ToolsHermesServer(name = "widgets", via = "remote")))
        assertTrue(direct.hermesReaches(reply.servers[1]))
        assertFalse(direct.hermesReaches(reply.servers[0]))
    }

    @Test
    fun sortsAndFindsTools() {
        val rows = reply.toolRows
        assertEquals(listOf("web_search", "fetch_page"), toolsSortedRows(rows, ToolsSort.Calls).map { it.tool.name })
        assertEquals(listOf("web_search", "fetch_page"), toolsSortedRows(rows, ToolsSort.Median).map { it.tool.name })
        assertEquals(listOf("web_search", "fetch_page"), toolsSortedRows(rows, ToolsSort.Last).map { it.tool.name })
        assertEquals(listOf("fetch_page"), toolsSortedRows(rows, ToolsSort.Calls, "FETCH").map { it.tool.name })
        assertEquals(2, toolsSortedRows(rows, ToolsSort.Calls, "acme").size, "the server's name matches too")
        assertEquals("Acme Search", rows[0].server)
    }

    @Test
    fun filtersTheCatalogue() {
        assertEquals(listOf("b"), toolsFilterCatalog(reply.catalog, ToolsCatalogFilter.NotAdded).map { it.id })
        assertEquals(listOf("a"), toolsFilterCatalog(reply.catalog, ToolsCatalogFilter.Added).map { it.id })
        assertEquals(listOf("b"), toolsFilterCatalog(reply.catalog, ToolsCatalogFilter.All, "calendar").map { it.id })
        assertEquals("Alpha", reply.catalog[0].makerShown)
        assertNull(reply.catalog[1].makerShown, "a maker that only repeats the title isn't shown")
    }

    @Test
    fun monograms() {
        assertEquals("WS", toolsMonogram("Web Search"))
        assertEquals("GI", toolsMonogram("github"))
        assertEquals("ME", toolsMonogram("Magpie memory"))
        assertEquals("?", toolsMonogram(""))
    }

    @Test
    fun searchApisSplitOnAndOff() {
        val s = reply.search!!
        assertEquals(listOf("Search One"), s.apisOn.map { it.name })
        assertEquals(listOf("Search Two"), s.apisOff.map { it.name })
    }
}
