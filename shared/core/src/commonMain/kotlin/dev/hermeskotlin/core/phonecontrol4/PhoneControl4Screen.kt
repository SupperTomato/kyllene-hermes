package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.entry3.Entry3ScreenPrivacy

/** A rectangle on screen, in pixels. */
data class ControlBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val area: Long get() = (right - left).toLong().coerceAtLeast(0) * (bottom - top).toLong().coerceAtLeast(0)
    val empty: Boolean get() = right <= left || bottom <= top

    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

/**
 * One thing on screen, as either way to the screen reads it (the accessibility service's tree, or Shizuku's UI dump):
 * flattened in drawing order, password fields and everything under them already left out.
 */
data class ControlNode(
    val text: String?,
    val description: String?,
    val kind: String,
    val viewId: String?,
    val app: String?,
    val bounds: ControlBounds,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val focused: Boolean = false,
    val hint: String? = null,
) {
    /** What it says: its text, else its description. */
    val label: String? get() = text?.trim()?.takeIf { it.isNotEmpty() } ?: description?.trim()?.takeIf { it.isNotEmpty() }
}

/** What the screen shows now, and what Luna could tell about it. */
data class ControlScreenState(
    /** The app in front, by package. */
    val app: String?,
    val nodes: List<ControlNode>,
    /** Whether the window in front is marked secure (no screenshots), or null when that couldn't be told. */
    val secure: Boolean?,
    /** Whether the field with the cursor is a password field (left out of [nodes]). */
    val passwordFocused: Boolean = false,
)

object PhoneControl4Screen {
    private const val MAX_LABEL = 120

    /**
     * The screen as lines the agent reads: `x,y Kind "label" [tap, type, scroll, focused]`, codes masked (as the
     * assistant's screen reading does), blank and repeated lines dropped, at most [limit].
     */
    fun lines(nodes: List<ControlNode>, limit: Int): Pair<List<String>, Boolean> {
        val said = nodes.filter { !it.bounds.empty && (it.label != null || it.editable || it.scrollable) }
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        var previous: String? = null
        for (node in said) {
            if (out.size >= limit) return out to true
            val raw = node.label?.replace('\n', ' ')?.take(MAX_LABEL)
            val masked = raw?.let { Entry3ScreenPrivacy.maskCodes(it, previous) }
            previous = raw
            val flags = buildList {
                if (node.clickable) add("tap")
                if (node.editable) add("type")
                if (node.scrollable) add("scroll")
                if (node.focused) add("focused")
            }
            val kind = node.kind.substringAfterLast('.').ifEmpty { "View" }
            val line = buildString {
                append(node.bounds.centerX).append(',').append(node.bounds.centerY).append(' ').append(kind)
                if (masked != null) append(" \"").append(masked).append('"')
                else if (node.editable) node.hint?.takeIf { it.isNotBlank() }?.let { append(" (hint \"").append(it.take(MAX_LABEL)).append("\")") }
                if (flags.isNotEmpty()) append(" [").append(flags.joinToString(", ")).append(']')
            }
            // The same thing at the same place, reported twice by the tree (a view and its wrapper): once.
            if (seen.add(line)) out += line
        }
        return out to false
    }

    /** The smallest thing that can be tapped under [x],[y], else the smallest thing there at all. */
    fun nodeAt(nodes: List<ControlNode>, x: Float, y: Float): ControlNode? {
        val under = nodes.filter { !it.bounds.empty && it.bounds.contains(x, y) }
        return under.filter { it.clickable || it.editable }.minByOrNull { it.bounds.area } ?: under.minByOrNull { it.bounds.area }
    }

    /**
     * What a tap at [x],[y] would press, in words: the thing's own label, else the nearest label inside it (a button
     * whose text is a child). Used to tell a Send or Pay button before it's tapped.
     */
    fun labelAt(nodes: List<ControlNode>, x: Float, y: Float): String? {
        val target = nodeAt(nodes, x, y) ?: return null
        val own = listOfNotNull(target.label, target.viewId?.substringAfterLast('/'))
        val inside = nodes.filter { it !== target && it.label != null && target.bounds.containsBounds(it.bounds) }.mapNotNull { it.label }
        return (own + inside.take(4)).joinToString(" ").takeIf { it.isNotBlank() }
    }

    /** The thing whose label is [text] (exactly, else containing it), visible, tappable ones first. */
    fun findByText(nodes: List<ControlNode>, text: String): ControlNode? {
        val wanted = text.trim()
        val visible = nodes.filter { !it.bounds.empty && it.label != null }
        val exact = visible.filter { it.label.equals(wanted, ignoreCase = true) }
        val near = exact.ifEmpty { visible.filter { it.label!!.contains(wanted, ignoreCase = true) } }
        return near.firstOrNull { it.clickable } ?: near.firstOrNull()
    }

    /** The field that has the cursor. */
    fun focusedField(nodes: List<ControlNode>): ControlNode? = nodes.firstOrNull { it.editable && it.focused }

    private fun ControlBounds.containsBounds(other: ControlBounds): Boolean =
        other.left >= left && other.right <= right && other.top >= top && other.bottom <= bottom
}

/**
 * Shizuku's UI dump (`uiautomator dump`) read into [ControlNode]s, by hand: no XML library in common code, and the dump's
 * shape is fixed (`<node attr="value" ...>` nested, values escaped). Password fields and everything under them are left
 * out, as the accessibility path does.
 */
