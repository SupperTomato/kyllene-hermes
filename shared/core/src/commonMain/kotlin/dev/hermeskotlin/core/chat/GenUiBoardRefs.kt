package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.plugins.GENUI_BOARD_ID_PATTERN

/**
 * A lazy transcript row mounts its children together: bound the browser views and page loads one reply can start.
 * References past this many stay in the reply's text.
 */
private const val GENUI_MAX_BOARDS_PER_REPLY = 3

/**
 * A standalone Hermes GenUI board reference, `::blocks{id="7f3a09bc"}` alone on its line, as the plugin's
 * `hooks/text_fallback.py` reads it. A quoted line or an indented code line is an example, not a board.
 */
private val GENUI_DIRECTIVE = Regex("""(?m)^ {0,3}::blocks\{id="($GENUI_BOARD_ID_PATTERN)"\}[ \t]*$""")

/** Any board tag alone on its line, well formed or not: never something to say aloud. */
private val GENUI_ANY_DIRECTIVE = Regex("""(?m)^[ \t]*::blocks\{[^\}\n]*\}[ \t]*$""")

private val GENUI_BLANK_LINES = Regex("""\n{3,}""")

/**
 * Splits GenUI board references from a reply's display text, without changing the stored reply: the text with
 * the first [GENUI_MAX_BOARDS_PER_REPLY] distinct references taken out, and their ids in order. A reply with no
 * reference comes back as it was. Code samples, quotes and malformed tags are left as text.
 */
fun extractGenUiBoards(text: String): Pair<String, List<String>> {
    if ("::blocks" !in text) return text to emptyList()
    val boards = linkedSetOf<String>()
    val display = GENUI_DIRECTIVE.replaceOutsideCode(text.replace("\r\n", "\n")) { groups ->
        val id = groups[1]
        when {
            id in boards -> ""
            boards.size == GENUI_MAX_BOARDS_PER_REPLY -> groups[0]
            else -> {
                boards += id
                ""
            }
        }
    }
    if (boards.isEmpty()) return text to emptyList()
    return GENUI_BLANK_LINES.replaceOutsideCode(display) { "\n\n" }.trim('\n') to boards.toList()
}

/** [text] without its board tag lines, for a voice: an id read out character by character says nothing. */
fun withoutGenUiBoardLines(text: String): String =
    if ("::blocks" !in text) text else GENUI_ANY_DIRECTIVE.replace(text, "")
