package dev.hermeskotlin.core.replycards

/**
 * A Mermaid diagram read from a reply's ```mermaid block, for drawing natively (no WebView, no script): flowcharts and
 * graphs, state diagrams (drawn as flowcharts), sequence diagrams and pie charts. Anything else, or anything that
 * doesn't parse, is null and stays code. Scanned by hand, a line at a time: linear in the block's length, no regex
 * loops, no recursion, and capped in size so a huge block can't make a huge drawing.
 */
sealed interface MermaidDiagram {
    enum class Direction { Down, Up, Right, Left }

    enum class Shape { Rect, Round, Stadium, Subroutine, Cylinder, Circle, Diamond, Hexagon, Slant, Start, End }

    data class Node(val id: String, val label: String, val shape: Shape)

    data class Edge(val from: String, val to: String, val label: String = "", val dotted: Boolean = false, val thick: Boolean = false, val arrow: Boolean = true, val bothEnds: Boolean = false)

    data class Flow(val direction: Direction, val nodes: List<Node>, val edges: List<Edge>) : MermaidDiagram

    data class Message(val from: String, val to: String, val text: String, val dashed: Boolean, val arrow: Boolean)

    data class Note(val over: List<String>, val text: String)

    /** A step of a sequence diagram, top to bottom: a message or a note. */
    sealed interface Step

    data class MessageStep(val message: Message) : Step

    data class NoteStep(val note: Note) : Step

    data class Participant(val id: String, val label: String, val actor: Boolean)

    data class Sequence(val participants: List<Participant>, val steps: List<Step>) : MermaidDiagram

    data class Slice(val label: String, val value: Double)

    data class Pie(val title: String, val slices: List<Slice>, val showData: Boolean) : MermaidDiagram
}

object MermaidParser {
    const val MAX_NODES = 120
    const val MAX_EDGES = 240
    const val MAX_STEPS = 200
    const val MAX_SOURCE = 40_000

    private val KEYWORDS = listOf("graph", "flowchart", "sequenceDiagram", "pie", "stateDiagram", "stateDiagram-v2")

    /** Whether a block with no language (or `text`) is Mermaid all the same: its first line starts with a diagram keyword. */
    fun looksLikeMermaid(code: String): Boolean {
        val first = firstLine(code) ?: return false
        val word = first.substringBefore(' ').substringBefore('\t')
        return word in KEYWORDS
    }

    /** The diagram [code] describes, or null when it isn't one drawn here or doesn't parse. */
    fun parse(code: String): MermaidDiagram? {
        if (code.length > MAX_SOURCE) return null
        val lines = statements(code)
        if (lines.isEmpty()) return null
        val head = lines.first()
        val word = head.substringBefore(' ')
        return runCatching {
            when (word) {
                "graph", "flowchart" -> flow(head, lines.drop(1))
                "stateDiagram", "stateDiagram-v2" -> state(lines.drop(1))
                "sequenceDiagram" -> sequence(lines.drop(1))
                "pie" -> pie(head, lines.drop(1))
                else -> null
            }
        }.getOrNull()
    }

