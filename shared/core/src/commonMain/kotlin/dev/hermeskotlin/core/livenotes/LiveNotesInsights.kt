package dev.hermeskotlin.core.livenotes

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/*
 * Live notes' thinking half, after Hermes Companion's InsightEngine (MIT): finished sentences go in; every few seconds
 * the new ones are turned into 0-3 insight cards, and a short running outline is kept that is fed back into the next
 * prompts. Pure: the caller supplies the model and the timer ([LiveNotes]).
 */

/** What an insight card is about. [key] is the word the model writes for it. */
enum class LiveNotesCardType(val key: String) {
    Concept("concept"),
    Definition("definition"),
    ExamPoint("exam_point"),
    Example("example"),
    Question("question"),
    Recap("recap"),
    ;

    companion object {
        /** The type the model named, loosely; an unknown one is a concept. */
        fun of(raw: String?): LiveNotesCardType {
            val key = raw.orEmpty().trim().lowercase().replace(' ', '_').replace('-', '_')
            return entries.firstOrNull { it.key == key } ?: Concept
        }
    }
}

/** One insight card, made [atMs] (epoch milliseconds). */
data class LiveNotesCard(val type: LiveNotesCardType, val text: String, val atMs: Long)

/**
 * The notes so far: the transcript's sentences, the cards, the running outline and what the user said the session is
 * ([context]: course, topic, level, language). [cardsUpTo] and [outlineUpTo] are how many sentences the cards and the
 * outline have taken in.
 */
data class LiveNotesDoc(
    val sentences: List<String> = emptyList(),
    val cards: List<LiveNotesCard> = emptyList(),
    val outline: String = "",
    val context: String = "",
    val cardsUpTo: Int = 0,
    val outlineUpTo: Int = 0,
) {
    val empty: Boolean get() = sentences.isEmpty() && cards.isEmpty() && outline.isBlank()

    fun withSentence(text: String): LiveNotesDoc {
        val clean = text.replace(WHITESPACE, " ").trim()
        return if (clean.isEmpty()) this else copy(sentences = sentences + clean)
    }

    /**
     * The model's [made] cards for the sentences up to [upTo]: the ones that don't repeat a recent card are kept. Returns
     * the notes and the cards that were new.
     */
    fun withCards(made: List<LiveNotesCard>, upTo: Int): Pair<LiveNotesDoc, List<LiveNotesCard>> {
        val kept = cards.toMutableList()
        val fresh = mutableListOf<LiveNotesCard>()
        for (card in made) {
            if (repeats(card, kept)) continue
            kept += card
            fresh += card
        }
        return copy(cards = kept, cardsUpTo = maxOf(cardsUpTo, upTo)) to fresh
    }

    fun withOutline(text: String, upTo: Int): LiveNotesDoc {
        val clean = text.trim()
        return if (clean.isEmpty()) this else copy(outline = clean, outlineUpTo = maxOf(outlineUpTo, upTo))
    }

    /** The transcript since sentence [from], as one text. */
    fun since(from: Int): String = sentences.drop(from).joinToString(" ").trim()

    /** The last [maxWords] words or so of the transcript, whole sentences only. */
    fun tail(maxWords: Int): String {
        var words = 0
        var from = sentences.size
        while (from > 0 && words < maxWords) {
            from--
            words += liveNotesWords(sentences[from])
        }
        return since(from)
    }
}

/** A request for the model: its [instructions] and [input], and how many sentences it covers ([upTo]). */
data class LiveNotesAsk(val instructions: String, val input: String, val upTo: Int)

object LiveNotesPrompts {
    /** Fewer new words than this give nothing worth a card or a new outline. */
    const val MIN_WORDS = 15
    /** The latest cards the model is shown, not to repeat. */
    const val RECENT_CARDS = 5
    const val MAX_CARD_CHARS = 200
    /**
     * The most new transcript one prompt carries: a model that couldn't be reached for a while leaves a lot unread, and
     * only its latest part is worth cards then.
     */
    const val MAX_NEW_CHARS = 6_000

