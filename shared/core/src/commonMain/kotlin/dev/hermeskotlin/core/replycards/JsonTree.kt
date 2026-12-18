package dev.hermeskotlin.core.replycards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A JSON block of a reply read as a tree (round 4, replies4), for the view that folds and unfolds its objects and
 * arrays. Only real JSON (an object or an array at the top) is read, up to [JsonTree.MAX_SOURCE] characters,
 * [JsonTree.MAX_DEPTH] levels and [JsonTree.MAX_NODES] values; anything else is null and the block stays code.
 */
class JsonTreeNode(
    /** The key in its object, the index in its array, or null for the top. */
    val key: String?,
    /** Where it is from the top (`$.items[2].name`), which also names it for folding. */
    val path: String,
    val kind: Kind,
    /** A leaf's value as JSON writes it (strings in quotes); empty for an object or array. */
    val value: String,
    val children: List<JsonTreeNode>,
    val depth: Int,
    /** A leaf's value without JSON's quotes and escapes: what a copy takes. */
    val plain: String = value,
) {
    enum class Kind { Object, Array, Text, Number, Boolean, Null }

    val container: Boolean get() = kind == Kind.Object || kind == Kind.Array
}

/** One row of the tree as drawn: a node, how deep, and whether it is open; or a "N more" row for a long list. */
sealed interface JsonTreeRow {
    val depth: Int

    data class Node(val node: JsonTreeNode, val open: Boolean) : JsonTreeRow {
        override val depth: Int get() = node.depth
    }

    data class More(val parentPath: String, val hidden: Int, override val depth: Int) : JsonTreeRow
}

object JsonTree {
    const val MAX_SOURCE = 200_000
    const val MAX_DEPTH = 64
    const val MAX_NODES = 20_000

    /** Children shown under one node before a "N more" row. */
    const val MAX_CHILDREN_SHOWN = 300

    private val json = Json { isLenient = false }

    /** Whether a fence of [language] holding [code] is JSON this can draw: cheap, for showing the button. */
    fun looksLikeJson(language: String?, code: String): Boolean {
        val lang = language?.lowercase()?.trim().orEmpty()
        if (lang != "json" && lang != "jsonc" && lang != "geojson" && lang != "") return false
        if (code.length > MAX_SOURCE) return false
        val first = code.firstOrNull { !it.isWhitespace() } ?: return false
        return first == '{' || first == '['
    }

    /** The tree of [code], or null when it isn't an object or array this can read within its limits. */
    fun parse(code: String): JsonTreeNode? = runCatching {
        if (code.length > MAX_SOURCE || depthOf(code) > MAX_DEPTH) return null
        val element = json.parseToJsonElement(code)
        if (element !is JsonObject && element !is JsonArray) return null
        val count = intArrayOf(0)
        val root = build(element, key = null, path = "$", depth = 0, count = count)
        if (count[0] > MAX_NODES) null else root
    }.getOrNull()

    /** How deep the brackets of [code] go, outside strings: a cheap check before anything recurses. */
    fun depthOf(code: String): Int {
        var depth = 0
        var deepest = 0
        var inString = false
        var i = 0
        while (i < code.length) {
            val c = code[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > deepest) deepest = depth
                }
                '}', ']' -> depth--
            }
            i++
        }
        return deepest
    }

    private fun build(element: JsonElement, key: String?, path: String, depth: Int, count: IntArray): JsonTreeNode {
        count[0]++
        if (count[0] > MAX_NODES) return JsonTreeNode(key, path, JsonTreeNode.Kind.Null, "…", emptyList(), depth)
        return when (element) {
            is JsonObject -> JsonTreeNode(
                key, path, JsonTreeNode.Kind.Object, "",
                element.entries.map { (k, v) -> build(v, k, path + keyPath(k), depth + 1, count) },
                depth,
            )
            is JsonArray -> JsonTreeNode(
                key, path, JsonTreeNode.Kind.Array, "",
                element.mapIndexed { i, v -> build(v, i.toString(), "$path[$i]", depth + 1, count) },
                depth,
            )
            JsonNull -> JsonTreeNode(key, path, JsonTreeNode.Kind.Null, "null", emptyList(), depth)
            is JsonPrimitive -> {
                val kind = when {
                    element.isString -> JsonTreeNode.Kind.Text
                    element.content == "true" || element.content == "false" -> JsonTreeNode.Kind.Boolean
                    else -> JsonTreeNode.Kind.Number
                }
                JsonTreeNode(key, path, kind, element.toString(), emptyList(), depth, plain = element.content)
            }
        }
    }

    private fun keyPath(key: String): String =
        if (key.isNotEmpty() && key.all { it.isLetterOrDigit() || it == '_' } && !key.first().isDigit()) ".$key" else "[${Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(key))}]"

    /** The paths open at first: the top and its children, all of a small tree. */
    fun initiallyOpen(root: JsonTreeNode): Set<String> {
        val all = containers(root)
        return if (all.size <= 12) all.toSet() else all.filter { it.count { c -> c == '.' || c == '[' } <= 1 }.toSet()
    }

    /** Every object's and array's path, in order. */
    fun containers(root: JsonTreeNode): List<String> {
        val out = ArrayList<String>()
        val stack = ArrayDeque<JsonTreeNode>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            if (!n.container) continue
            out += n.path
            for (i in n.children.indices.reversed()) stack.addLast(n.children[i])
        }
        return out
    }

    /**
     * The rows to draw with [open] paths unfolded, depth first without recursing; a node with more than
     * [MAX_CHILDREN_SHOWN] children shows that many unless its path is in [showAll], then a [JsonTreeRow.More].
     */
    fun rows(root: JsonTreeNode, open: Set<String>, showAll: Set<String> = emptySet()): List<JsonTreeRow> {
        val out = ArrayList<JsonTreeRow>()
        val stack = ArrayDeque<JsonTreeRow>()
        stack.addLast(JsonTreeRow.Node(root, root.path in open))
        while (stack.isNotEmpty()) {
            val row = stack.removeLast()
            out += row
            if (row !is JsonTreeRow.Node || !row.open) continue
            val kids = row.node.children
            val shown = if (row.node.path in showAll) kids.size else minOf(kids.size, MAX_CHILDREN_SHOWN)
            if (shown < kids.size) stack.addLast(JsonTreeRow.More(row.node.path, kids.size - shown, row.node.depth + 1))
            for (i in (0 until shown).reversed()) stack.addLast(JsonTreeRow.Node(kids[i], kids[i].path in open))
        }
        return out
    }

    /** How many values (leaves and containers) and how many levels deep. */
    fun size(root: JsonTreeNode): Pair<Int, Int> {
        var nodes = 0
        var deepest = 0
        val stack = ArrayDeque<JsonTreeNode>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            nodes++
            if (n.depth > deepest) deepest = n.depth
            n.children.forEach(stack::addLast)
        }
        return nodes to deepest + 1
    }
}