    private fun firstLine(code: String): String? {
        for (raw in code.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("%%") || line == "---") continue
            return line
        }
        return null
    }

    /** The block's lines, trimmed, without comments, blank lines or a front-matter block; `;` also ends a statement. */
    private fun statements(code: String): List<String> {
        val out = ArrayList<String>()
        var frontMatter = false
        var seenContent = false
        for (raw in code.lineSequence()) {
            val line = raw.trim()
            if (!seenContent && line == "---") { frontMatter = !frontMatter; continue }
            if (frontMatter) continue
            if (line.isEmpty() || line.startsWith("%%")) continue
            seenContent = true
            // `;` ends a statement, unless inside a quoted label.
            var start = 0
            var quoted = false
            for (i in line.indices) {
                val c = line[i]
                if (c == '"') quoted = !quoted
                if (c == ';' && !quoted) {
                    line.substring(start, i).trim().takeIf { it.isNotEmpty() }?.let(out::add)
                    start = i + 1
                }
            }
            line.substring(start).trim().takeIf { it.isNotEmpty() }?.let(out::add)
            if (out.size > MAX_EDGES * 2) return emptyList()
        }
        return out
    }

    // ── Flowcharts ────────────────────────────────────────────────────────────────────────────────────────────────

    private class FlowBuilder {
        val nodes = LinkedHashMap<String, MermaidDiagram.Node>()
        val edges = ArrayList<MermaidDiagram.Edge>()

        fun node(id: String, label: String?, shape: MermaidDiagram.Shape?) {
            val known = nodes[id]
            if (known == null) {
                if (nodes.size >= MAX_NODES) throw IllegalStateException("too many nodes")
                nodes[id] = MermaidDiagram.Node(id, label ?: id, shape ?: MermaidDiagram.Shape.Rect)
            } else if (label != null) {
                nodes[id] = known.copy(label = label, shape = shape ?: known.shape)
            }
        }

        fun edge(edge: MermaidDiagram.Edge) {
            if (edges.size >= MAX_EDGES) throw IllegalStateException("too many edges")
            edges += edge
        }
    }

    private fun flow(head: String, body: List<String>): MermaidDiagram.Flow? {
        val direction = direction(head.substringAfter(' ', "TD").trim().substringBefore(' '))
        val b = FlowBuilder()
        for (line in body) {
            val first = line.substringBefore(' ')
            when {
                first in FLOW_SKIP -> continue
                first == "subgraph" || line == "end" -> continue
                else -> if (!flowStatement(line, b)) return null
            }
        }
        if (b.nodes.isEmpty()) return null
        return MermaidDiagram.Flow(direction, b.nodes.values.toList(), b.edges)
    }

    private val FLOW_SKIP = setOf("classDef", "class", "style", "linkStyle", "click", "direction", "accTitle:", "accDescr:", "accTitle", "accDescr", "title")

    private fun direction(word: String): MermaidDiagram.Direction = when (word.uppercase()) {
        "LR" -> MermaidDiagram.Direction.Right
        "RL" -> MermaidDiagram.Direction.Left
        "BT" -> MermaidDiagram.Direction.Up
        else -> MermaidDiagram.Direction.Down
    }

    /** A node reference just read: its id, and its label and shape when it was given one there. */
    private class Ref(val id: String, val label: String?, val shape: MermaidDiagram.Shape?)

    private class Scan(val s: String) {
        var i = 0
        fun spaces() { while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++ }
        fun done() = i >= s.length
        fun peek(n: Int = 0) = s.getOrNull(i + n)
        fun starts(t: String) = s.startsWith(t, i)
    }

    private fun idChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$' || c == '#'

    private fun flowStatement(line: String, b: FlowBuilder): Boolean {
        val scan = Scan(line)
        var from = nodeGroup(scan) ?: return false
        from.forEach { b.node(it.id, it.label, it.shape) }
        while (true) {
            scan.spaces()
            if (scan.done()) return true
            val edge = edgeOp(scan) ?: return false
            scan.spaces()
            val to = nodeGroup(scan) ?: return false
            to.forEach { b.node(it.id, it.label, it.shape) }
            for (a in from) for (z in to) b.edge(edge.copy(from = a.id, to = z.id))
            from = to
        }
    }

    private fun nodeGroup(scan: Scan): List<Ref>? {
        val refs = ArrayList<Ref>()
        while (true) {
            scan.spaces()
            refs += nodeRef(scan) ?: return null
            scan.spaces()
            if (scan.peek() == '&') { scan.i++; continue }
            return refs
        }
    }

    private val SHAPES = listOf(
        "(((" to (")))" to MermaidDiagram.Shape.Circle),
        "([" to ("])" to MermaidDiagram.Shape.Stadium),
        "[[" to ("]]" to MermaidDiagram.Shape.Subroutine),
        "[(" to (")]" to MermaidDiagram.Shape.Cylinder),
        "((" to ("))" to MermaidDiagram.Shape.Circle),
        "{{" to ("}}" to MermaidDiagram.Shape.Hexagon),
        "[/" to ("/]" to MermaidDiagram.Shape.Slant),
        "[\\" to ("\\]" to MermaidDiagram.Shape.Slant),
        "[" to ("]" to MermaidDiagram.Shape.Rect),
        "(" to (")" to MermaidDiagram.Shape.Round),
        "{" to ("}" to MermaidDiagram.Shape.Diamond),
        ">" to ("]" to MermaidDiagram.Shape.Slant),
    )

    private fun nodeRef(scan: Scan): Ref? {
        val start = scan.i
        while (!scan.done()) {
            val c = scan.s[scan.i]
            // `-` belongs to an id only when it isn't the start of an edge (`A-->B`).
            if (idChar(c) || c == '-' && scan.peek(1)?.let { idChar(it) } == true && scan.peek(1) != 'o' && scan.peek(1) != 'x') scan.i++ else break
        }
        if (scan.i == start) return null
        val id = scan.s.substring(start, scan.i)
        // `:::class` styling after a node is taken off.
        val shapeAt = scan.i
        for ((open, closeShape) in SHAPES) {
            if (!scan.starts(open)) continue
            val (close, shape) = closeShape
            var j = shapeAt + open.length
            while (j < scan.s.length && scan.s[j] == ' ') j++
            val label: String
            if (j < scan.s.length && scan.s[j] == '"') {
                val end = scan.s.indexOf('"', j + 1)
                if (end < 0) return null
                label = scan.s.substring(j + 1, end)
                val closeAt = scan.s.indexOf(close, end + 1)
                if (closeAt < 0) return null
                scan.i = closeAt + close.length
            } else {
                val closeAt = scan.s.indexOf(close, shapeAt + open.length)
                if (closeAt < 0) return null
                label = scan.s.substring(shapeAt + open.length, closeAt)
                scan.i = closeAt + close.length
            }
            skipClass(scan)
            return Ref(id, cleanLabel(label), shape)
        }
        skipClass(scan)
        return Ref(id, null, null)
    }

    private fun skipClass(scan: Scan) {
        if (!scan.starts(":::")) return
        scan.i += 3
        while (!scan.done() && idChar(scan.s[scan.i])) scan.i++
    }

    /** Mermaid's `<br>` line breaks as new lines, entity quotes as quotes, Markdown marks taken off. */
    fun cleanLabel(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '<' && raw.startsWith("<br", i, ignoreCase = true)) {
                val end = raw.indexOf('>', i)
                if (end > 0 && end - i <= 6) { out.append('\n'); i = end + 1; continue }
            }
            if (c == '&' && raw.startsWith("&quot;", i)) { out.append('"'); i += 6; continue }
            if (c == '&' && raw.startsWith("&amp;", i)) { out.append('&'); i += 5; continue }
            if (c == '&' && raw.startsWith("&lt;", i)) { out.append('<'); i += 4; continue }
            if (c == '&' && raw.startsWith("&gt;", i)) { out.append('>'); i += 4; continue }
            if (c == '*' || c == '`') { i++; continue }
            out.append(c)
            i++
        }
        return out.toString().trim()
    }

    private fun edgeChar(c: Char) = c == '-' || c == '=' || c == '.' || c == '<' || c == '>'

    private fun edgeOp(scan: Scan): MermaidDiagram.Edge? {
        val start = scan.i
        // Optional circle/cross start (`o--o`, `x--x`) is read as a plain end.
        while (!scan.done() && edgeChar(scan.s[scan.i])) scan.i++
        if (scan.i == start) return null
        var run = scan.s.substring(start, scan.i)
        if (!scan.done() && (scan.s[scan.i] == 'o' || scan.s[scan.i] == 'x') && run.endsWith("-") && scan.peek(1)?.let { it == ' ' || idChar(it) } == true) {
            // `--o B` / `--x B`: a circle or cross end.
            if (scan.peek(1) == ' ') { scan.i++; run += ">" }
        }
        var label = ""
        // `A -- text --> B` / `A -. text .-> B` / `A == text ==> B`: an opening run with no arrow, then text, then the rest.
        if ((run == "--" || run == "==" || run == "-.") && scan.peek() == ' ') {
            val textStart = scan.i
            val close = findEdgeClose(scan.s, textStart) ?: return null
            label = scan.s.substring(textStart, close).trim()
            scan.i = close
            val restStart = scan.i
            while (!scan.done() && edgeChar(scan.s[scan.i])) scan.i++
            run += scan.s.substring(restStart, scan.i)
        }
        if (run.length < 2 && run != ">") return null
        scan.spaces()
        if (scan.peek() == '|') {
            val end = scan.s.indexOf('|', scan.i + 1)
            if (end < 0) return null
            label = scan.s.substring(scan.i + 1, end).trim().removeSurrounding("\"")
            scan.i = end + 1
        }
        return MermaidDiagram.Edge(
            from = "", to = "",
            label = cleanLabel(label),
            dotted = '.' in run,
            thick = '=' in run,
            arrow = run.endsWith(">"),
            bothEnds = run.startsWith("<"),
        )
    }

    private fun findEdgeClose(s: String, from: Int): Int? {
        var i = from
        while (i < s.length - 1) {
            val c = s[i]
            if ((c == '-' || c == '=' || c == '.') && (s[i + 1] == '-' || s[i + 1] == '=' || s[i + 1] == '>' || c == '.' && s[i + 1] == '-')) return i
            i++
        }
        return null
    }

    // ── State diagrams, drawn as flowcharts ───────────────────────────────────────────────────────────────────────

    private fun state(body: List<String>): MermaidDiagram.Flow? {
        val b = FlowBuilder()
        var direction = MermaidDiagram.Direction.Down
        var starts = 0
        var ends = 0
        fun ref(token: String, asTarget: Boolean): String {
            val t = token.trim()
            if (t == "[*]") {
                return if (asTarget) "__end_${ends++}".also { b.node(it, "", MermaidDiagram.Shape.End) }
                else "__start_${starts++}".also { b.node(it, "", MermaidDiagram.Shape.Start) }
            }
            b.node(t, null, MermaidDiagram.Shape.Round)
            return t
        }
        for (line in body) {
            when {
                line.startsWith("direction ") -> direction = direction(line.substringAfter(' ').trim())
                line.startsWith("state ") -> {
                    // state "Long name" as Id   |   state Id { … (nesting is drawn flat)
                    val rest = line.removePrefix("state ").trim()
                    if (rest.startsWith("\"")) {
                        val end = rest.indexOf('"', 1)
                        if (end > 0) {
                            val id = rest.substring(end + 1).trim().removePrefix("as ").trim().substringBefore(' ').substringBefore('{').trim()
                            if (id.isNotEmpty()) b.node(id, cleanLabel(rest.substring(1, end)), MermaidDiagram.Shape.Round)
                        }
                    } else {
                        val id = rest.substringBefore(' ').substringBefore('{').trim()
                        if (id.isNotEmpty() && !id.startsWith("<<")) b.node(id, null, MermaidDiagram.Shape.Round)
                    }
                }
                line == "}" || line.startsWith("note ") || line == "end note" || line.startsWith("classDef") || line.startsWith("class ") || line == "--" -> Unit
                "-->" in line -> {
                    val from = line.substringBefore("-->")
                    val after = line.substringAfter("-->")
                    val to = after.substringBefore(':')
                    val label = if (':' in after) after.substringAfter(':').trim() else ""
                    if (from.isBlank() || to.isBlank()) return null
                    b.edge(MermaidDiagram.Edge(ref(from, false), ref(to, true), cleanLabel(label)))
                }
                ':' in line -> {
                    val id = line.substringBefore(':').trim()
                    if (id.isEmpty() || ' ' in id) return null
                    b.node(id, cleanLabel(line.substringAfter(':')), MermaidDiagram.Shape.Round)
                }
                else -> {
                    val id = line.trim()
                    if (' ' in id) return null
                    b.node(id, null, MermaidDiagram.Shape.Round)
                }
            }
        }
        if (b.nodes.isEmpty()) return null
        return MermaidDiagram.Flow(direction, b.nodes.values.toList(), b.edges)
    }

    // ── Sequence diagrams ─────────────────────────────────────────────────────────────────────────────────────────

    private val ARROWS = listOf("-->>", "->>", "--x", "-x", "--)", "-)", "-->", "->")

    private fun sequence(body: List<String>): MermaidDiagram.Sequence? {
        val participants = LinkedHashMap<String, MermaidDiagram.Participant>()
        val steps = ArrayList<MermaidDiagram.Step>()
        fun participant(id: String) {
            if (id !in participants) {
                if (participants.size >= 20) throw IllegalStateException("too many participants")
                participants[id] = MermaidDiagram.Participant(id, id, false)
            }
        }
        for (line in body) {
            val word = line.substringBefore(' ')
            when (word) {
                "participant", "actor" -> {
                    val rest = line.substringAfter(' ').trim()
                    val id = rest.substringBefore(" as ").trim()
                    val label = if (" as " in rest) rest.substringAfter(" as ").trim() else id
                    if (id.isEmpty()) return null
                    participants[id] = MermaidDiagram.Participant(id, cleanLabel(label), word == "actor")
                }
                "Note", "note" -> {
                    val rest = line.substringAfter(' ').trim()
                    val where = rest.substringBefore(':')
                    val text = rest.substringAfter(':', "").trim()
                    val over = where.substringAfter(" of ", where.substringAfter("over ", where)).split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (over.isEmpty()) return null
                    over.forEach(::participant)
                    steps += MermaidDiagram.NoteStep(MermaidDiagram.Note(over, cleanLabel(text)))
                }
                "loop", "alt", "else", "opt", "par", "and", "end", "rect", "critical", "break", "activate", "deactivate", "autonumber", "box", "title", "create", "destroy" -> Unit
                else -> {
                    val colon = line.indexOf(':')
                    val head = if (colon >= 0) line.substring(0, colon) else line
                    val text = if (colon >= 0) line.substring(colon + 1).trim() else ""
                    val arrow = ARROWS.firstOrNull { it in head } ?: return null
                    val from = head.substringBefore(arrow).trim()
                    val to = head.substringAfter(arrow).trim().trimStart('+', '-').trim()
                    if (from.isEmpty() || to.isEmpty()) return null
                    participant(from)
                    participant(to)
                    steps += MermaidDiagram.MessageStep(MermaidDiagram.Message(from, to, cleanLabel(text), dashed = arrow.startsWith("--"), arrow = arrow.endsWith(">>") || arrow.endsWith("x") || arrow.endsWith(")")))
                }
            }
            if (steps.size > MAX_STEPS) return null
        }
        if (participants.isEmpty()) return null
        return MermaidDiagram.Sequence(participants.values.toList(), steps)
    }

    // ── Pie charts ────────────────────────────────────────────────────────────────────────────────────────────────

    private fun pie(head: String, body: List<String>): MermaidDiagram.Pie? {
        var title = head.substringAfter("title", "").trim().takeIf { "title" in head }.orEmpty()
        val showData = "showData" in head
        val slices = ArrayList<MermaidDiagram.Slice>()
        for (line in body) {
            if (line.startsWith("title")) { title = line.removePrefix("title").trim(); continue }
            if (line == "showData") continue
            val colon = line.lastIndexOf(':')
            if (colon < 0) return null
            val label = line.substring(0, colon).trim().removeSurrounding("\"")
            val value = line.substring(colon + 1).trim().toDoubleOrNull() ?: return null
            if (value < 0 || value.isNaN() || value.isInfinite()) return null
            slices += MermaidDiagram.Slice(label, value)
            if (slices.size > 24) return null
        }
        if (slices.isEmpty() || slices.sumOf { it.value } <= 0.0) return null
        return MermaidDiagram.Pie(cleanLabel(title), slices, showData)
    }
}
