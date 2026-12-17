package dev.hermeskotlin.core.replycards

/**
 * Fenced blocks a reply holds that are whole things rather than snippets: an HTML page, an SVG drawing, a file tree.
 * Read by hand, a line or a character at a time, without regex loops: linear in the block's length.
 */
object ReplyArtifacts {
    enum class Kind { Html, Svg }

    data class Artifact(val kind: Kind, val title: String?, val lines: Int, val code: String)

    /** Largest page or drawing shown as a card; a bigger one stays code. Matches the widget viewer's own cap. */
    const val MAX_ARTIFACT_BYTES = 512 * 1024

    /**
     * The whole HTML document or SVG drawing a ```html / ```svg (or ```xml) fence holds, or null for a snippet: an HTML
     * page starts with a doctype or `<html>` (or holds a `<body>`), a drawing starts with `<svg` (after an optional
     * XML declaration) and ends with `</svg>`.
     */
    fun artifact(language: String?, code: String): Artifact? {
        val lang = language?.lowercase()?.trim().orEmpty()
        if (code.length > MAX_ARTIFACT_BYTES) return null
        val body = code.trim()
        val lines = countLines(body)
        return when (lang) {
            "html", "htm", "xhtml" -> {
                val head = body.take(200).lowercase()
                val whole = head.startsWith("<!doctype html") || head.startsWith("<html") ||
                    (lines >= 8 && indexOfIgnoreCase(body, "<body") >= 0)
                if (!whole) null else Artifact(Kind.Html, tagText(body, "title") ?: tagText(body, "h1"), lines, body)
            }
            "svg", "xml" -> {
                var start = body
                if (start.startsWith("<?xml")) start = start.substringAfter("?>").trimStart()
                if (start.startsWith("<!--")) start = start.substringAfter("-->").trimStart()
                if (!start.startsWith("<svg", ignoreCase = true) || !body.endsWith("</svg>", ignoreCase = true)) null
                else Artifact(Kind.Svg, tagText(body, "title"), lines, body)
            }
            else -> null
        }
    }

    private fun countLines(text: String): Int {
        var n = 1
        for (c in text) if (c == '\n') n++
        return n
    }

    private fun indexOfIgnoreCase(text: String, what: String, from: Int = 0): Int = text.indexOf(what, from, ignoreCase = true)

    /** The text of the first `<tag>…</tag>`, tags inside it dropped, or null. */
    fun tagText(html: String, tag: String): String? {
        val open = indexOfIgnoreCase(html, "<$tag")
        if (open < 0) return null
        val after = html.indexOf('>', open)
        if (after < 0) return null
        val close = indexOfIgnoreCase(html, "</$tag", after)
        if (close < 0 || close - after > 400) return null
        val inner = StringBuilder()
        var inTag = false
        for (i in after + 1 until close) {
            val c = html[i]
            when {
                c == '<' -> inTag = true
                c == '>' -> inTag = false
                !inTag -> inner.append(c)
            }
        }
        return inner.toString().replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }
    }

    // ── File trees ────────────────────────────────────────────────────────────────────────────────────────────────

    data class TreeRow(val depth: Int, val name: String, val folder: Boolean, val note: String)

    private const val MAX_TREE_ROWS = 400

    /**
     * A ```tree fence, or a plain one drawn with `tree`'s box characters (`├──`, `└──`, `│`), as rows: depth, name,
     * whether it's a folder (ends with `/`, or has rows under it), and a `# comment` after it. Null when it isn't one.
     */
    fun fileTree(language: String?, code: String): List<TreeRow>? {
        val lang = language?.lowercase()?.trim().orEmpty()
        if (lang !in setOf("tree", "filetree", "file-tree", "", "text", "txt", "plaintext")) return null
        val lines = code.trimEnd().lines().filter { it.isNotBlank() }
        if (lines.size < 2 || lines.size > MAX_TREE_ROWS) return null
        val drawn = lines.count { '├' in it || '└' in it }
        if (lang != "tree" && lang != "filetree" && lang != "file-tree" && drawn * 2 < lines.size) return null
        val rows = ArrayList<TreeRow>()
        for (line in lines) {
            if (line.length > 400) return null
            // Depth: the tree's drawing columns before the name, four characters a level.
            var i = 0
            while (i < line.length && (line[i] == ' ' || line[i] == '│' || line[i] == '├' || line[i] == '└' || line[i] == '─' || line[i] == '|' || line[i] == '`' || line[i] == '\t' || line[i] == '\u00A0')) i++
            val prefix = line.substring(0, i)
            val hasBranch = '├' in prefix || '└' in prefix || prefix.endsWith("-- ") || prefix.contains("`--")
            var depth = if (hasBranch) (prefix.length + 3) / 4 else prefix.length / 4
            var rest = line.substring(i).trim()
            if (rest.startsWith("-- ")) { rest = rest.removePrefix("-- "); depth = maxOf(depth, 1) }
            if (rest.isEmpty()) continue
            val hash = rest.indexOf(" #")
            val note = if (hash > 0) rest.substring(hash + 2).trim() else ""
            val name = (if (hash > 0) rest.substring(0, hash) else rest).trim()
            rows += TreeRow(depth, name.trimEnd('/'), name.endsWith("/"), note)
        }
        if (rows.size < 2) return null
        // A row with deeper rows right under it is a folder even without its slash.
        return rows.mapIndexed { k, r -> if (!r.folder && rows.getOrNull(k + 1)?.let { it.depth > r.depth } == true) r.copy(folder = true) else r }
    }
}
