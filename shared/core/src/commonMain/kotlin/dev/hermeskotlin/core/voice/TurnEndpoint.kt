package dev.hermeskotlin.core.voice

import kotlin.concurrent.Volatile

/**
 * End-of-turn timing for the voice chat, from the words heard so far (Hermes Desktop's voice-endpointing.ts). A fixed
 * pause is either dead air after a finished question or a cut-off mid-thought; the live transcript says which. A turn
 * that reads as finished ends after a short pause, one that trails off ("and…", "um", "the") or has no words yet
 * waits for the long one.
 *
 * Fed the live words ([heard]) on one thread and read by the recorder on another, a frame at a time.
 */
class TurnEndpoint(
    /** The pause after a turn that reads as finished, at the least. */
    private val completeMs: Long = COMPLETE_MS,
    /** The pause after one that trails off, at the least. */
    private val incompleteMs: Long = INCOMPLETE_MS,
) {
    @Volatile private var words: String = ""

    /** The words so far, all of them, as the live transcript has them. */
    fun heard(transcript: String) {
        words = transcript
    }

    /**
     * The pause that ends the turn now, around the one picked in Settings ([pauseMs]): with no words yet, [pauseMs]
     * as it is; for a turn that reads as finished, half of it, never under [completeMs]; for one that trails off,
     * never under [incompleteMs] nor [pauseMs].
     */
    fun holdMs(pauseMs: Long): Long {
        val said = words
        if (said.isBlank()) return pauseMs
        return when (utteranceShape(said)) {
            UtteranceShape.Complete -> minOf(pauseMs, maxOf(completeMs, pauseMs / 2))
            UtteranceShape.Incomplete -> maxOf(pauseMs, incompleteMs)
        }
    }

    companion object {
        /** Desktop's DEFAULT_ENDPOINT_MS. */
        const val COMPLETE_MS = 600L
        /** Desktop's DEFAULT_ENDPOINT_MAX_MS. */
        const val INCOMPLETE_MS = 1_400L
    }
}

enum class UtteranceShape { Complete, Incomplete }

/**
 * Does [transcript] read as a finished turn? A bare stop phrase is incomplete on purpose: "Stop. Actually, …" must not
 * end at the full stop. Chinese is read by its last characters, as it has no spaces between words.
 */
fun utteranceShape(transcript: String): UtteranceShape {
    val text = transcript.trim()
    val spoken = endpointWords(text)
    if (spoken.isEmpty() || isVoiceStopCommand(text) || TRAILING_CONTINUATION.containsMatchIn(text)) return UtteranceShape.Incomplete
    if (spoken.last() in TRAILING_INCOMPLETE) return UtteranceShape.Incomplete
    val bare = text.trimEnd { !it.isLetterOrDigit() }
    if (TRAILING_INCOMPLETE_CJK.any { bare.endsWith(it) }) return UtteranceShape.Incomplete
    return if (SENTENCE_END.containsMatchIn(text) || spoken.first() in COMPLETE_OPENERS) UtteranceShape.Complete else UtteranceShape.Incomplete
}

private fun endpointWords(text: String): List<String> =
    text.lowercase().replace(POSSESSIVE, "").split(NON_WORD).filter { it.isNotEmpty() }

private val POSSESSIVE = Regex("""[’']s\b""")
private val NON_WORD = Regex("""[^\p{L}\p{N}']+""")
private val SENTENCE_END = Regex("""[.!?。！？]["'”’)\]」』）]*$""")
private val TRAILING_CONTINUATION = Regex("""[,;:\-–—…，、；：]$""")

/** A trailing word that promises more: conjunctions, fillers, articles, prepositions and possessives never end a thought. */
private val TRAILING_INCOMPLETE = setOf(
    "a", "about", "actually", "after", "ah", "an", "and", "as", "at", "because", "before", "but", "by", "cause", "er",
    "erm", "for", "from", "hmm", "if", "in", "into", "is", "like", "mm", "my", "of", "on", "or", "our", "so", "than",
    "that", "the", "their", "then", "to", "uh", "um", "unless", "until", "was", "what", "when", "where", "which",
    "while", "with", "your",
)

/** The same for Chinese, which ends a word without a space: conjunctions and fillers that promise more. */
private val TRAILING_INCOMPLETE_CJK = listOf(
    "和", "跟", "与", "或者", "还是", "但是", "可是", "不过", "然后", "因为", "所以", "如果", "而且", "并且", "就是",
    "那个", "这个", "嗯", "呃", "啊", "的话", "比如", "还有",
)

/** Opening words of a question or a command: such a turn is usually whole once the speaker pauses, even unpunctuated. */
private val COMPLETE_OPENERS = setOf(
    "are", "call", "can", "check", "could", "did", "do", "does", "find", "give", "how", "is", "open", "play", "read",
    "remind", "search", "send", "set", "should", "show", "start", "tell", "turn", "was", "what", "when", "where",
    "which", "who", "why", "will", "would",
)
