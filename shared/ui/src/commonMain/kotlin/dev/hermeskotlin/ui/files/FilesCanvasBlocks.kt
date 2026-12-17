package dev.hermeskotlin.ui.files

/** Something in a reply the canvas can open: a code block, a table, or the whole reply as a document. */
sealed interface FilesCanvasBlock {
    data class Code(val language: String, val code: String) : FilesCanvasBlock
    data class Table(val rows: List<List<String>>) : FilesCanvasBlock
    data class Document(val text: String) : FilesCanvasBlock
}

private val FENCE = Regex("""^\s*(```+|~~~+)\s*([\w+#.-]*)\s*$""")

/** The code blocks and tables in [text], in order, then the whole reply. */
fun filesCanvasBlocks(text: String): List<FilesCanvasBlock> {
    val lines = text.lines()
    val found = mutableListOf<FilesCanvasBlock>()
    var i = 0
    while (i < lines.size) {
        val fence = FENCE.matchEntire(lines[i])
        if (fence != null) {
            val marker = fence.groupValues[1]
            val language = fence.groupValues[2]
            val body = mutableListOf<String>()
            var j = i + 1
            fun closes(line: String) = line.trim().let { it.length >= marker.length && it.all { c -> c == marker[0] } }
            while (j < lines.size && !closes(lines[j])) {
                body += lines[j]
                j++
            }
            found += FilesCanvasBlock.Code(language, body.joinToString("\n"))
            i = j + 1
            continue
        }
        if (filesIsTableRow(lines[i]) && i + 1 < lines.size && filesIsTableRule(lines[i + 1])) {
            val rows = mutableListOf(filesTableCells(lines[i]))
            var j = i + 2
            while (j < lines.size && filesIsTableRow(lines[j])) {
                rows += filesTableCells(lines[j])
                j++
            }
            val width = rows.maxOf { it.size }
            found += FilesCanvasBlock.Table(rows.map { r -> r + List(width - r.size) { "" } })
            i = j
            continue
        }
        i++
    }
    return found + FilesCanvasBlock.Document(text)
}

private fun filesIsTableRow(line: String): Boolean = line.trim().let { it.startsWith("|") && it.count { c -> c == '|' } >= 2 }

private fun filesIsTableRule(line: String): Boolean =
    filesIsTableRow(line) && filesTableCells(line).all { it.isNotEmpty() && it.all { c -> c == '-' || c == ':' } && '-' in it }

/** A table row's cells, `\|` kept as a bar inside a cell. */
fun filesTableCells(line: String): List<String> {
    val trimmed = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var k = 0
    while (k < trimmed.length) {
        val c = trimmed[k]
        if (c == '\\' && k + 1 < trimmed.length && trimmed[k + 1] == '|') {
            cell.append('|')
            k += 2
            continue
        }
        if (c == '|') {
            cells += cell.toString().trim()
            cell.clear()
        } else {
            cell.append(c)
        }
        k++
    }
    cells += cell.toString().trim()
    return cells
}

/** [rows] (the first is the header) as a Markdown table. */
fun filesTableMarkdown(rows: List<List<String>>): String {
    if (rows.isEmpty()) return ""
    val width = rows.maxOf { it.size }.coerceAtLeast(1)
    fun line(cells: List<String>) = "| " + (cells + List(width - cells.size) { "" }).joinToString(" | ") { it.replace("|", "\\|").replace("\n", " ") } + " |"
    return buildString {
        appendLine(line(rows.first()))
        appendLine("|" + List(width) { " --- " }.joinToString("|") + "|")
        rows.drop(1).forEach { appendLine(line(it)) }
    }.trimEnd()
}

/** [code] fenced as a code block in [language]. */
fun filesCodeMarkdown(language: String, code: String): String {
    val fence = if ("```" in code) "~~~~" else "```"
    return "$fence$language\n${code.trimEnd('\n')}\n$fence"
}
