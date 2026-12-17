package dev.hermeskotlin.ui.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Markdown3ProvenanceTest {

    @Test
    fun anExplicitConfidenceLineWins() {
        val p = markdown3Provenance("Answer.\n\n**Confidence:** low — single source", emptyList())
        assertEquals(Markdown3Confidence.Low, p.confidence)
    }

    @Test
    fun hedgingReadsAsLow() {
        assertEquals(Markdown3Confidence.Low, markdown3Provenance("I couldn't verify this, but it seems so.", emptyList()).confidence)
    }

    @Test
    fun twoSourcesOrAWebLookupReadAsHigh() {
        val reply = "See [A](https://a.example/x) and https://b.example/y."
        val p = markdown3Provenance(reply, emptyList())
        assertEquals(Markdown3Confidence.High, p.confidence)
        assertEquals(listOf("https://a.example/x", "https://b.example/y"), p.sources.map { it.url })
        assertEquals(Markdown3Confidence.High, markdown3Provenance("Plain answer.", listOf("web_search")).confidence)
    }

    @Test
    fun footnotesComeFirstAndAddressesOnce() {
        val reply = "Up.[^1] Also [again](https://e.example/p).\n\n[^1]: [Pricing](https://e.example/p) — Example"
        val p = markdown3Provenance(reply, emptyList())
        assertEquals(1, p.sources.size)
        assertEquals("Pricing", p.sources.single().title)
    }

    @Test
    fun linksInCodeAndPicturesAreNotSources() {
        val reply = "```\ncurl https://api.example/v1\n```\n![chart](https://img.example/c.png)"
        assertTrue(markdown3Provenance(reply, emptyList()).sources.isEmpty())
    }

    @Test
    fun memoryAndToolsAreListed() {
        val p = markdown3Provenance("Done.", listOf("memory", "terminal", "terminal"))
        assertTrue(p.fromMemory)
        assertEquals(listOf("memory", "terminal"), p.tools)
        assertNull(p.confidence)
    }

    @Test
    fun aBareReplyHasNothing() {
        assertTrue(markdown3Provenance("Sure.", emptyList()).isEmpty)
    }
}
