package dev.hermeskotlin.wearlink

/**
 * Which language a reply (or one sentence of it) is written in, well enough to pick a voice that speaks it. Shared by
 * the phone and the watch, which both read replies with a text-to-speech voice of their own.
 *
 * Scripts settle Chinese, Japanese, Korean, Arabic, Hindi, Bengali, Greek, Hebrew, Thai and the Cyrillic languages.
 * Latin-script languages are told apart by their common words and by letters only one of them uses (ß, ł, ő…); a word
 * several languages share counts for each, so it can't tip the balance, and a tie goes to the first [preferred]
 * language among those tied. Latin text that gives nothing away is English when the preferred language isn't written
 * in Latin letters: on a phone set to Chinese, an English answer must not go to the Chinese voice (R3-5-2).
 *
 * The word lists and the script rules follow dudan's LanguageGuess (MIT); Chinese is told from Japanese by kana alone.
 */
object SpokenLanguageGuess {
    /**
     * The language code (`en`, `zh`, `de`…) [text] is in, or null when it gives nothing to go on (a number, a name).
     * [preferred] settles ties: the phone's languages, most likely first, as codes or tags (`zh-CN`).
     */
    fun guess(text: String, preferred: List<String> = emptyList()): String? {
        val prefs = preferred.map(::spokenLanguageCode).filter { it.isNotEmpty() }
        script(text)?.let { return it }
        if (!hasLatin(text)) return null
        val scores = mutableMapOf<String, Int>()
        val lower = text.lowercase()
        lower.split(NON_LETTERS).take(MAX_WORDS).forEach { word ->
            if (word.isEmpty()) return@forEach
            WORDS[word]?.forEach { language -> scores[language] = (scores[language] ?: 0) + 1 }
        }
        lower.forEach { char ->
            LETTERS[char]?.let { language -> scores[language] = (scores[language] ?: 0) + 1 }
            if (char in VIETNAMESE) scores["vi"] = (scores["vi"] ?: 0) + 1
        }
        val best = scores.values.maxOrNull()
        if (best != null) {
            val top = scores.filterValues { it == best }.keys
            (top.singleOrNull() ?: prefs.firstOrNull { it in top })?.let { return it }
            // A tie the preferred languages don't settle: English when it's among them, as most model replies are.
            if ("en" in top) return "en"
            return null
        }
        // Latin letters and nothing else to go on: the phone's own language if that's written in Latin letters,
        // English otherwise (a Chinese or Japanese preference must not read Latin text).
        val first = prefs.firstOrNull()
        return if (first != null && first !in NON_LATIN) first else "en"
    }

    /** Whether [text] has a Latin letter. */
    private fun hasLatin(text: String): Boolean = text.any { it in 'A'..'Z' || it in 'a'..'z' || it in '\u00C0'..'\u024F' || it in '\u1E00'..'\u1EFF' }

    /** The language a non-Latin script gives away (`zh`, `ja`, `ru`…), or null for Latin text (or no letters). */
    fun scriptLanguage(text: String): String? = script(text)

