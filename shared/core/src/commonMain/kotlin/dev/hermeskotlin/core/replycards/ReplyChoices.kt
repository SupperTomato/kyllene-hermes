package dev.hermeskotlin.core.replycards

/**
 * The answers a finished reply offers, as buttons under it ("reply choices", not phone-action tiles and not the
 * agent's own clarify questions): a short numbered list the reply ends on, bullets followed by a question, or a closed
 * question ("Shall I restart it?") answered Yes / No / Later. Parsed on the device from the reply's own text; nothing
 * is sent until the user taps one, and a button's [ReplyChoice.text] is exactly what goes.
 *
 * Conservative on purpose: only the reply's end counts (a list in the middle of an explanation is not a question),
 * fenced code is never read, every item must be short, and a list needs a question next to it. English, plus Chinese
 * yes/no questions. Pure Kotlin and linear in the reply's length, so the watch can use it as well.
 */
object ReplyChoices {
    data class ReplyChoice(val text: String)

    enum class Kind { Numbered, Bullets, YesNo }

    data class Offer(val question: String, val kind: Kind, val choices: List<ReplyChoice>)

    /** Longest item offered as a button: a longer one is prose, not an answer to send. */
    const val MAX_ITEM_CHARS = 90

    private const val MAX_TAIL_LINES = 24

    private val NUMBERED = Regex("""^(?:\*\*)?(\d{1,2})[.)](?:\*\*)?\s+(\S.*)$""")
    private val BULLET = Regex("""^[-•*▪◦]\s+(\S.*)$""")
    private val FENCE = Regex("""^(`{3,}|~{3,})""")

