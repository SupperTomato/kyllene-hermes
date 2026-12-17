package dev.hermeskotlin.core.voice

/*
 * Long answers are not read out whole: the voice says the start of a long reply (the intro and first item of a list;
 * the intro of a table or code answer) and then that the rest is in the chat. The cut is a sentence or line boundary
 * in the raw reply that does not move as more text streams in, so a streaming feed that already spoke part of it stays
 * a prefix of what it speaks.
 *
 * What the dropped tail asks the user is never dropped: a voice that stops before "Which one would you like?" leaves
 * the user waiting on a call that waits on them. Its last question is spoken after the pointer to the chat, and when it
 * asks for a pick, each dropped option is named first.
 *
 * Adapted from Hermes Desktop's apps/desktop/src/lib/voice-reply-length.ts (MIT, Nous Research).
 */

/** Words of an ordinary reply spoken before the cut. */
const val LONG_REPLY_WORDS = 60

/** Prose is cut only once it runs well past the cap (90 words), never at 61. */
private const val WORD_CUT_SLACK = 1.5

private val LIST_ITEM = Regex("""^[ \t]*(?:[-*•]|\d+[.)])[ \t]+\S.*$""", RegexOption.MULTILINE)
private val LIST_LINE = Regex("""^[ \t]*(?:[-*•]|\d+[.)])[ \t]+\S""")
private val TABLE_OR_CODE = Regex("""^[ \t]*(?:\||```)""", RegexOption.MULTILINE)
/** A sentence end followed by white space (not a list number's "1."), or a line break. */
private val BOUNDARY = Regex("""(?<!\d)[.!?…](?=\s)|\n""")
/** A direct request for a decision that does not end in "?" ("Let me know which one you want."). */
private val REQUEST = Regex("""^(?:please\s+)?(?:let me know|tell me|confirm|choose|pick|select|decide|reply with)\b""", RegexOption.IGNORE_CASE)
private val CHOICE = Regex("""\b(?:which|choose|pick|prefer|select)\b""", RegexOption.IGNORE_CASE)
private val MARKUP = Regex("""\*\*|__|`|^[ \t]*(?:[-*•]|\d+[.)]|#+)[ \t]+""", RegexOption.MULTILINE)
private val LINK = Regex("""\[([^\]]+)\]\([^)]*\)""")
/** Characters that end a sentence: full-width and Arabic ones too, so a cut CJK or Arabic answer keeps its question. */
private const val SENTENCE_END_CHARS = ".!?…。！？؟"
private val SENTENCE = Regex("[^$SENTENCE_END_CHARS]+(?:[$SENTENCE_END_CHARS]+|$)")
private val QUESTION_END = Regex("[?？؟]$")
private val TABLE_ROW = Regex("""^[ \t]*\|""")
private val TABLE_RULE = Regex("""^[ \t]*\|?[ \t:|-]+$""")
/** "Name — what it is" / "Name: what it is". */
private val NAMED = Regex("""^(.+?)(?:\s[—–-]\s|:\s)(.+)$""")
private val SPACES = Regex("""\s+""")
private const val OPTION_CLAUSE_WORDS = 8

/** A reply as the voice says it, when it's long: [text] is the part to speak, from the start of the reply. */
data class CappedReply(
    val text: String,
    /** Text follows the cut: the rest is left to the chat. */
    val cut: Boolean = false,
    /** List items (or table rows) after the cut. */
    val remainingItems: Int = 0,
    /** The last sentence of the dropped tail that asks the user something; empty if none. */
    val ask: String = "",
    /** When that ask is a pick: each dropped option as its name and first clause. */
    val options: List<String> = emptyList(),
)

private fun wordCount(text: String): Int = text.split(SPACES).count { it.isNotEmpty() }

private fun plain(text: String): String = text.replace(LINK, "$1").replace(MARKUP, "").replace(SPACES, " ").trim()

private fun firstClause(text: String, stop: Regex): String =
    text.split(stop)[0].trim().split(' ').take(OPTION_CLAUSE_WORDS).joinToString(" ")

private fun lastAsk(tail: String): String {
    val sentences = tail.split('\n').flatMap { line -> SENTENCE.findAll(plain(line)).map { it.value.trim() }.toList() }
    return sentences.reversed().firstOrNull { QUESTION_END.containsMatchIn(it) || REQUEST.containsMatchIn(it) }.orEmpty()
}

