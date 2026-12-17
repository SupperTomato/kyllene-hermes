package dev.hermeskotlin.designsystem.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MarkdownPreparationTest {
    @Test
    fun aPreparationStandsInForItsStreamingContinuationOnly() {
        val prepared = PreparedMarkdown("Hello", "HELLO")
        assertEquals("HELLO", prepared.visibleFor("Hello", streaming = false))
        assertEquals("HELLO", prepared.visibleFor("Hello, world", streaming = true))
        assertNull(prepared.visibleFor("Hello, world", streaming = false))
        assertNull(prepared.visibleFor("Bye", streaming = true))
    }

    @Test
    fun theCacheKeepsTheNewestWithinItsBudget() {
        val cache = MarkdownPreparationCache(maxEntries = 2, maxCharacters = 100)
        cache.put(PreparedMarkdown("a", "A"))
        cache.put(PreparedMarkdown("b", "B"))
        cache.cached("a") // a is now the newest
        cache.put(PreparedMarkdown("c", "C"))
        assertNull(cache.cached("b"))
        assertEquals("A", cache.cached("a")?.content)
        // Too big for the budget: not kept, and nothing pushed out for it.
        cache.put(PreparedMarkdown("x".repeat(80), "y".repeat(80)))
        assertEquals(2, cache.size)
    }
}
