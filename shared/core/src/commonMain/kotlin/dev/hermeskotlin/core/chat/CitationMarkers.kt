package dev.hermeskotlin.core.chat

/**
 * A citation marker some OpenAI and Codex models write after a web search: `\uE200cite\uE202turn0search3\uE201`, in
 * Unicode's private-use area. The gateway passes them on without the table of sources they point into, so they show as
 * boxes and would be read out as junk. Any kind (`cite`, `filecite`, `navlist`, …) and any number of `\uE202` parts.
 */
private val CITATION_MARKER = Regex("""[ \t]?\uE200[A-Za-z_]*(?:\uE202[^\uE200\uE201\uE202\n]*)*\uE201""")

/** A marker cut short where the text ends, still waiting for its close. */
private val PARTIAL_MARKER = Regex("""[ \t]?\uE200[A-Za-z_]*(?:\uE202[^\uE200\uE201\uE202\s]*)*$""")

/** A lone marker character left over. */
private val STRAY_MARKER = Regex("[\uE200\uE201\uE202]")

/**
 * [text] without the private-use citation markers of OpenAI models, for words that are only read, not rendered: what is
 * spoken and what a notification shows. A marker between two words leaves one space; one before punctuation or the end
 * of a line leaves none. (The reply renderer has its own pass, which also keeps markers written inside code.)
 */
fun withoutCitationMarkers(text: String): String {
    if (text.none { it in '\uE200'..'\uE202' }) return text
    val stripped = CITATION_MARKER.replace(text) { match ->
        val before = text.getOrNull(match.range.first - 1)
        val after = text.getOrNull(match.range.last + 1)
        val spaced = match.value.first().isWhitespace()
        when {
            after == null || after.isWhitespace() || after in CLOSING -> ""
            before == null || before.isWhitespace() -> ""
            spaced -> " "
            else -> ""
        }
    }
    return STRAY_MARKER.replace(PARTIAL_MARKER.replace(stripped, ""), "")
}

private const val CLOSING = ".,;:!?)]}\"'…"
