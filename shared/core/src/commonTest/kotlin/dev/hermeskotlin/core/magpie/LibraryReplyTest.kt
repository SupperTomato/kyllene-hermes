package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryReplyTest {

    private val sample = """
        {
          "schema": 1, "fetched_at": "2026-01-02T03:04:05Z", "errors": [],
          "sections": {
            "skills": {"items": [{"id": "pdf-tools", "name": "pdf-tools", "description": "Read and fill PDFs", "agents": ["Acme CLI"], "size": 2048, "source_kind": "github"}],
                       "found": 3, "agents_can": 2},
            "subagents": {"items": [], "agents_can": 1},
            "commands": {"items": [], "agents_can": 0},
            "rules": {"items": [{"id": "set:one", "type": "instructions", "on": false, "agents": [], "name": "Team notes",
                                 "description": "Instruction set · off", "size": 0, "empty": true},
                                {"id": "rule:tests", "type": "rule", "agents": [], "name": "tests", "description": "Always applies", "size": 120}],
                      "agents_can": 2,
                      "agent_files": [{"agent": "Acme CLI", "file": "ACME.md", "on": true}, {"agent": "Zeta", "file": "ZETA.md", "on": false}]},
            "hooks": {"items": [], "agents_can": 0},
            "projects": {"items": [{"id": "abc", "name": "widgets", "skills": 2, "servers": 0, "subagents": 0, "hooks": 1, "plugins": 0,
                                    "has_instructions": true, "missing": false, "problems": 1, "size": 40, "agents": []}]},
            "plugins": {"items": [
              {"id": "native:zeta:fmt:0", "name": "fmt", "origin": "native", "description": "Installed in Zeta itself", "version": "1.2",
               "agents": ["Zeta"], "parts": {"hook": 3}, "enabled": true},
              {"id": "lib:kit", "name": "kit", "origin": "library", "description": "A kit", "version": "", "agents": ["Acme CLI"],
               "parts": {"skills": 2, "mcp": 1}, "enabled": false, "update": true}
            ]},
            "artifacts": {"items": []},
            "memory": {
              "items": [
                {"id": "m1", "kind": "preference", "status": "active", "pinned": true, "scope": "everywhere", "scope_agent": "",
                 "tags": ["style", "tabs"], "from": "Acme CLI", "updated": "2026-01-01T00:00:00Z", "used": "2026-01-02T00:00:00Z", "uses": 7},
                {"id": "m2", "kind": "fact", "status": "active", "pinned": false, "scope": "agent", "scope_agent": "Zeta",
                 "tags": [], "from": "", "updated": "2026-01-01T05:00:00Z", "used": null, "uses": 0},
                {"id": "m3", "kind": "fact", "status": "retired", "tags": ["old"], "uses": 2}
              ],
              "total": 3, "kinds": {"preference": 1, "fact": 2}, "statuses": {"active": 2, "retired": 1}, "suggestions": 1,
              "semantic": {"on": true, "installed": true, "read": 2, "of": 3, "size_mb": 90},
              "distill": {"on": true, "last": "2026-01-02T00:00:00Z", "model": "model-a"},
              "claudemem": {"new": 0}
            },
            "shared": {"items": []}
          },
          "counts": {"skills": 1, "subagents": 0, "commands": 0, "rules": 2, "hooks": 0, "projects": 1, "plugins": 2, "artifacts": 0, "memory": 3, "shared": 0},
          "total": 9, "agents": 4, "dashboard_url": "http://magpie.example:3430"
        }
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(sample).decodeMagpie<LibraryReply>()

    @Test
    fun decodesEverySection() {
        val r = reply()
        assertEquals(9, r.total)
        assertEquals(4, r.agents)
        assertEquals(1, r.count(LibraryKind.Skills))
        assertEquals("github", r.section(LibraryKind.Skills).items[0].sourceKind)
        assertEquals(3, r.section(LibraryKind.Skills).found)
        val rules = r.section(LibraryKind.Rules)
        assertTrue(rules.items[0].instructions && !rules.items[0].on && rules.items[0].empty)
        assertTrue(rules.items[1].on)
        assertEquals(2, rules.agentFiles.size)
        val mem = r.section(LibraryKind.Memory)
        assertEquals(90, mem.semantic!!.sizeMb)
        assertEquals("model-a", mem.distill!!.model)
        assertNull(mem.items[1].used)
        assertEquals(listOf("fact" to 2, "preference" to 1), mem.memoryKinds())
        assertEquals(2, r.activeMemories())
        assertEquals(1 to 1, r.pluginOrigins())
        assertEquals(mapOf("hook" to 3), r.section(LibraryKind.Plugins).items[0].parts)
        assertTrue(!r.section(LibraryKind.Plugins).items[1].enabled)
        assertEquals(1 + 2 + 1, r.givenTotal)
    }

    @Test
    fun aReplyWithoutSectionsIsEmpty() {
        val r = MagpieApi.parseReply("""{"errors": ["library: down"], "sections": null}""").decodeMagpie<LibraryReply>()
        assertNull(r.sections)
        assertTrue(r.allEntries().isEmpty())
        assertEquals(0, r.count(LibraryKind.Memory))
    }

    @Test
    fun searchesAndFilters() {
        val r = reply()
        assertEquals(listOf("skills|pdf-tools"), r.search("PDF").map { it.key })
        assertEquals(listOf("memory|m1"), r.search("tabs style").map { it.key })
        assertEquals(setOf("skills|pdf-tools", "plugins|lib:kit", "memory|m1"), r.search("acme").map { it.key }.toSet())
        assertTrue(r.search("  ").isEmpty())
        assertEquals(listOf("m2", "m3"), r.list(LibraryKind.Memory, "fact").map { it.item.id })
        assertEquals(3, r.list(LibraryKind.Memory, null).size)
    }

    @Test
    fun breaksSectionsDown() {
        val r = reply()
        assertEquals(listOf("fact" to 2, "preference" to 1), libraryBreakdown(r.section(LibraryKind.Memory).items, LibraryKind.Memory.breakdown()))
        assertEquals(setOf("Zeta" to 1, "" to 1), libraryBreakdown(r.section(LibraryKind.Plugins).items, LibraryKind.Plugins.breakdown()).toSet())
        assertEquals(setOf("instructions" to 1, "rule" to 1), libraryBreakdown(r.section(LibraryKind.Rules).items, LibraryKind.Rules.breakdown()).toSet())
        assertEquals(listOf("Acme CLI" to 1), libraryBreakdown(r.section(LibraryKind.Skills).items, LibraryKind.Skills.breakdown()))
        assertEquals(listOf("m1", "m3", "m2"), libraryTop(r.entries(LibraryKind.Memory)).map { it.item.id })
    }

    @Test
    fun decodesAnItemAndSplitsFrontMatter() {
        val item = MagpieApi.parseReply(
            """{"kind": "skills", "id": "pdf-tools", "title": "pdf-tools", "format": "markdown", "size": 30, "truncated": false,
               "text": "---\nname: pdf-tools\ndescription: \"Read PDFs\"\n---\n# Use\nRun it.", "file": "SKILL.md", "files": ["SKILL.md", "run.py"]}""",
        ).decodeMagpie<LibraryItemReply>()
        assertEquals(listOf("SKILL.md", "run.py"), item.files)
        val md = librarySplitFrontMatter(item.text!!)
        assertEquals(listOf("name" to "pdf-tools", "description" to "Read PDFs"), md.front)
        assertEquals("# Use\nRun it.", md.body)
        assertEquals(LibraryMarkdown(emptyList(), "plain"), librarySplitFrontMatter("plain"))
        assertEquals(LibraryMarkdown(emptyList(), "---\nno end"), librarySplitFrontMatter("---\nno end"))

        val gone = MagpieApi.parseReply("""{"errors": ["That item is not in the library any more"], "kind": "memory", "id": "x", "text": null}""")
        assertNull(gone.decodeMagpie<LibraryItemReply>().text)
        assertEquals(1, gone.magpieErrors.size)
    }
}