    const val CARDS_INSTRUCTIONS = "You are a live note-taking assistant listening to a lecture or meeting in real time. " +
        "Every few seconds you get SUMMARY (what it covered so far), RECENT_CARDS (insights you already gave: never repeat " +
        "them) and NEW_TRANSCRIPT (the last few seconds of speech, may be messy speech-to-text).\n" +
        "Reply with 0-3 insight cards, one JSON object per line, and nothing else:\n" +
        "{\"type\":\"concept|definition|exam_point|example|question\",\"text\":\"...\"}\n" +
        "Rules: only react to NEW_TRANSCRIPT; if nothing meaningful is new, reply with an empty message. Each card at most " +
        "25 words, plain complete sentences, in the language of the CONTEXT if it names one, else of the transcript. " +
        "exam_point only when the speaker stresses, repeats or says it matters (in a meeting: a decision or an action item). " +
        "question = something a listener might want to ask. Never invent facts the transcript or standard knowledge does " +
        "not support. Do not use tools. Do not add commentary."

    const val OUTLINE_INSTRUCTIONS = "You keep a running outline of a live lecture or meeting. Update the outline with the " +
        "new transcript. Nested bullet outline in Markdown, at most 200 words, newest topic last, keep earlier points " +
        "unless the speaker corrected them, in the language of the CONTEXT if it names one, else of the transcript. " +
        "Reply with the outline only. Do not use tools."

    /** The cards to ask for now; null when too little is new. */
    fun cards(doc: LiveNotesDoc): LiveNotesAsk? {
        val fresh = latest(doc.since(doc.cardsUpTo))
        if (liveNotesWords(fresh) < MIN_WORDS) return null
        val input = buildString {
            if (doc.context.isNotBlank()) append("CONTEXT: ").append(doc.context.trim()).append('\n')
            append("SUMMARY: ").append(doc.outline.ifBlank { "(nothing yet)" }).append('\n')
            append("RECENT_CARDS:\n")
            val recent = doc.cards.takeLast(RECENT_CARDS)
            if (recent.isEmpty()) append("(none)\n")
            for (card in recent) append("- ").append(card.type.key).append(": ").append(card.text).append('\n')
            append("NEW_TRANSCRIPT: ").append(fresh)
        }
        return LiveNotesAsk(CARDS_INSTRUCTIONS, input, doc.sentences.size)
    }

    /** The outline to ask for now; null when too little is new. */
    fun outline(doc: LiveNotesDoc): LiveNotesAsk? {
        val fresh = latest(doc.since(doc.outlineUpTo))
        if (liveNotesWords(fresh) < MIN_WORDS) return null
        val input = buildString {
            if (doc.context.isNotBlank()) append("CONTEXT: ").append(doc.context.trim()).append('\n')
            append("PREVIOUS_SUMMARY: ").append(doc.outline.ifBlank { "(none)" }).append('\n')
            append("NEW_TRANSCRIPT: ").append(fresh)
        }
        return LiveNotesAsk(OUTLINE_INSTRUCTIONS, input, doc.sentences.size)
    }
}

/** The end of [text] that fits a prompt, from a word's start. */
private fun latest(text: String): String =
    if (text.length <= LiveNotesPrompts.MAX_NEW_CHARS) text else "…" + text.takeLast(LiveNotesPrompts.MAX_NEW_CHARS).substringAfter(' ')

