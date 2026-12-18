package dev.hermeskotlin.designsystem.components

/**
 * Bold and italics that work next to Chinese (and Japanese, Korean) punctuation.
 *
 * CommonMark decides whether a run of `*` opens or closes emphasis by what is on either side of it, and its rule
 * expects spaces between words: an opener that follows a letter must not be followed by punctuation, a closer that
 * precedes a letter must not follow punctuation. Chinese has no spaces, so `是**“重点”**。` and `**重点：**下一步` keep
 * their asterisks on screen instead of turning bold. Where a run fails only for that reason (a CJK character on the
 * outer side, punctuation on the inner side), a zero-width space goes between the run and the punctuation, which
 * makes it a valid opener or closer without changing what is shown. Latin text is left exactly as CommonMark reads
 * it, and code, links and addresses are never touched. Only what's shown changes; the reply as written is copied,
 * read aloud and exported.
 */
internal object ReplyCjkEmphasis {
    const val ZERO_WIDTH_SPACE = '\u200B'

    /** [markdown] with a zero-width space where a `*` run next to CJK text would otherwise not open or close. */
    fun fix(markdown: String): String {
        if ('*' !in markdown || markdown.none(::isCjk)) return markdown
        return mapProseBlocks(markdown) { block ->
            if ('*' !in block || block.none(::isCjk)) block else fixBlock(block)
        }
    }

    /** Each paragraph on its own: emphasis never runs across a blank line. */
    private fun fixBlock(block: String): String {
        val lines = block.split('\n')
        val out = StringBuilder(block.length + 8)
        var start = 0
        while (start < lines.size) {
            if (lines[start].isBlank()) {
                if (start > 0) out.append('\n')
                out.append(lines[start])
                start++
                continue
            }
            var end = start
            while (end + 1 < lines.size && lines[end + 1].isNotBlank()) end++
            if (start > 0) out.append('\n')
            val paragraph = lines.subList(start, end + 1).joinToString("\n")
            out.append(if ('*' in paragraph && paragraph.any(::isCjk)) fixParagraph(paragraph) else paragraph)
            start = end + 1
        }
        return out.toString()
    }

    private fun fixParagraph(p: String): String {
        val kept = protectedRanges(p, protectUrls = true)
        val out = StringBuilder(p.length + 8)
        var k = 0
        var open = 0
        var i = 0
        while (i < p.length) {
            while (k < kept.size && kept[k].last < i) k++
            if (k < kept.size && i >= kept[k].first) {
                out.append(p, i, kept[k].last + 1)
                i = kept[k].last + 1
                continue
            }
            val c = p[i]
            if (c == '\\' && i + 1 < p.length) {
                out.append(c).append(p[i + 1])
                i += 2
                continue
            }
            if (c != '*') {
                out.append(c)
                i++
                continue
            }
            var j = i
            while (j < p.length && p[j] == '*') j++
            val before = if (i > 0) p[i - 1] else null
            val after = if (j < p.length) p[j] else null
            val left = leftFlanking(before, after)
            val right = rightFlanking(before, after)
            // A closer after punctuation, before CJK text: `**重点：**下一步`.
            val closeFix = !right && before != null && isPunctuation(before) && after != null && !after.isWhitespace() &&
                after != ZERO_WIDTH_SPACE && (isCjk(after) || isCjkPunctuation(before))
            // An opener after CJK text, before punctuation: `是**“重点”**`.
            val openFix = !left && after != null && isPunctuation(after) && before != null && !before.isWhitespace() &&
                before != ZERO_WIDTH_SPACE && (isCjk(before) || isCjkPunctuation(after))
            when {
                open > 0 && (right || closeFix) -> {
                    if (closeFix) out.append(ZERO_WIDTH_SPACE)
                    out.append(p, i, j)
                    open--
                }
                left || openFix -> {
                    out.append(p, i, j)
                    if (openFix) out.append(ZERO_WIDTH_SPACE)
                    open++
                }
                else -> out.append(p, i, j)
            }
            i = j
        }
        return out.toString()
    }

    /** CommonMark's left-flanking run: it can open emphasis. A line's start or end counts as whitespace. */
    fun leftFlanking(before: Char?, after: Char?): Boolean {
        if (after == null || after.isWhitespace()) return false
        return !isPunctuation(after) || before == null || before.isWhitespace() || isPunctuation(before)
    }

    /** CommonMark's right-flanking run: it can close emphasis. */
    fun rightFlanking(before: Char?, after: Char?): Boolean {
        if (before == null || before.isWhitespace()) return false
        return !isPunctuation(before) || after == null || after.isWhitespace() || isPunctuation(after)
    }

    /** ASCII punctuation or any Unicode punctuation (CJK full stops, brackets and quotes among them). */
    fun isPunctuation(c: Char): Boolean {
        if (c.code < 128) return c in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
        return when (c.category) {
            CharCategory.CONNECTOR_PUNCTUATION, CharCategory.DASH_PUNCTUATION, CharCategory.START_PUNCTUATION,
            CharCategory.END_PUNCTUATION, CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
            CharCategory.OTHER_PUNCTUATION -> true
            else -> false
        }
    }

    /** Han, kana, Hangul, bopomofo, and CJK and full-width punctuation. */
    fun isCjk(c: Char): Boolean {
        val code = c.code
        return code in 0x2E80..0x9FFF || code in 0xAC00..0xD7AF || code in 0xF900..0xFAFF || code in 0xFE30..0xFE4F ||
            code in 0xFF00..0xFFEF || code in 0x1100..0x11FF
    }

    /** The punctuation CJK text writes: `。，、：；！？（）「」『』【】《》` and their full-width kin. */
    fun isCjkPunctuation(c: Char): Boolean {
        val code = c.code
        return (code in 0x3000..0x303F || code in 0xFF00..0xFFEF || code in 0xFE30..0xFE4F) && isPunctuation(c)
    }
}