    private fun script(text: String): String? {
        val counts = mutableMapOf<String, Int>()
        var ukrainian = false
        var russian = false
        var bulgarian = false
        var i = 0
        var seen = 0
        while (i < text.length && seen < MAX_CHARS) {
            val c = text[i]
            val point: Int
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                point = 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                i += 2
            } else {
                point = c.code
                i++
            }
            seen++
            val script = scriptOf(point) ?: continue
            // A Chinese character or Hangul syllable carries about as much as a short Latin word.
            val weight = if (script == HAN || script == KANA || script == HANGUL) 3 else 1
            counts[script] = (counts[script] ?: 0) + weight
            if (script == CYRILLIC) when (c.lowercaseChar()) {
                'і', 'ї', 'є', 'ґ' -> ukrainian = true
                'ы', 'э', 'ё' -> russian = true
                'ъ' -> bulgarian = true
            }
        }
        // Japanese mixes kana with Chinese characters: any kana makes the Chinese characters Japanese.
        if ((counts[KANA] ?: 0) > 0) counts[KANA] = (counts[KANA] ?: 0) + (counts.remove(HAN) ?: 0)
        val total = counts.values.sum()
        if (total == 0) return null
        // Only Japanese writes kana and only Korean Hangul, so a third of the text settles it, even when code
        // names or English terms make up the rest.
        val own = listOf(KANA, HANGUL).firstOrNull { 3 * (counts[it] ?: 0) >= total }
        return when (own ?: counts.maxByOrNull { it.value }?.key) {
            HANGUL -> "ko"
            KANA -> "ja"
            HAN -> "zh"
            ARABIC -> "ar"
            DEVANAGARI -> "hi"
            BENGALI -> "bn"
            GREEK -> "el"
            HEBREW -> "he"
            THAI -> "th"
            CYRILLIC -> when {
                ukrainian -> "uk"
                russian -> "ru"
                // Bulgarian writes ъ as a vowel all the time; Russian hardly uses it.
                bulgarian -> "bg"
                else -> "ru"
            }
            else -> null
        }
    }

    /** The script of a letter, for the scripts that give their language away; LATIN for Latin letters, else null. */
    private fun scriptOf(point: Int): String? = when (point) {
        in 0x41..0x5A, in 0x61..0x7A, in 0xC0..0x24F, in 0x1E00..0x1EFF -> if (point == 0xD7 || point == 0xF7) null else LATIN
        in 0x370..0x3FF, in 0x1F00..0x1FFF -> GREEK
        in 0x400..0x52F -> CYRILLIC
        in 0x590..0x5FF -> HEBREW
        in 0x600..0x6FF, in 0x750..0x77F, in 0x8A0..0x8FF, in 0xFB50..0xFDFF, in 0xFE70..0xFEFF -> ARABIC
        in 0x900..0x97F -> DEVANAGARI
        in 0x980..0x9FF -> BENGALI
        in 0xE00..0xE7F -> THAI
        in 0x1100..0x11FF, in 0x3130..0x318F, in 0xAC00..0xD7AF -> HANGUL
        in 0x3040..0x30FF, in 0x31F0..0x31FF, in 0xFF66..0xFF9F -> KANA
        in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xF900..0xFAFF, in 0x20000..0x3FFFF -> HAN
        else -> null
    }

    private const val LATIN = "latin"
    private const val GREEK = "greek"
    private const val CYRILLIC = "cyrillic"
    private const val HEBREW = "hebrew"
    private const val ARABIC = "arabic"
    private const val DEVANAGARI = "devanagari"
    private const val BENGALI = "bengali"
    private const val THAI = "thai"
    private const val HANGUL = "hangul"
    private const val KANA = "kana"
    private const val HAN = "han"

    /** Languages not written in Latin letters: a preference for one of them doesn't claim Latin text. */
    private val NON_LATIN = setOf("zh", "ja", "ko", "ar", "hi", "bn", "el", "he", "th", "ru", "uk", "bg", "fa", "ur")

    private val NON_LETTERS = Regex("[^\\p{L}]+")
    private const val MAX_WORDS = 400
    private const val MAX_CHARS = 2000

    /** Vowels with tone marks only Vietnamese writes. */
    private val VIETNAMESE: Set<Char> = ("ơư" + (0x1EA0..0x1EF9).map { it.toChar() }.joinToString("")).toSet()

    /** Letters a single one of these languages uses. */
    private val LETTERS: Map<Char, String> = buildMap {
        fun put(chars: String, language: String) = chars.forEach { put(it, language) }
        put("ß", "de")
        put("łąęśźżń", "pl")
        put("řěů", "cs")
        put("őű", "hu")
        put("șțţ", "ro")
        put("ğış", "tr")
        put("ñ¿¡", "es")
        put("ã", "pt")
        put("œ", "fr")
        put("æø", "da")
    }

    // Function words, greetings and short answers. A word several languages use is listed for each of them, so in a
    // short reply it ties and the preferred language decides. Words English and Dutch both use all the time ("is",
    // "in", "was", "we") tell neither apart, so they stay out.
    private val LISTS = mapOf(
        "en" to "the and not you to that for on with are this it be but also what can as have will from your an or by at " +
            "hello hi thanks thank yes no sure okay great good morning evening night today tomorrow yesterday done please " +
            "just all there here would could should do i my me we they he she which when how why been has had more",
        "nl" to "de het een en niet je ik van dat die voor op met zijn er maar ook wat kan naar als dit jij wij heb wordt nog " +
            "bij uit hoi hallo dag bedankt dank graag prima gedaan klopt zeker natuurlijk nee ja goed geen wel veel vandaag " +
            "morgen gisteren misschien alleen altijd om ben al dan nu te na",
        "de" to "der die das und ist nicht ich du sie ihr es ein eine einen mit auf für zu von dem den sich auch wenn aber " +
            "oder noch nur wie wird werden sind hast habe hat mir mich dir dich gibt schon heute morgen gestern danke bitte ja " +
            "nein gut hallo guten tag jetzt sehr über bei nach aus im zum zur dass weil diese dieser kein keine",
        "fr" to "le la les un une des et est pas je tu il elle nous vous ils que qui pour dans sur avec ce cette mais ou " +
            "très bien merci bonjour salut oui non du au aux sont été être avoir fait de en aujourd demain",
        "es" to "el la los las un una y es no que de del en por para con se lo su al como más pero está están son muy hoy " +
            "mañana ayer gracias hola sí bien también este esta eso hay yo usted",
        "it" to "il lo la gli le un una è non che di da per con mi ti si ci sono sei del della dei al alla ma anche più " +
            "molto oggi domani ieri grazie ciao sì bene questo questa ho hai ha abbiamo perché",
        "pt" to "os as um uma é não que de do da dos das em no na para com por se mais muito mas como você eu ele ela nós " +
            "está são hoje amanhã ontem obrigado obrigada olá sim bem também isso isto tem",
        "sv" to "och att det som en är inte jag du vi ni de den på för med till av om men har kan ska vill var hur vad här där " +
            "också mycket idag imorgon igår tack hej ja nej bra eller så nu från efter mig dig",
        "da" to "og at det som en er ikke jeg du vi de den på for med til af om men har kan skal vil var hvordan hvad der " +
            "også meget dag tak hej ja nej godt eller så nu fra efter mig dig",
        "pl" to "na nie się to jest że jak ale co po tak od za mnie ja ty czy jestem są był była dla przez już bardzo " +
            "dzisiaj jutro wczoraj dziękuję cześć dzień dobry proszę mam masz może tylko też",
        "cs" to "je se na že to jak ale co po tak od za mě já ty jsem jsou byl pro už velmi dnes zítra včera děkuji " +
            "ahoj dobrý den prosím mám máš může jen také není ne",
        "hu" to "az és hogy nem egy van meg de ez azt ki mi el csak már még mint vagy ha nagyon ma holnap tegnap " +
            "köszönöm szia igen jó itt ott kell lehet után minden volt lesz nincs én te ön",
        "ro" to "și de la în nu că cu pe un este sunt se ce mai pentru din care dar foarte azi astăzi mâine ieri mulțumesc " +
            "salut da bine acest această ai are eu tu el ea noi voi fi poate",
        "tr" to "ve bir bu da de için ile ne çok ama gibi daha var yok ben sen biz siz değil mi mı mu mü evet hayır merhaba " +
            "teşekkürler teşekkür bugün yarın dün iyi şimdi sonra olarak olan kadar",
        "fi" to "ja on ei se että oli olen ovat minä sinä hän te mutta tai kun jos niin myös vain nyt tänään huomenna " +
            "eilen kiitos hei kyllä hyvä erittäin tämä tuo mitä miten kanssa jo vielä",
        "id" to "dan yang di ke dari ini itu untuk dengan tidak ada saya kamu anda kami kita mereka akan sudah belum bisa " +
            "juga sangat hari besok kemarin terima kasih halo ya baik apa bagaimana karena atau tetapi tapi dalam pada",
        "vi" to "và là của có không tôi bạn một những các được cho với này đó rất hôm nay ngày mai cảm ơn xin chào",
    )

    /** Each word and the languages it belongs to. */
    private val WORDS: Map<String, List<String>> = buildMap<String, MutableList<String>> {
        LISTS.forEach { (language, list) -> list.split(' ').forEach { getOrPut(it) { mutableListOf() } += language } }
    }
}

