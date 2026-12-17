package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.files.FolderContents
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.files.FolderProblem
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProactivePanelsAppsTest {
    private val url = GatewayUrl.parse("https://hermes.example.test")

    @Test
    fun panelsOfEveryKindAreReadAndBadOnesSkipped() {
        val panels = parseProactivePanels(
            """{"panels":[
              {"id":"daily-cost","title":"API spend","kind":"stat","value":18.42,"unit":"USD","delta":"+1.37 today",
               "updated_at":"2026-11-03T13:15:00Z","stale_after_minutes":60,"link":"https://example.test/costs"},
              {"id":"backup","title":"Backups","kind":"progress","value":100,"subtitle":"Offsite OK","updated_at":1762000000},
              {"id":"router","title":"Router","kind":"list","items":[{"label":"flex","value":"on","url":"javascript:alert(1)"}]},
              {"id":"t","title":"Table","kind":"table","columns":["a","b"],"rows":[["1",null],[2,3]]},
              {"id":"Bad Id","title":"x","kind":"stat"},
              {"id":"nokind","title":"x"},
              {"id":"weird","title":"x","kind":"chart"}
            ]}""",
        )
        assertEquals(listOf("daily-cost", "backup", "router", "t"), panels.map { it.id })
        val stat = panels[0]
        assertEquals("+1.37 today", stat.trend)
        assertEquals(true, stat.trendUp)
        assertEquals("https://example.test/costs", stat.url)
        assertEquals("18.42 USD  +1.37 today", stat.glance)
        assertFalse(stat.stale(stat.updatedAt + 59 * 60_000))
        assertTrue(stat.stale(stat.updatedAt + 61 * 60_000))
        assertEquals(1.0, panels[1].progress)
        assertEquals(1_762_000_000_000L, panels[1].updatedAt)
        assertNull(panels[2].items.single().url, "only http(s) links are kept")
        assertEquals(listOf(listOf("1", ""), listOf("2", "3")), panels[3].rows)
        assertEquals(1, parseProactivePanels("""[{"id":"a","title":"A","kind":"text","text":"hi"}]""").size)
        assertEquals(1, parseProactivePanels("""{"id":"a","title":"A","kind":"text","text":"hi"}""").size)
        assertTrue(parseProactivePanels("not json").isEmpty())
    }

    @Test
    fun autoTriesThePluginThenTheFolderAndTheAddressNeedsAnAddress() = runTest {
        var listed: String? = null
        val reader = ProactivePanelsReader(
            plugin = { ApiResult.Failed(404, "Not Found") },
            folderList = { _, dir ->
                listed = dir
                FolderContents(listOf(FolderEntry("a.json", "/p/a.json", false), FolderEntry("notes.txt", "/p/notes.txt", false), FolderEntry("sub", "/p/sub", true)))
            },
            readText = { _, path -> if (path == "/p/a.json") """{"id":"a","title":"A","kind":"text","text":"hi"}""" else null },
            url = { _, token -> ApiResult.Success("""[{"id":"u","title":"U","kind":"text","text":"$token"}]""") },
        )
        val auto = assertIs<ProactivePanelsResult.Loaded>(reader.read(url, ProactivePanelSource.Auto, "~/.hermes/panels", "", null))
        assertEquals(ProactivePanelSource.Folder, auto.from)
        assertEquals(listOf("a"), auto.panels.map { it.id })
        assertEquals("~/.hermes/panels", listed)
        assertIs<ProactivePanelsResult.NoSource>(reader.read(url, ProactivePanelSource.Url, "", " ", "t"))
        val byUrl = assertIs<ProactivePanelsResult.Loaded>(reader.read(url, ProactivePanelSource.Url, "", "https://x.test/p.json", "secret"))
        assertEquals("secret", byUrl.panels.single().text)
        val missing = ProactivePanelsReader({ ApiResult.Failed(404, "") }, { _, _ -> FolderContents(problem = FolderProblem.NotFound) }, { _, _ -> null }, { _, _ -> ApiResult.Failed(500, "") })
        assertIs<ProactivePanelsResult.NoSource>(missing.read(url, ProactivePanelSource.Auto, "~/.hermes/panels", "", null))
    }

    @Test
    fun oneWholeHtmlDocumentInAReplyIsAnApp() {
        val doc = "<!DOCTYPE html>\n<html><head><title>Tip &amp; split</title><meta name=\"description\" content=\"Splits a bill\"></head><body></body></html>"
        val app = assertNotNull(proactiveHtmlApp("Here it is:\n```html\n$doc\n```\nEnjoy."))
        assertEquals("Tip & split", app.title)
        assertEquals("Splits a bill", app.description)
        assertEquals(doc, app.html)
        assertNotNull(proactiveHtmlApp(doc), "a reply that is the document")
        assertNull(proactiveHtmlApp("```html\n<div>snippet</div>\n```"), "a snippet isn't an app")
        assertNull(proactiveHtmlApp("```html\n$doc\n```\n```html\n$doc\n```"), "two apps: which one isn't clear")
    }

    @Test
    fun savedAppsKeepTheirVersionsAndAreNotSavedTwice() = runTest {
        val files = mutableMapOf<String, InMemoryBlobFile>()
        var now = 1_000L
        val store = ProactiveMiniAppStore(InMemoryKeyValueStore(), { files.getOrPut(it) { InMemoryBlobFile() } }, now = { now++ })
        val found = ProactiveHtmlApp("<html>v1</html>", "Timer", null)
        val app = store.add(found, "https://g", null, "s1")
        assertEquals(app, store.add(found, "https://g", null, "s1"))
        val remixed = assertNotNull(store.addVersion(app.id, "<html>v2</html>"))
        assertEquals(1, remixed.current)
        assertEquals("<html>v2</html>", store.html(remixed))
        assertEquals("<html>v1</html>", store.html(remixed, 0))
        assertFalse(remixed.network, "no network unless allowed")
        assertFalse(remixed.askAllowed)
        store.update(app.id) { it.copy(network = true) }
        assertTrue(store.get(app.id)!!.network)
        store.delete(app.id)
        assertTrue(store.load().isEmpty())
        assertTrue(files.values.all { it.bytes == null })
        val prompt = proactiveRemixPrompt("Timer", "make it blue", "<html>v2</html>")
        assertTrue("make it blue" in prompt && "```html\n<html>v2</html>\n```" in prompt)
    }
}
