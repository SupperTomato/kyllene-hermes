package dev.hermeskotlin.core.office4

/** A stretch of text with its emphasis, as Word and PowerPoint runs draw it. */
data class Office4Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

/** One block of a reply, as the Office writers lay it out. */
sealed interface Office4Block {
    data class Heading(val level: Int, val runs: List<Office4Run>) : Office4Block
    data class Paragraph(val runs: List<Office4Run>) : Office4Block
    data class Quote(val runs: List<Office4Run>) : Office4Block

    /** A list item; [ordered] lists number their items, [depth] is its indent (0 at the margin). */
    data class Item(val runs: List<Office4Run>, val ordered: Boolean, val depth: Int, val number: Int) : Office4Block
    data class Code(val language: String?, val text: String) : Office4Block
    data class Table(val table: Office4Table) : Office4Block
    data object Rule : Office4Block
}

/** A Markdown table: its header row and its body rows, every row as wide as the widest. */
data class Office4Table(val header: List<String>, val rows: List<List<String>>) {
    val width: Int get() = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)
}

/**
 * A reply's Markdown as blocks: ATX headings, paragraphs, bullet and numbered lists (nested by indent), fenced code,
 * quotes, rules and pipe tables. Inline marks become runs ([office4Inline]); anything it doesn't know stays as text.
 * Never throws: an odd reply just comes out as paragraphs.
 */
fun office4Blocks(markdown: String): List<Office4Block> {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val out = mutableListOf<Office4Block>()
    val paragraph = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) {
            out += Office4Block.Paragraph(office4Inline(paragraph.joinToString(" ") { it.trim() }))
            paragraph.clear()
        }
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        val fence = FENCE.matchEntire(trimmed)
        when {
            fence != null -> {
                flush()
                val mark = fence.groupValues[1]
                val body = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(mark)) body += lines[i++]
                out += Office4Block.Code(fence.groupValues[2].trim().ifEmpty { null }, body.joinToString("\n"))
            }
            trimmed.isEmpty() -> flush()
            HEADING.matches(trimmed) -> {
                flush()
                val m = HEADING.matchEntire(trimmed)!!
                out += Office4Block.Heading(m.groupValues[1].length, office4Inline(m.groupValues[2].trimEnd('#', ' ')))
            }
            RULE.matches(trimmed) -> {
                flush()
                out += Office4Block.Rule
            }
            trimmed.startsWith(">") -> {
                flush()
                val quote = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) quote += lines[i++].trim().removePrefix(">").trim()
                out += Office4Block.Quote(office4Inline(quote.joinToString(" ")))
                continue
            }
            trimmed.startsWith("|") && i + 1 < lines.size && TABLE_RULE.matches(lines[i + 1].trim()) -> {
                flush()
                val header = cells(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) rows += cells(lines[i++].trim())
                out += Office4Block.Table(Office4Table(header, rows))
                continue
            }
            ITEM.matches(line) -> {
                flush()
                val m = ITEM.matchEntire(line)!!
                val indent = m.groupValues[1].replace("\t", "    ").length
                val marker = m.groupValues[2]
                val ordered = marker.first().isDigit()
                val number = if (ordered) marker.trimEnd('.', ')').toIntOrNull() ?: 1 else 0
                val text = m.groupValues[3].replace(TASK_BOX) { if (it.value.contains('x', true)) "☑ " else "☐ " }
                out += Office4Block.Item(office4Inline(text), ordered, (indent / 2).coerceAtMost(4), number)
            }
            else -> paragraph += line
        }
        i++
    }
    flush()
    return out
}

/** Every table in [markdown], in order: what the Excel export makes sheets of. */
fun office4Tables(markdown: String): List<Office4Table> =
    office4Blocks(markdown).filterIsInstance<Office4Block.Table>().map { it.table }

/** A table row's cells, the outer pipes dropped and `\|` kept as a pipe; inline marks reduced to their text. */
private fun cells(row: String): List<String> {
    val inner = row.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
    val cells = mutableListOf<String>()
    val cur = StringBuilder()
    var k = 0
    while (k < inner.length) {
        val c = inner[k]
        if (c == '\\' && k + 1 < inner.length && inner[k + 1] == '|') {
            cur.append('|')
            k += 2
            continue
        }
        if (c == '|') {
            cells += cur.toString()
            cur.clear()
        } else {
            cur.append(c)
        }
        k++
    }
    cells += cur.toString()
    return cells.map { cell -> office4Inline(cell.trim()).joinToString("") { it.text } }
}

/**
 * Inline Markdown as runs: `**bold**`/`__bold__`, `*italic*`/`_italic_`, `` `code` ``, `[text](link)` (its text),
 * `<br>` as a line break. Scanned by hand, one pass, so a long reply can't overflow a regex's stack.
 */
fun office4Inline(text: String): List<Office4Run> {
    val runs = mutableListOf<Office4Run>()
    val cur = StringBuilder()
    var bold = false
    var italic = false
    fun emit() {
        if (cur.isNotEmpty()) {
            runs += Office4Run(cur.toString(), bold, italic)
            cur.clear()
        }
    }
    var i = 0
    val s = text.replace(BR, "\n")
    while (i < s.length) {
        val c = s[i]
        when {
            c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE -> {
                cur.append(s[i + 1])
                i += 2
            }
            c == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end < 0) {
                    cur.append(c)
                    i++
                } else {
                    emit()
                    runs += Office4Run(s.substring(i + 1, end), bold, italic, code = true)
                    i = end + 1
                }
            }
            (c == '*' || c == '_') && i + 1 < s.length && s[i + 1] == c -> {
                emit()
                bold = !bold
                i += 2
            }
            (c == '*' || c == '_') && (italic || (i + 1 < s.length && !s[i + 1].isWhitespace() && (c == '*' || i == 0 || !s[i - 1].isLetterOrDigit()))) -> {
                emit()
                italic = !italic
                i++
            }
            c == '[' -> {
                val close = s.indexOf(']', i + 1)
                if (close > 0 && close + 1 < s.length && s[close + 1] == '(') {
                    val end = s.indexOf(')', close + 2)
                    if (end > 0) {
                        cur.append(s, i + 1, close)
                        i = end + 1
                        continue
                    }
                }
                cur.append(c)
                i++
            }
            else -> {
                cur.append(c)
                i++
            }
        }
    }
    emit()
    return runs.ifEmpty { listOf(Office4Run("")) }
}

private val FENCE = Regex("""(`{3,}|~{3,})(.*)""")
private val HEADING = Regex("""(#{1,6})\s+(.*)""")
private val RULE = Regex("""(?:-\s*){3,}|(?:\*\s*){3,}|(?:_\s*){3,}""")
private val TABLE_RULE = Regex("""\|?\s*:?-{1,}:?\s*(\|\s*:?-{1,}:?\s*)*\|?""")
private val ITEM = Regex("""([ \t]*)([-*+]|\d{1,9}[.)])\s+(.*)""")
private val TASK_BOX = Regex("""^\[[ xX]]\s+""")
private val BR = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
private const val ESCAPABLE = "\\`*_{}[]()#+-.!|>"
