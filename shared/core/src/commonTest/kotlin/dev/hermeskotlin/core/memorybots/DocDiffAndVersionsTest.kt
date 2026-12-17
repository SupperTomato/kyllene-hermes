package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.chat.DiffLineKind
import dev.hermeskotlin.core.chat.parseUnifiedDiff
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DocDiffAndVersionsTest {

    @Test
    fun countsAddedAndRemovedLinesAndWritesAUnifiedDiffTheViewReads() {
        val old = "# Persona\nYou are calm.\nYou answer briefly.\nSign off politely."
        val new = "# Persona\nYou are cheerful.\nYou answer briefly.\nUse metric units.\nSign off politely."
        val diff = DocDiff.of(old, new)
        assertEquals(2, diff.added)
        assertEquals(1, diff.removed)
        val files = parseUnifiedDiff(diff.unified("SOUL.md"))
        assertEquals(1, files.size)
        assertEquals("SOUL.md", files[0].path)
        val lines = files[0].lines
        assertEquals(listOf("You are cheerful.", "Use metric units."), lines.filter { it.kind == DiffLineKind.Added }.map { it.text })
        assertEquals(listOf("You are calm."), lines.filter { it.kind == DiffLineKind.Removed }.map { it.text })
        assertEquals(2, lines.first { it.kind == DiffLineKind.Removed }.oldNumber)
        assertTrue(DocDiff.of("same", "same").unchanged)
        assertEquals("", DocDiff.of("same", "same").unified("x"))
    }

    @Test
    fun splitsFarApartChangesIntoHunks() {
        val old = (1..30).joinToString("\n") { "line $it" }
        val new = old.replace("line 2\n", "line two\n").replace("line 28", "line twenty-eight")
        val text = DocDiff.of(old, new).unified("f", context = 2)
        assertEquals(2, text.lines().count { it.startsWith("@@") })
    }

    @Test
    fun keepsTwelveVersionsPerDocumentNewestFirstAndSkipsRepeats() = runTest {
        var clock = 0L
        val versions = DocumentVersions(InMemoryKeyValueStore()) { ++clock }
        val soul = DocRef("https://gw", "work", DocKind.Soul, "SOUL.md")
        repeat(15) { versions.capture(soul, "text $it") }
        versions.capture(soul, "text 14")
        versions.capture(soul, "  ")
        val kept = versions.list(soul)
        assertEquals(DocumentVersions.MAX_VERSIONS, kept.size)
        assertEquals("text 14", kept.first().text)
        assertEquals("text 3", kept.last().text)
        // Another profile's SOUL is another document.
        assertTrue(versions.list(soul.copy(profile = "home")).isEmpty())
        versions.clear(soul)
        assertTrue(versions.list(soul).isEmpty())
    }

    @Test
    fun dropsTheLeastRecentlyChangedDocumentPastTheLimit() = runTest {
        var clock = 0L
        val versions = DocumentVersions(InMemoryKeyValueStore()) { ++clock }
        val docs = (0..DocumentVersions.MAX_DOCS).map { DocRef("gw", null, DocKind.Skill, "skill-$it") }
        docs.forEach { versions.capture(it, "v1 of ${it.path}") }
        assertTrue(versions.list(docs.first()).isEmpty())
        assertEquals(1, versions.list(docs.last()).size)
    }

    @Test
    fun presetsAndDraftsStayPerGatewayAndBot() = runTest {
        val personas = PersonaStore(InMemoryKeyValueStore()) { 1L }
        personas.savePreset("gw", "Calm", "You are calm.")
        personas.savePreset("gw", "Calm", "You are very calm.")
        assertEquals(listOf("You are very calm."), personas.presets("gw").map { it.text })
        assertTrue(personas.presets("other").isEmpty())
        personas.keepDraft("gw", "work", "draft", "base")
        assertEquals("base", personas.draft("gw", "work")?.base)
        personas.keepDraft("gw", "work", "base", "base")
        assertEquals(null, personas.draft("gw", "work"))
    }
}
