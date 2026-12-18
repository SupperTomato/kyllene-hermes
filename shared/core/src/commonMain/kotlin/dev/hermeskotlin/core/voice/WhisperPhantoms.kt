package dev.hermeskotlin.core.voice

/*
 * Whisper fed noise, a click or a breath writes down phrases from its training set (video outros, subtitle credits) or
 * loops on one word. A voice chat would send that to the agent as a real request, and each one starts a turn with
 * tools. The idea comes from hermes-vox's TranscriptValidator (https://github.com/chezgoulet/hermes-vox, GPL-3.0); this
 * is written anew from what it does, with Luna's own rule: only a transcript that is WHOLLY a known phantom phrase (or a
 * pure repeat) is dropped, never a sentence that merely contains one.
 */

/** Whisper's phantom transcripts: [isPhantom] says whether a whole transcript is nothing but one. */
object WhisperPhantoms {
    /**
     * Whole transcripts Whisper writes for noise, normalised as [normalise] does (lower case, no punctuation, single
     * spaces). Single words people really say ("thank you", "bye", "okay") are not here: dropping a real one would be
     * worse than sending a phantom.
     */
    private val PHRASES: Set<String> = setOf(
        // English
        "you",
        "thank you for watching",
        "thanks for watching",
        "thank you so much for watching",
        "thank you very much for watching",
        "thank you for watching and see you next time",
        "thanks for watching and see you next time",
        "thank you for watching please subscribe",
        "thanks for watching dont forget to like and subscribe",
        "please subscribe",
        "please like and subscribe",
        "like and subscribe",
        "dont forget to like and subscribe",
        "subscribe to my channel",
        "see you in the next video",
        "ill see you in the next video",
        "see you next time",
        "thanks for listening",
        "thank you for listening",
        "subtitles by the amaraorg community",
        "subtitles by",
        "transcription by castingwords",
        "transcribed by",
        "captions by",
        // German
        "vielen dank fürs zuschauen",
        "danke fürs zuschauen",
        "untertitel im auftrag des zdf für funk 2017",
        "untertitel im auftrag des zdf 2017",
        "untertitel im auftrag des zdf 2018",
        "untertitel der amaraorg community",
        "untertitelung des zdf 2020",
        "bis zum nächsten mal",
        // Spanish
        "gracias por ver",
        "gracias por ver el video",
        "gracias por ver el vídeo",
        "muchas gracias por ver",
        "suscríbete",
        "subtítulos realizados por la comunidad de amaraorg",
        "subtítulos por la comunidad de amaraorg",
        // French
        "merci davoir regardé",
        "merci davoir regardé cette vidéo",
        "sous titres réalisés para la communauté damaraorg",
        "sous titres réalisés par la communauté damaraorg",
        "sous titrage st 501",
        "sous titrage société radio canada",
        "abonnez vous",
        // Portuguese
        "obrigado por assistir",
        "obrigada por assistir",
        "legendas pela comunidade amaraorg",
        "inscreva se no canal",
        // Hungarian
        "feliratok az amaraorg közösség által",
        "köszönöm hogy megnézted",
        // Chinese
        "谢谢观看",
        "感谢观看",
        "谢谢大家观看",
        "字幕由amaraorg社区提供",
        "请不吝点赞 订阅 转发 打赏支持明镜与点点栏目",
        "请不吝点赞订阅转发打赏支持明镜与点点栏目",
        "明镜与点点栏目",
    )

    /** What a credit line starts with: with [CREDIT_HOST] in a short transcript, it's a subtitle credit. */
    private const val CREDIT_HOST = "amaraorg"

    /** Words a subtitle credit has beside the site's name, in the app's languages. */
    private val CREDIT_WORDS = listOf(
        "subtitle", "caption", "community", "untertitel", "community", "subtítulo", "comunidad", "sous", "communauté",
        "legenda", "comunidade", "felirat", "közösség", "字幕", "社区",
    )

    /** A repeated single word counts as a phantom loop from this many times on ("the the the the the"). */
    const val WORD_REPEATS = 5

    /** A repeated phrase of [MAX_UNIT_WORDS] words or fewer counts from this many times on. */
    const val PHRASE_REPEATS = 3

    const val MAX_UNIT_WORDS = 4

