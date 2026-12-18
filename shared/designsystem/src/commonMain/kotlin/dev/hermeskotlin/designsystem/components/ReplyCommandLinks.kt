package dev.hermeskotlin.designsystem.components

/**
 * Slash commands in a reply as links (chatextras4): a standalone `/name` in prose, or a code span holding only
 * `/name` or `/name args` on one line, becomes a link to [SCHEME] when [names] (the gateway's command catalogue,
 * lower-cased, no slash) has it. Paths such as `/v1/limits` or `/usr/bin`, a word in the middle of another, and
 * anything not in the catalogue stay as written. After Talaria's replyCommand (0t2/hermes-talaria-android
 * @906733b2b, chat/Commands.kt; MIT). The app's link router decides what a tap does; nothing is ever sent by it.
 */
object ReplyCommandLinks {
    /** The scheme of a command link; what follows is the percent-encoded command line, slash included. */
    const val SCHEME = "luna-command:"

    /** The longest command line a code span may hold to count as one. */
    private const val MAX_LINE = 120

    /** A `/name` with no word, slash, dot or colon right before it and no slash or word right after it. */
    private val PROSE_COMMAND = Regex("""(?<![\w/.:\-\]\[(])/([a-z][a-z0-9_-]{0,40})(?![\w/-]|\.\w)""")

    fun link(markdown: String, names: Set<String>): String {
        if (names.isEmpty() || '/' !in markdown) return markdown
        val spans = linkCodeSpans(markdown, names)
        return mapProse(spans, protectUrls = true) { prose ->
            if ('/' !in prose) prose
            else PROSE_COMMAND.replace(prose) { m ->
                val name = m.groupValues[1]
                if (name.lowercase() in names) "[${m.value}]($SCHEME${ReplyMarkdown.percentEncode(m.value, keepSlash = true)})" else m.value
            }
        }
    }

    /** The command line a [SCHEME] link carries, or null when [uri] isn't one. */
    fun commandOf(uri: String): String? =
        if (!uri.startsWith(SCHEME)) null else ReplyMarkdown.percentDecode(uri.removePrefix(SCHEME)).takeIf { it.startsWith("/") }

    private fun linkCodeSpans(markdown: String, names: Set<String>): String {
        if ('`' !in markdown) return markdown
        return mapProseBlocks(markdown) { block ->
            if ('`' !in block || '/' !in block) return@mapProseBlocks block
            val links = linkRanges(block)
            val out = StringBuilder(block.length + 32)
            var from = 0
            for (span in codeSpans(block)) {
                if (links.any { span.first >= it.first && span.last <= it.last }) continue
                val ticks = block.substring(span.first).takeWhile { it == '`' }.length
                val inner = block.substring(span.first + ticks, span.last + 1 - ticks).trim()
                if (!isCommandLine(inner, names)) continue
                out.append(block, from, span.first)
                out.append('[').append(block, span.first, span.last + 1).append("](")
                    .append(SCHEME).append(ReplyMarkdown.percentEncode(inner, keepSlash = true)).append(')')
                from = span.last + 1
            }
            out.append(block, from, block.length).toString()
        }
    }

    /** `/name` or `/name args` on one line, with a catalogue name. */
    internal fun isCommandLine(text: String, names: Set<String>): Boolean {
        if (!text.startsWith("/") || text.length > MAX_LINE || '\n' in text) return false
        val name = text.drop(1).takeWhile { !it.isWhitespace() }
        if (name.isEmpty() || '/' in name) return false
        return name.lowercase() in names
    }
}