    /** Questions the reply asks to be answered yes or no, by their first words. */
    private val CLOSED_EN = Regex(
        """^(?:shall|should|can|may|could) (?:i|we)\b|^(?:do|would) you (?:want|like)\b|^(?:want|like) me to\b|""" +
            """^is it (?:ok|okay|alright|fine)\b|^(?:ok|okay) (?:to|if)\b|^are you (?:ok|okay|happy) (?:with|for|if)\b|""" +
            """^ready (?:to|for)\b|^go ahead\b|^proceed\b|^(?:should|shall) (?:it|that)\b|^(?:do you|would you) prefer that i\b|""" +
            """^(?:want|wanna) to\b|^(?:sound|sounds) good\b|^(?:does|would) that (?:work|help)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val CLOSED_ZH = Regex("""(?:要不要|是否|需要我|要我|可以吗|好吗|行吗|继续吗|开始吗|执行吗|确认吗)""")

    /** What [reply] (Markdown, finished) offers to be answered with, or null. */
    fun parse(reply: String): Offer? {
        if (reply.isBlank()) return null
        val tail = tailLines(reply) ?: return null
        if (tail.isEmpty()) return null
        numbered(tail)?.let { return it }
        bullets(tail)?.let { return it }
        return yesNo(tail)
    }

    /**
     * The reply's last lines, trimmed, without blank ones, as long as no fenced block is among them (a reply ending
     * on code offers nothing). Null when the reply ends inside or on a fence.
     */
    private fun tailLines(reply: String): List<String>? {
        // Walk back from the end line by line, without splitting the whole reply.
        val lines = ArrayList<String>()
        var end = reply.length
        while (end > 0 && lines.size < MAX_TAIL_LINES) {
            val start = reply.lastIndexOf('\n', end - 1).let { if (it < 0) 0 else it + 1 }
            val line = reply.substring(start, end).trim()
            if (line.isNotEmpty()) {
                if (FENCE.containsMatchIn(line)) {
                    return if (lines.isEmpty()) null else lines.asReversed().toList()
                }
                if (line.length > 600) break
                lines += line
            }
            end = if (start == 0) 0 else start - 1
        }
        return lines.asReversed().toList()
    }

    private fun clean(text: String): String = text.replace("**", "").replace("__", "").replace("`", "").trim().trimEnd(':', ';', ',').trim()

    private fun isQuestion(line: String): Boolean = line.endsWith("?") || line.endsWith("？")

    /** A 2-6 item numbered list at the end (or just before a closing question), with a question next to it. */
    private fun numbered(tail: List<String>): Offer? {
        var last = tail.lastIndex
        val closing = tail[last].takeIf { isQuestion(it) && NUMBERED.matchEntire(it) == null }
        if (closing != null) last--
        var first = last
        while (first >= 0 && NUMBERED.matchEntire(tail[first]) != null) first--
        first++
        val count = last - first + 1
        if (count !in 2..6) return null
        val before = tail.getOrNull(first - 1)
        val question = closing ?: before?.takeIf { isQuestion(it) || it.endsWith(":") && asksToChoose(it) } ?: return null
        val items = ArrayList<ReplyChoice>()
        var expected = -1
        for (i in first..last) {
            val m = NUMBERED.matchEntire(tail[i]) ?: return null
            val number = m.groupValues[1].toInt()
            if (expected >= 0 && number != expected) return null
            expected = number + 1
            val item = clean(m.groupValues[2])
            if (item.isEmpty() || item.length > MAX_ITEM_CHARS) return null
            items += ReplyChoice(item)
        }
        if (items.map { it.text.lowercase() }.distinct().size != items.size) return null
        return Offer(clean(question), Kind.Numbered, items)
    }

    /** 2-5 bullets the reply ends on, then a question. */
    private fun bullets(tail: List<String>): Offer? {
        val last = tail.lastIndex
        val question = tail[last].takeIf { isQuestion(it) && BULLET.matchEntire(it) == null } ?: return null
        var first = last - 1
        while (first >= 0 && BULLET.matchEntire(tail[first]) != null) first--
        first++
        val count = last - first
        if (count !in 2..5) return null
        val items = (first until last).map { i ->
            val item = clean(BULLET.matchEntire(tail[i])!!.groupValues[1])
            if (item.isEmpty() || item.length > MAX_ITEM_CHARS || isQuestion(item) && item.length > 40) return null
            ReplyChoice(item)
        }
        if (items.map { it.text.lowercase() }.distinct().size != items.size) return null
        return Offer(clean(question), Kind.Bullets, items)
    }

    /** The reply's last sentence, when it is a closed question: Yes / No / Later, in its language. */
    private fun yesNo(tail: List<String>): Offer? {
        val line = clean(tail.last())
        if (!isQuestion(line)) return null
        val sentence = lastSentence(line)
        if (sentence.length > 200) return null
        return when {
            CLOSED_ZH.containsMatchIn(sentence) -> Offer(sentence, Kind.YesNo, listOf(ReplyChoice("好的，请继续。"), ReplyChoice("不用了，谢谢。"), ReplyChoice("稍后再说。")))
            CLOSED_EN.containsMatchIn(sentence.trimStart('-', '*', '>', ' ')) ->
                // "or" between two named things is a choice between them, not a yes/no.
                if (Regex("""\bor\b""", RegexOption.IGNORE_CASE).containsMatchIn(sentence) && !sentence.lowercase().contains("or not")) null
                else Offer(sentence, Kind.YesNo, listOf(ReplyChoice("Yes, go ahead."), ReplyChoice("No, thanks."), ReplyChoice("Not now, maybe later.")))
            else -> null
        }
    }

    /** The last sentence of [line]: what follows its last `. `, `! `, `: ` or Chinese full stop. */
    fun lastSentence(line: String): String {
        val t = line.trim()
        var cut = -1
        for (i in t.length - 2 downTo 0) {
            val c = t[i]
            if ((c == '.' || c == '!' || c == ':') && t.getOrNull(i + 1) == ' ' || c == '。' || c == '！' || c == '：') {
                cut = i
                break
            }
        }
        return t.substring(cut + 1).trim()
    }

    private fun asksToChoose(line: String): Boolean {
        val l = line.lowercase()
        return listOf("option", "choose", "pick", "which", "prefer", "would you like", "do you want", "either", "select").any { it in l }
    }
}