object PhoneControl4UiXml {
    fun parse(xml: String): List<ControlNode> {
        val out = ArrayList<ControlNode>()
        var i = 0
        var depth = 0
        // The depth of an open password node, whose subtree is skipped; -1 when none is open.
        var skipFrom = -1
        val n = xml.length
        while (i < n) {
            val lt = xml.indexOf('<', i)
            if (lt < 0) break
            when {
                xml.startsWith("</node", lt) -> {
                    depth--
                    if (skipFrom >= 0 && depth <= skipFrom) skipFrom = -1
                    i = (xml.indexOf('>', lt).takeIf { it >= 0 } ?: n) + 1
                }
                xml.startsWith("<node", lt) && lt + 5 < n && (xml[lt + 5] == ' ' || xml[lt + 5] == '>' || xml[lt + 5] == '/') -> {
                    val (attrs, end, selfClosing) = readAttributes(xml, lt + 5)
                    i = end
                    val password = attrs["password"] == "true"
                    if (skipFrom < 0 && password) skipFrom = depth
                    if (skipFrom < 0) node(attrs)?.let { out += it }
                    if (!selfClosing) depth++ else if (skipFrom == depth) skipFrom = -1
                }
                else -> i = lt + 1
            }
        }
        return out
    }

    /** Whether the dump's focused field is a password field. */
    fun passwordFocused(xml: String): Boolean {
        var i = 0
        while (true) {
            val lt = xml.indexOf("<node", i)
            if (lt < 0) return false
            val (attrs, end, _) = readAttributes(xml, lt + 5)
            if (attrs["password"] == "true" && attrs["focused"] == "true") return true
            i = end.coerceAtLeast(lt + 5)
        }
    }

    private fun node(a: Map<String, String>): ControlNode? {
        val bounds = parseBounds(a["bounds"] ?: return null) ?: return null
        return ControlNode(
            text = a["text"]?.takeIf { it.isNotEmpty() },
            description = a["content-desc"]?.takeIf { it.isNotEmpty() },
            kind = a["class"].orEmpty(),
            viewId = a["resource-id"]?.takeIf { it.isNotEmpty() },
            app = a["package"]?.takeIf { it.isNotEmpty() },
            bounds = bounds,
            clickable = a["clickable"] == "true" || a["long-clickable"] == "true",
            editable = a["class"]?.endsWith("EditText") == true,
            scrollable = a["scrollable"] == "true",
            focused = a["focused"] == "true",
            hint = a["hint"]?.takeIf { it.isNotEmpty() },
        )
    }

    /** `[0,0][1080,2400]`. */
    internal fun parseBounds(s: String): ControlBounds? {
        val numbers = ArrayList<Int>(4)
        var current = -1
        for (c in s) {
            if (c.isDigit()) {
                current = (if (current < 0) 0 else current) * 10 + (c - '0')
                if (current > 1_000_000) return null
            } else if (current >= 0) {
                numbers += current
                current = -1
            }
        }
        if (current >= 0) numbers += current
        if (numbers.size != 4) return null
        return ControlBounds(numbers[0], numbers[1], numbers[2], numbers[3])
    }

    /** The attributes from [start] up to the tag's end; the index after it, and whether it closed itself (`/>`). */
    private fun readAttributes(xml: String, start: Int): Triple<Map<String, String>, Int, Boolean> {
        val attrs = HashMap<String, String>()
        var i = start
        val n = xml.length
        while (i < n) {
            val c = xml[i]
            when {
                c == '>' -> return Triple(attrs, i + 1, false)
                c == '/' && i + 1 < n && xml[i + 1] == '>' -> return Triple(attrs, i + 2, true)
                c.isWhitespace() || c == '/' -> i++
                else -> {
                    val eq = xml.indexOf('=', i)
                    if (eq < 0) return Triple(attrs, n, true)
                    val name = xml.substring(i, eq).trim()
                    var q = eq + 1
                    while (q < n && xml[q].isWhitespace()) q++
                    if (q >= n || (xml[q] != '"' && xml[q] != '\'')) return Triple(attrs, n, true)
                    val quote = xml[q]
                    val close = xml.indexOf(quote, q + 1)
                    if (close < 0) return Triple(attrs, n, true)
                    attrs[name] = unescape(xml.substring(q + 1, close))
                    i = close + 1
                }
            }
        }
        return Triple(attrs, n, true)
    }

    internal fun unescape(s: String): String {
        if ('&' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '&') {
                out.append(c)
                i++
                continue
            }
            val semi = s.indexOf(';', i)
            if (semi < 0 || semi - i > 10) {
                out.append(c)
                i++
                continue
            }
            val entity = s.substring(i + 1, semi)
            val decoded: String? = when {
                entity == "amp" -> "&"
                entity == "lt" -> "<"
                entity == "gt" -> ">"
                entity == "quot" -> "\""
                entity == "apos" -> "'"
                entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)?.let(::codePoint)
                entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let(::codePoint)
                else -> null
            }
            if (decoded == null) {
                out.append(c)
                i++
            } else {
                out.append(decoded)
                i = semi + 1
            }
        }
        return out.toString()
    }

    private fun codePoint(cp: Int): String? = when {
        cp < 0 || cp > 0x10FFFF -> null
        cp < 0x10000 -> cp.toChar().toString()
        else -> {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        }
    }
}
