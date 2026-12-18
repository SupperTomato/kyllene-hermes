package dev.hermeskotlin.core.replycards

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonTreeTest {
    private val sample = """{"name":"Luna","tags":["a","b"],"size":{"w":3,"h":4.5},"ok":true,"none":null,"odd key":"x\"y"}"""

    @Test
    fun readsObjectsArraysAndLeaves() {
        val root = assertNotNull(JsonTree.parse(sample))
        assertEquals(JsonTreeNode.Kind.Object, root.kind)
        assertEquals(listOf("name", "tags", "size", "ok", "none", "odd key"), root.children.map { it.key })
        val name = root.children[0]
        assertEquals(JsonTreeNode.Kind.Text, name.kind)
        assertEquals("\"Luna\"", name.value)
        assertEquals("Luna", name.plain)
        assertEquals("$.name", name.path)
        assertEquals("$.tags[1]", root.children[1].children[1].path)
        assertEquals(JsonTreeNode.Kind.Number, root.children[2].children[1].kind)
        assertEquals(JsonTreeNode.Kind.Boolean, root.children[3].kind)
        assertEquals(JsonTreeNode.Kind.Null, root.children[4].kind)
        assertEquals("$[\"odd key\"]", root.children[5].path)
        assertEquals("x\"y", root.children[5].plain)
    }

    @Test
    fun rowsFollowWhatIsOpen() {
        val root = assertNotNull(JsonTree.parse(sample))
        val closed = JsonTree.rows(root, open = emptySet())
        assertEquals(1, closed.size)
        val top = JsonTree.rows(root, open = setOf("$"))
        assertEquals(7, top.size)
        val all = JsonTree.rows(root, open = JsonTree.containers(root).toSet())
        assertEquals(JsonTree.size(root).first, all.size)
        assertEquals(listOf(0, 1, 1, 2, 2, 1, 2, 2, 1, 1, 1), all.map { it.depth })
    }

    @Test
    fun aSmallTreeOpensWholeAndABigOneAtItsTop() {
        val small = assertNotNull(JsonTree.parse(sample))
        assertEquals(JsonTree.containers(small).toSet(), JsonTree.initiallyOpen(small))
        val big = assertNotNull(JsonTree.parse("[" + (1..20).joinToString(",") { """{"i":$it,"in":{"x":[1]}}""" } + "]"))
        val open = JsonTree.initiallyOpen(big)
        assertTrue("$" in open)
        assertTrue("$[0]" in open)
        assertFalse("$[0].in" in open)
    }

    @Test
    fun aLongListShowsAMoreRow() {
        val root = assertNotNull(JsonTree.parse((0 until 1000).joinToString(",", "[", "]")))
        val rows = JsonTree.rows(root, setOf("$"))
        assertEquals(JsonTree.MAX_CHILDREN_SHOWN + 2, rows.size)
        val more = assertIs<JsonTreeRow.More>(rows.last())
        assertEquals(1000 - JsonTree.MAX_CHILDREN_SHOWN, more.hidden)
        assertEquals(1001, JsonTree.rows(root, setOf("$"), showAll = setOf("$")).size)
    }

    @Test
    fun onlyObjectsAndArraysWithinLimits() {
        assertNull(JsonTree.parse("42"))
        assertNull(JsonTree.parse("\"text\""))
        assertNull(JsonTree.parse("{not json}"))
        assertNull(JsonTree.parse("{\"a\":1,}"), "strict JSON only")
        assertNull(JsonTree.parse("[".repeat(100) + "]".repeat(100)), "too deep")
        assertNull(JsonTree.parse("[".repeat(200_000)), "deep and broken, and nothing recursed")
        assertNull(JsonTree.parse((0 until 25_000).joinToString(",", "[", "]")), "too many values")
    }

    @Test
    fun theButtonShowsForJsonLookingBlocks() {
        assertTrue(JsonTree.looksLikeJson("json", " {\"a\":1}"))
        assertTrue(JsonTree.looksLikeJson(null, "[1,2]"))
        assertFalse(JsonTree.looksLikeJson("kotlin", "{ }"))
        assertFalse(JsonTree.looksLikeJson("json", "plain"))
        assertEquals(3, JsonTree.depthOf("""{"a":[{"b":"[[[[["}]}"""))
    }
}