    /** Whether [transcript], all of it, is one of Whisper's phantoms; false for anything with real words beside one. */
    fun isPhantom(transcript: String): Boolean {
        val trimmed = transcript.trim()
        if (trimmed.isEmpty()) return false
        // Only noise tags ("[Music]", "(applause)", "[BLANK_AUDIO]", "*sigh*") or music notes and dots.
        if (onlyTags(trimmed)) return true
        val words = normalise(trimmed)
        if (words.isEmpty()) return true
        if (words in PHRASES) return true
        val tokens = words.split(' ')
        // A credit line: short, naming the subtitle site and its subtitles or community ("is amara.org down?" stays).
        if (tokens.size <= 10 && tokens.any { CREDIT_HOST in it } && tokens.any { t -> CREDIT_WORDS.any { it in t } }) return true
        return pureRepeat(tokens) || repeatedChars(words)
    }

    /** [text] lower case, without punctuation or symbols, its words single-spaced. Letters of every script stay. */
    fun normalise(text: String): String {
        val out = StringBuilder(text.length)
        var space = false
        // A dot inside a word joins it, as in a web address ("amara.org" is "amaraorg").
        for (c in INNER_DOT.replace(text.lowercase(), "")) {
            when {
                c.isLetterOrDigit() -> {
                    if (space && out.isNotEmpty()) out.append(' ')
                    space = false
                    out.append(c)
                }
                // Apostrophes join a word ("don't" is "dont"), as the phrase list writes them.
                c == '\'' || c == '’' -> Unit
                else -> space = true
            }
        }
        return out.toString()
    }

    private val INNER_DOT = Regex("""(?<=[\p{L}\p{N}])\.(?=[\p{L}\p{N}])""")

    /** A noise tag in brackets, parentheses or asterisks, as Whisper writes them; what's left must have no words. */
    private val TAG = Regex("""\[[^\]\[]{0,40}]|\([^()]{0,40}\)|\*[^*]{0,40}\*""")

    private fun onlyTags(text: String): Boolean = TAG.containsMatchIn(text) && normalise(TAG.replace(text, " ")).isEmpty()

    /** The whole of [tokens] is one short phrase said over and over, and nothing else. */
    private fun pureRepeat(tokens: List<String>): Boolean {
        for (unit in 1..MAX_UNIT_WORDS) {
            if (tokens.size % unit != 0) continue
            val times = tokens.size / unit
            val needed = if (unit == 1) WORD_REPEATS else PHRASE_REPEATS
            // A known phantom said twice is one too ("Thanks for watching. Thanks for watching.").
            val phrase = tokens.subList(0, unit).joinToString(" ")
            val enough = times >= needed || (times >= 2 && phrase in PHRASES)
            if (!enough) continue
            if ((0 until tokens.size).all { tokens[it] == tokens[it % unit] }) return true
        }
        // A known phrase of any length said twice or more.
        for (phrase in PHRASES) {
            val n = phrase.split(' ').size
            if (n <= MAX_UNIT_WORDS || tokens.size % n != 0 || tokens.size / n < 2) continue
            val unit = tokens.subList(0, n).joinToString(" ")
            if (unit == phrase && (0 until tokens.size).all { tokens[it] == tokens[it % n] }) return true
        }
        return false
    }

    /** Scripts written without spaces: one short run of characters repeated ("哈哈哈哈哈哈哈哈"). */
    private fun repeatedChars(words: String): Boolean {
        if (' ' in words || words.length < 8) return false
        for (unit in 1..4) {
            if (words.length % unit != 0 || words.length / unit < 4) continue
            if (words.indices.all { words[it] == words[it % unit] }) return true
        }
        return false
    }
}

/**
 * [transcript] as a voice turn should take it: blank where it is wholly a Whisper phantom and [enabled], so it's never
 * sent. [onDropped] hears that one was dropped (the "heard only noise" hint).
 */
fun withoutWhisperPhantom(transcript: String, enabled: Boolean, onDropped: () -> Unit = {}): String =
    if (enabled && WhisperPhantoms.isPhantom(transcript)) {
        onDropped()
        ""
    } else {
        transcript
    }

/**
 * A live transcription whose final words pass [withoutWhisperPhantom]: a Wyoming Whisper's phantom becomes a blank
 * transcript, as if nothing was said.
 */
class PhantomFilteredTranscription(
    private val inner: LiveTranscription,
    private val enabled: () -> Boolean,
    private val onDropped: () -> Unit,
) : LiveTranscription {
    override suspend fun send(pcm: ByteArray) = inner.send(pcm)

    override suspend fun finish(): String? = inner.finish()?.let { withoutWhisperPhantom(it, enabled(), onDropped) }

    override suspend fun close() = inner.close()
}
