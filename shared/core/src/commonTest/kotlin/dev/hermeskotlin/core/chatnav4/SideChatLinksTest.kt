package dev.hermeskotlin.core.chatnav4

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SideChatLinksTest {
    @Test
    fun aSideChatKnowsItsWayBackAndItsParentListsIt() = runTest {
        val kv = InMemoryKeyValueStore()
        val store = SideChatLinkStore(kv)
        store.link("child", SideChatLink("parent", "Trip to Kyoto", "Day one", at = 2))
        store.link("child2", SideChatLink("parent", "Trip to Kyoto", "Day two", at = 5))
        val again = SideChatLinkStore(kv).also { it.load() }
        assertEquals("parent", again.links.value.getValue("child").parentId)
        assertEquals(listOf("child2", "child"), sideChatsOf(again.links.value, "parent").map { it.first })
    }

    @Test
    fun noChatBecomesItsOwnSideChatOrLoops() = runTest {
        val store = SideChatLinkStore(InMemoryKeyValueStore())
        store.link("a", SideChatLink("a"))
        assertTrue(store.links.value.isEmpty())
        store.link("b", SideChatLink("a"))
        store.link("c", SideChatLink("b"))
        // a under c would make a loop: refused.
        store.link("a", SideChatLink("c"))
        assertEquals(setOf("b", "c"), store.links.value.keys)
        assertEquals(listOf("b", "a"), sideChatLineage(store.links.value, "c"))
    }

    @Test
    fun goneChatsTakeTheirLinksWithThem() = runTest {
        val store = SideChatLinkStore(InMemoryKeyValueStore())
        store.link("b", SideChatLink("a"))
        store.link("d", SideChatLink("c"))
        // The parent of d went: d is a chat of its own in the list again.
        store.forget(listOf("c"))
        assertEquals(setOf("b"), store.links.value.keys)
        store.unlink("b")
        assertTrue(store.links.value.isEmpty())
    }

    @Test
    fun theOpeningQuoteIsMarkdownQuoteLines() {
        assertEquals("> Day one: Fushimi Inari\n> Day two: Arashiyama\n\n", sideChatQuote("Day one: Fushimi Inari\nDay two: Arashiyama"))
        assertEquals("", sideChatQuote("   "))
        val long = sideChatQuote("x".repeat(700), maxChars = 600)
        assertTrue(long.startsWith("> " + "x".repeat(600) + "\u2026"))
    }
}