/** Cards from the model's reply: JSON lines, with code fences, prose around them, unknown types and junk taken in stride. */
fun parseLiveNotesCards(reply: String?, atMs: Long): List<LiveNotesCard> {
    if (reply == null) return emptyList()
    val cards = mutableListOf<LiveNotesCard>()
    for (raw in reply.lines()) {
        val line = raw.trim()
        val start = line.indexOf('{')
        val end = line.lastIndexOf('}')
        if (start < 0 || end <= start) continue
        val card = runCatching { cardJson.parseToJsonElement(line.substring(start, end + 1)).jsonObject }.getOrNull() ?: continue
        var text = (card["text"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) continue
        if (text.length > LiveNotesPrompts.MAX_CARD_CHARS) text = text.take(LiveNotesPrompts.MAX_CARD_CHARS - 1).trim() + "…"
        cards += LiveNotesCard(LiveNotesCardType.of((card["type"] as? JsonPrimitive)?.contentOrNull), text, atMs)
        if (cards.size == 3) break
    }
    return cards
}

/** An outline the model wrote back, as it's shown: no code fence around it. */
fun liveNotesOutline(reply: String?): String {
    var text = reply?.trim().orEmpty()
    if (text.startsWith("```")) text = text.removePrefix("```").substringAfter('\n', "").removeSuffix("```").trim()
    return text
}

fun liveNotesWords(text: String): Int = text.trim().let { if (it.isEmpty()) 0 else it.split(WHITESPACE).size }

/** Headings of the exported notes, in the app's language. */
data class LiveNotesHeadings(
    val title: String = "Live notes",
    val summary: String = "Summary",
    val examPoints: String = "Key points",
    val insights: String = "Insights",
    val transcript: String = "Transcript",
    val minutes: (Long) -> String = { "$it min" },
    val type: (LiveNotesCardType) -> String = { type ->
        when (type) {
            LiveNotesCardType.Concept -> "Concepts"
            LiveNotesCardType.Definition -> "Definitions"
            LiveNotesCardType.ExamPoint -> "Key points"
            LiveNotesCardType.Example -> "Examples"
            LiveNotesCardType.Question -> "Questions"
            LiveNotesCardType.Recap -> "Recaps"
        }
    },
)

/** The whole session as one Markdown note: [title] (else the context, else the heading), [whenText], the outline, cards, transcript. */
fun liveNotesMarkdown(doc: LiveNotesDoc, whenText: String, seconds: Long, headings: LiveNotesHeadings = LiveNotesHeadings(), title: String? = null): String =
    buildString {
        val heading = title?.takeIf { it.isNotBlank() } ?: doc.context.lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: headings.title
        append("# ").append(heading).append("\n\n")
        append('*').append(whenText).append(" · ").append(headings.minutes(seconds / 60)).append("*\n\n")
        if (doc.context.isNotBlank() && doc.context.trim() != heading) append("> ").append(doc.context.trim().replace("\n", "\n> ")).append("\n\n")
        if (doc.outline.isNotBlank()) append("## ").append(headings.summary).append("\n\n").append(doc.outline.trim()).append("\n\n")
        val key = doc.cards.filter { it.type == LiveNotesCardType.ExamPoint }
        if (key.isNotEmpty()) {
            append("## ").append(headings.examPoints).append("\n\n")
            for (card in key) append("- ").append(card.text).append('\n')
            append('\n')
        }
        val others = doc.cards.filter { it.type != LiveNotesCardType.ExamPoint }
        if (others.isNotEmpty()) {
            append("## ").append(headings.insights).append("\n\n")
            for (type in LiveNotesCardType.entries) {
                val ofType = others.filter { it.type == type }
                if (ofType.isEmpty()) continue
                append("### ").append(headings.type(type)).append("\n\n")
                for (card in ofType) append("- ").append(card.text).append('\n')
                append('\n')
            }
        }
        append("## ").append(headings.transcript).append("\n\n")
        append(doc.sentences.joinToString(" "))
    }.trim() + "\n"

/** Whether [card] says what one of the last dozen [cards] said: the same words, or most of the same words. */
private fun repeats(card: LiveNotesCard, cards: List<LiveNotesCard>): Boolean {
    val words = tokens(card.text)
    for (other in cards.takeLast(12)) {
        if (other.text.equals(card.text, ignoreCase = true)) return true
        val theirs = tokens(other.text)
        if (words.isEmpty() || theirs.isEmpty()) continue
        val both = words.intersect(theirs).size
        val any = words.union(theirs).size
        if (both.toDouble() / any >= 0.7) return true
    }
    return false
}

private fun tokens(text: String): Set<String> = text.lowercase().split(NOT_A_WORD).filter { it.length > 2 }.toSet()

private val cardJson = Json { ignoreUnknownKeys = true; isLenient = true }
private val WHITESPACE = Regex("""\s+""")
private val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")
