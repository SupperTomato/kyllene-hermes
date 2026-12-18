package dev.hermeskotlin.ui.sensitivecontrol

/*
 * The Hermes keyboard's transforms (R3-20-1, after aide-hermes' task table and TransformController; reimplemented):
 * one tap sends the field's text (or the selected part) to Hermes with an instruction, as one turn, and the result is
 * offered to put back. Pure: the prompt that goes and how the reply is read.
 */

/** A transform the keyboard offers. */
enum class SensitiveTransform {
    Rephrase,
    FixGrammar,
    Shorter,
    Formal,
    Friendly,
    Bullets,
    Summarize,
    Translate,

    /** Three short replies to the message in the field, one tapped to put in. */
    Replies,

    /** An instruction the person said ("make it sound less angry"). */
    Spoken,
}

/** The most text one transform sends; longer is refused before anything goes. */
const val SENSITIVE_TRANSFORM_MAX_CHARS = 8_000

/** The order the keyboard shows them in. Spoken has its own button. */
val SENSITIVE_TRANSFORM_ORDER = listOf(
    SensitiveTransform.Rephrase,
    SensitiveTransform.FixGrammar,
    SensitiveTransform.Shorter,
    SensitiveTransform.Friendly,
    SensitiveTransform.Formal,
    SensitiveTransform.Bullets,
    SensitiveTransform.Summarize,
    SensitiveTransform.Translate,
    SensitiveTransform.Replies,
)

/**
 * The prompt for [transform] of [text]: [language] is Translate's target, [instruction] what was said for Spoken. Null
 * when there's nothing to send ([text] blank, too long, or Spoken without an instruction).
 */
fun sensitiveTransformPrompt(transform: SensitiveTransform, text: String, language: String = "English", instruction: String? = null): String? {
    if (text.isBlank() || text.length > SENSITIVE_TRANSFORM_MAX_CHARS) return null
    val task = when (transform) {
        SensitiveTransform.Rephrase -> "Rephrase it so it reads naturally, keeping its meaning, language and tone."
        SensitiveTransform.FixGrammar -> "Correct its grammar, spelling and punctuation only. Keep its words, meaning, language and style otherwise."
        SensitiveTransform.Shorter -> "Make it shorter and clearer, keeping everything it says and its language."
        SensitiveTransform.Formal -> "Rewrite it in a more formal, professional tone, in the same language."
        SensitiveTransform.Friendly -> "Rewrite it in a warmer, friendlier tone, in the same language."
        SensitiveTransform.Bullets -> "Turn it into a short list of bullet points starting with \"- \", in the same language."
        SensitiveTransform.Summarize -> "Summarize it in one to three sentences, in the same language."
        SensitiveTransform.Translate -> "Translate it into ${language.trim().ifEmpty { "English" }.take(60)}."
        SensitiveTransform.Replies ->
            "It is a message I received. Suggest exactly three different short replies I could send, in its language. " +
                "Write them as lines starting with \"1. \", \"2. \" and \"3. \" and nothing else."
        SensitiveTransform.Spoken -> {
            val said = instruction?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            "Do this to it: ${said.take(500)}"
        }
    }
    return buildString {
        append("I'm typing in another app on my phone and want help with the text in the field. ")
        append(task)
        append(" Reply with only the result: no preamble, no explanation, no quotation marks around it, and use no tools.")
        append("\n\nText:\n\"\"\"\n")
        append(text)
        append("\n\"\"\"")
    }
}

/**
 * What to offer back from [reply] to [transform]: Replies gives up to three, each its own choice; the rest one text.
 * Wrapping quotes, a lone code fence and a "Here is…:" line in front are taken off. Empty when there's nothing usable.
 * Never throws.
 */
fun sensitiveTransformResults(transform: SensitiveTransform, reply: String): List<String> = runCatching {
    val text = unwrapReply(reply)
    if (text.isEmpty()) return@runCatching emptyList()
    if (transform != SensitiveTransform.Replies) return@runCatching listOf(text)
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val numbered = lines.mapNotNull { line -> LIST_ITEM.matchEntire(line)?.groupValues?.get(1)?.let(::unquote)?.trim() }.filter { it.isNotEmpty() }
    (numbered.ifEmpty { lines.map(::unquote) }).take(3)
}.getOrDefault(emptyList())

private val LIST_ITEM = Regex("""^(?:\d{1,2}[.)]|[-*•])\s+(.+)$""")
private val PREAMBLE = Regex("""^(?:here(?:'s| is| are)|sure|certainly|okay|ok)\b[^\n]{0,80}:\s*$""", RegexOption.IGNORE_CASE)

private fun unwrapReply(reply: String): String {
    var text = reply.trim()
    val lines = text.lines()
    if (lines.size > 1 && PREAMBLE.matches(lines.first().trim())) text = lines.drop(1).joinToString("\n").trim()
    if (text.startsWith("```") && text.endsWith("```") && text.length >= 6) {
        text = text.removePrefix("```").removeSuffix("```")
        // The fence's language word, if any, on its first line.
        val firstBreak = text.indexOf('\n')
        if (firstBreak >= 0 && text.substring(0, firstBreak).trim().all { it.isLetterOrDigit() }) text = text.substring(firstBreak + 1)
        text = text.trim()
    }
    return unquote(text).trim()
}

private val QUOTE_PAIRS = listOf("\"" to "\"", "“" to "”", "«" to "»", "„" to "“", "'" to "'", "「" to "」")

private fun unquote(text: String): String {
    val trimmed = text.trim()
    for ((open, close) in QUOTE_PAIRS) {
        if (trimmed.length >= 2 && trimmed.startsWith(open) && trimmed.endsWith(close)) {
            val inner = trimmed.substring(open.length, trimmed.length - close.length)
            // Only one pair around the whole: "a" and "b" stays as it is.
            if (open !in inner && close !in inner) return inner.trim()
        }
    }
    return trimmed
}