/** The language part of a tag such as `zh-CN` or `en_US`, lower case; Java's old codes as today's (`in` → `id`). */
fun spokenLanguageCode(tag: String): String = when (val language = tag.trim().substringBefore('-').substringBefore('_').lowercase()) {
    "in" -> "id"
    "iw" -> "he"
    "ji" -> "yi"
    else -> language
}

/** One stretch of a reply read in one language: [language] is a code (`en`), null when it's not known. */
data class SpokenPhrase(val text: String, val language: String?)

/** How read-aloud picks its voice's language. */
enum class SpokenLanguageMode {
    /** As before: the voice's own language for everything. */
    Off,

    /** One language for the whole reply, the one most of it is in. */
    Reply,

    /** Sentence by sentence, so a reply mixing two languages has each part read by a voice for it. */
    Sentence,
}

/**
 * Cuts [text] into the phrases it's read in ([SpokenLanguageMode]): with [SpokenLanguageMode.Sentence], each sentence
 * gets its own language and neighbours in the same language go together; with [SpokenLanguageMode.Reply], the whole
 * reply is one phrase in the language most of it is in. [detect] is the device's own language detector where there is
 * one (Android's TextClassifier): its answer for a sentence counts when it gives one, the guesser's otherwise. A
 * sentence that gives nothing away (`OK.`, a number) takes the language of the one before it, or the reply's.
 */