/** One dropped option, short: "Hestia, contemporary American." (null: the line is not an option). */
private fun optionDigest(line: String, isListItem: Boolean): String? {
    if (TABLE_ROW.containsMatchIn(line)) {
        val cells = line.split('|').map(::plain).filter { it.isNotEmpty() }
        return if (cells.size > 1) "${cells[0]}, ${firstClause(cells[1], Regex("[,;.(]"))}." else null
    }
    val text = plain(line)
    NAMED.find(text)?.let { return "${it.groupValues[1]}, ${firstClause(it.groupValues[2], Regex("[,;.(]"))}." }
    return if (isListItem && text.isNotEmpty()) "${firstClause(text, Regex("""[;.(]|\s[—–]\s"""))}." else null
}

private fun tailOptions(tail: String, ask: String): List<String> {
    val lines = tail.split('\n').filter { it.isNotBlank() && ask !in plain(it) }
    // A table's header is the row just above its rule; neither is an option.
    return lines.filterIndexed { i, line -> !TABLE_RULE.matches(line) && !TABLE_RULE.matches(lines.getOrElse(i + 1) { "" }) }
        .mapNotNull { optionDigest(it, LIST_LINE.containsMatchIn(it)) }
}

private fun cutAt(raw: String, end: Int, remainingItems: Int): CappedReply? {
    val tail = raw.substring(end)
    if (tail.isBlank()) return null
    val ask = lastAsk(tail)
    val options = if (ask.isNotEmpty() && CHOICE.containsMatchIn(ask)) tailOptions(tail, ask) else emptyList()
    return CappedReply(raw.substring(0, end).trimEnd(), cut = true, remainingItems = remainingItems, ask = ask, options = options)
}

/** The intro and the first item of a list, once anything follows that item. */
private fun listCut(raw: String): CappedReply? {
    val items = LIST_ITEM.findAll(raw).toList()
    val first = items.firstOrNull() ?: return null
    return cutAt(raw, first.range.last + 1, items.size - 1)
}

/** A table or code block is not speakable: the intro before it. */
private fun blockCut(raw: String): CappedReply? {
    val block = TABLE_OR_CODE.find(raw) ?: return null
    val rows = raw.substring(block.range.first).split('\n').count { it.trim().startsWith("|") }
    return cutAt(raw, block.range.first, maxOf(0, rows - 2))
}

/** An ordinary long reply: whole sentences up to the one that reaches [LONG_REPLY_WORDS]. */
private fun wordCut(raw: String, streaming: Boolean): CappedReply? {
    // Cutting a finished reply only a little past the cap saves seconds and costs the sentences that matter. A
    // streaming one holds at the cap instead: speaking past it and cutting back once the slack is crossed would leave
    // the spoken text ahead of the cut, and the speech paths only append.
    if (wordCount(raw) < LONG_REPLY_WORDS * (if (streaming) 1.0 else WORD_CUT_SLACK)) return null
    for (match in BOUNDARY.findAll(raw)) {
        val end = match.range.last + 1
        if (wordCount(raw.substring(0, end)) >= LONG_REPLY_WORDS) return cutAt(raw, end, 0)
    }
    return null
}

/**
 * The part of [raw] (a reply's markdown) the voice says. [streaming]: the reply is still being written, or is being
 * fed to the voice as it's written; what it returns then is always a prefix of what any longer stream returns.
 */
fun capSpokenReply(raw: String, streaming: Boolean = false): CappedReply =
    listCut(raw) ?: blockCut(raw) ?: wordCut(raw, streaming) ?: CappedReply(raw)

/**
 * What follows the spoken start of a cut reply: the options to pick from, the pointer to the chat ([fullAnswerLine]),
 * then its question, so the voice ends on what the user must answer.
 */
fun cutReplyClosing(capped: CappedReply, fullAnswerLine: String): String =
    (capped.options + fullAnswerLine + capped.ask).filter { it.isNotEmpty() }.joinToString(" ")

/**
 * [raw] as the voice says it with the long-reply cap on: the start, and once the reply is [complete], the closing.
 * While it's still being written it's held at the cap, and what it returns only ever grows, through the closing, so a
 * voice fed as it's written never has to take anything back. Markdown still, for the speakable pass that follows.
 */
fun shortSpokenReply(raw: String, fullAnswerLine: String, complete: Boolean = true): String {
    val capped = capSpokenReply(raw, streaming = !complete)
    if (!capped.cut) return raw
    return if (complete) capped.text + "\n\n" + cutReplyClosing(capped, fullAnswerLine) else capped.text
}
