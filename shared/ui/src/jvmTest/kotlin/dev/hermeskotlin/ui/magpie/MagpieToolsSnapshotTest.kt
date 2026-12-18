package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.ToolsAgent
import dev.hermeskotlin.core.magpie.ToolsCalls
import dev.hermeskotlin.core.magpie.ToolsCatalogItem
import dev.hermeskotlin.core.magpie.ToolsFailure
import dev.hermeskotlin.core.magpie.ToolsHermesServer
import dev.hermeskotlin.core.magpie.ToolsHub
import dev.hermeskotlin.core.magpie.ToolsPeriod
import dev.hermeskotlin.core.magpie.ToolsReply
import dev.hermeskotlin.core.magpie.ToolsSearch
import dev.hermeskotlin.core.magpie.ToolsSearchApi
import dev.hermeskotlin.core.magpie.ToolsSearchHermes
import dev.hermeskotlin.core.magpie.ToolsServer
import dev.hermeskotlin.core.magpie.ToolsStats
import dev.hermeskotlin.core.magpie.ToolsTool
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws the Tools tab from made-up data, on a phone (light and dark) and a desktop window. */
class MagpieToolsSnapshotTest {

    private fun tool(name: String, calls: Long, failed: Long = 0, p50: Double = 420.0, last: String = "2026-12-15T09:00:00Z") =
        ToolsTool(name, calls, failed, if (calls > 0) failed.toDouble() / calls else 0.0, p50, p50 * 3, last)

    private fun server(
        name: String,
        title: String,
        where: String,
        series: List<Long>,
        failed: List<Long> = series.map { 0L },
        tools: List<ToolsTool> = emptyList(),
        p50: Double = 650.0,
    ): ToolsServer {
        val calls = series.sum()
        val fails = failed.sum()
        return ToolsServer(
            name = name,
            title = title,
            where = where,
            inMagpieMcp = where == "magpie",
            stats = ToolsStats(calls, fails, if (calls > 0) fails.toDouble() / calls else 0.0, p50, p50 * 4, "2026-12-15T09:00:00Z", series, failed),
            tools = tools,
            transport = "http",
        )
    }

    private val reply = ToolsReply(
        period = "7d",
        dashboardUrl = "https://magpie.example.test",
        servers = listOf(
            server(
                "acme-search", "Acme Search", "magpie",
                listOf(40, 52, 38, 61, 70, 44, 58), listOf(1, 3, 0, 2, 6, 1, 2),
                listOf(tool("web_search", 280, 12, 900.0), tool("fetch_page", 83, 3, 380.0)),
            ),
            server(
                "notes", "Team Notes", "local",
                listOf(4, 6, 0, 3, 8, 5, 2),
                tools = listOf(tool("list_notes", 18), tool("read_note", 7), tool("write_note", 3), tool("search_notes", 2)),
            ),
            server("calendar", "", "remote", listOf(0, 0, 1, 0, 2, 0, 1), tools = listOf(tool("next_events", 4, p50 = 0.0))),
            ToolsServer(name = "widgets", where = "remote", unused = true),
            ToolsServer(name = "weather", title = "Weather", where = "magpie", inMagpieMcp = true),
            ToolsServer(name = "maps", title = "Maps", where = "remote", signedIn = false),
            ToolsServer(name = "files", title = "Files", where = "local"),
            ToolsServer(name = "tickets", title = "Tickets", where = "remote", unused = true),
        ),
        calls = ToolsCalls(
            calls = 392, failed = 15, failRate = 15 / 392.0, p50 = 640.0, p95 = 2800.0, last = "2026-12-16T09:00:00Z",
            series = listOf(44, 58, 39, 64, 80, 49, 58), failedSeries = listOf(1, 3, 0, 2, 6, 1, 2), bucket = "day",
            starts = (10..16).map { "2026-12-${it}T00:00:00" }, prevCalls = 340,
        ),
        agents = listOf(ToolsAgent("python-httpx", 250, true), ToolsAgent("app-b", 102), ToolsAgent("app-c", 40)),
        failures = listOf(
            ToolsFailure("acme-search", "web_search", "Upstream timed out after 30 s while waiting for the search provider to answer the query", 6, "2026-12-16T08:00:00Z", listOf("python-httpx"), 30000.0, true),
            ToolsFailure("acme-search", "fetch_page", "403 Forbidden", 1, "2026-12-15T12:00:00Z", listOf("app-b")),
        ),
        hub = ToolsHub(on = true, path = "/mcp/magpie/hub/", code = true, onDemandOver = 40, findsItself = listOf("app-b", "app-c"), hermesUses = true),
        catalog = listOf(
            ToolsCatalogItem("a", "Alpha Notes", "Alpha", "Remote", "Shared notes and docs for small teams, searchable by any agent.", added = true, homepage = "https://alpha.example.test", users = 12400),
            ToolsCatalogItem("b", "Beta Calendar", "Beta", "Built into Magpie", "Calendars and free time.", needsKey = true, users = 830),
            ToolsCatalogItem("c", "Gamma", "gamma", "Local plugin", "", users = 45),
            ToolsCatalogItem("d", "Delta Tickets", "Delta", "Remote", "Issues, sprints and boards: read, create and move tickets from a chat.", homepage = "https://delta.example.test", users = 2100),
        ),
        catalogTotal = 350,
        hermes = listOf(
            ToolsHermesServer("magpie", "http", "magpie", hub = true, exclude = 2),
            ToolsHermesServer("local-files", "stdio", "local", enabled = false, include = listOf("read_file", "list_dir")),
        ),
        search = ToolsSearch(
            hermes = ToolsSearchHermes("magpie", 15),
            mode = "auto",
            auto = "model-a",
            apis = (1..10).map { ToolsSearchApi("Search API $it", on = it != 10, ready = it != 4, key = listOf("set", "not needed", "sign-in", "missing")[it % 4]) },
            count = 8,
            fetch = true,
            relays = listOf("model-b"),
            leftOut = 2,
        ),
        fetchedAt = "2026-12-16T10:00:00Z",
    )

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("tools-phone-light", heightDp = 5200, page = MagpieTab.Tools) { MagpieToolsView(reply, ToolsPeriod.Week) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("tools-phone-dark", heightDp = 5200, dark = true, page = MagpieTab.Tools) { MagpieToolsView(reply, ToolsPeriod.Week) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("tools-desktop", widthDp = 1100, heightDp = 3000) { MagpieToolsView(reply, ToolsPeriod.Week) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun unreadable() {
        val file = magpieLunaSnapshot("tools-unreadable", heightDp = 400) {
            MagpieToolsView(ToolsReply(period = "7d"), ToolsPeriod.Day, notes = listOf("tools: timed out"), onRetry = {})
        }
        assertTrue(file.length() > 1000)
    }
}