fun planSpokenPhrases(
    text: String,
    preferred: List<String>,
    mode: SpokenLanguageMode,
    detect: ((String) -> String?)? = null,
): List<SpokenPhrase> {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return emptyList()
    if (mode == SpokenLanguageMode.Off) return listOf(SpokenPhrase(trimmed, null))
    // A script settles it outright (kana is Japanese, Hangul Korean); for Latin text the device's detector knows more
    // languages than the word lists do.
    fun languageOf(piece: String): String? = SpokenLanguageGuess.scriptLanguage(piece)
        ?: detect?.let { runCatching { it(piece) }.getOrNull()?.let(::spokenLanguageCode)?.takeIf { code -> code.isNotEmpty() } }
        ?: SpokenLanguageGuess.guess(piece, preferred)
    val whole = SpokenLanguageGuess.guess(trimmed, preferred)
    if (mode == SpokenLanguageMode.Reply) return listOf(SpokenPhrase(trimmed, languageOf(trimmed) ?: whole))
    val sentences = spokenSentences(trimmed)
    val tagged = sentences.map { it to languageOf(it) }
    val phrases = mutableListOf<SpokenPhrase>()
    var last: String? = null
    for ((sentence, guessed) in tagged) {
        // Nothing to go on: it goes with what's around it rather than switching voice for a word.
        val language = guessed ?: last ?: whole
        if (phrases.isNotEmpty() && phrases.last().language == language) {
            val previous = phrases.removeAt(phrases.lastIndex)
            phrases += SpokenPhrase(joinSentences(previous.text, sentence), language)
        } else {
            phrases += SpokenPhrase(sentence, language)
        }
        last = language
    }
    return phrases
}

/** [before] then [after] as one phrase: a space between them, except after a Chinese or Japanese stop. */
private fun joinSentences(before: String, after: String): String =
    if (before.isNotEmpty() && before.last() in UNSPACED_ENDS) before + after else "$before $after"

/**
 * [text] cut at sentence ends (`.`, `!`, `?` followed by a space, a Chinese or Japanese stop anywhere) and at line
 * breaks. A stop between digits (`4.6`) or inside a word (`notes.md`) is no end. Every piece is trimmed and non-empty.
 */
fun spokenSentences(text: String): List<String> {
    val pieces = mutableListOf<String>()
    var start = 0
    var i = 0
    fun cut(end: Int) {
        val piece = text.substring(start, end).trim()
        if (piece.isNotEmpty()) pieces += piece
        start = end
    }
    while (i < text.length) {
        val c = text[i]
        when {
            c == '\n' -> {
                cut(i)
                i++
                start = i
                continue
            }
            c in UNSPACED_ENDS -> {
                var end = i + 1
                while (end < text.length && (text[end] in UNSPACED_ENDS || text[end] in CLOSERS)) end++
                cut(end)
                i = end
                continue
            }
            c in SPACED_ENDS -> {
                var end = i + 1
                while (end < text.length && (text[end] in SPACED_ENDS || text[end] in CLOSERS)) end++
                if (end >= text.length || text[end].isWhitespace()) {
                    cut(end)
                    i = end
                    continue
                }
                i = end
                continue
            }
        }
        i++
    }
    cut(text.length)
    return pieces
}

private const val SPACED_ENDS = ".!?;؟۔।"
private const val UNSPACED_ENDS = "。！？；｡"
private const val CLOSERS = "\"')]”’»›」』）】》〉"
