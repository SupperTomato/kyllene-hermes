package dev.hermeskotlin.ui.assistant

/**
 * A question addressed by voice: "Ask Codex whether the build passed", "Tell Scribe to note this down", "问 Codex 构建
 * 过了吗" go to that bot; "Switch to my groceries chat", "Open the trip chat", "打开旅行对话" open that chat. Only the
 * leading words are looked at, and a bot only counts when one of the gateway's bots has that name, so an ordinary
 * question that happens to start with "ask" goes on as it was.
 */
internal sealed interface VoiceAddress {
    /** To the bot [profile], asking [rest] (empty: open its chat and listen). */
    data class Bot(val profile: String, val rest: String) : VoiceAddress

    /** Open the chat whose title is like [query]. */
    data class Chat(val query: String) : VoiceAddress
}

/** A bot as voice can name it: its profile and the label it shows. */
internal data class VoiceAddressee(val profile: String, val label: String)

/** Whether [said] starts the way an addressed question does, before the gateway is asked who its bots are. */
internal fun looksAddressed(said: String): Boolean {
    val text = said.trim()
    return BOT_VERB.containsMatchIn(text) || CHAT_VERB.containsMatchIn(text) || ZH_BOT_VERB.containsMatchIn(text) || ZH_CHAT_VERB.containsMatchIn(text)
}

/** Who or what [said] addresses among [bots], or null when it addresses nobody: ask it as it is. */
internal fun parseVoiceAddress(said: String, bots: List<VoiceAddressee>): VoiceAddress? {
    val text = said.trim()
    BOT_VERB.find(text)?.let { verb ->
        return named(text.substring(verb.range.last + 1), bots)?.let { (bot, rest) -> VoiceAddress.Bot(bot.profile, cleanRest(rest)) }
    }
    ZH_BOT_VERB.find(text)?.let { verb ->
        return named(text.substring(verb.range.last + 1), bots)?.let { (bot, rest) -> VoiceAddress.Bot(bot.profile, cleanRest(rest)) }
    }
    val chat = CHAT_VERB.find(text) ?: ZH_CHAT_VERB.find(text) ?: return null
    val target = text.substring(chat.range.last + 1).trim()
        .removeSurroundingPunctuation()
        .replace(LEADING_ARTICLE, "")
        .replace(TRAILING_CHAT, "")
        .trim()
    if (target.isEmpty()) return null
    // "Switch to Codex": the bot's chat, a new one as that bot.
    named(target, bots)?.takeIf { (_, rest) -> rest.isBlank() }?.let { (bot, _) -> return VoiceAddress.Bot(bot.profile, "") }
    return VoiceAddress.Chat(target)
}

/** The bot [text] starts with (the longest name or label that fits), and what follows it. */
private fun named(text: String, bots: List<VoiceAddressee>): Pair<VoiceAddressee, String>? {
    val start = text.trimStart()
    return bots.flatMap { bot -> listOf(bot.label, bot.profile).filter { it.isNotBlank() }.map { bot to it } }
        .sortedByDescending { (_, name) -> name.length }
        .firstNotNullOfOrNull { (bot, name) -> startsWithName(start, name)?.let { rest -> bot to rest } }
}

/**
 * What follows [name] at the start of [text], or null when it doesn't start with it. Case and the separators a
 * recognizer writes between words ("Code x" for "Codex", "-" or "_" in a profile name) don't matter; a Latin name must
 * end at a word's end, so "Codexes" isn't "Codex".
 */
private fun startsWithName(text: String, name: String): String? {
    val wanted = name.lowercase().filter { it.isLetterOrDigit() }
    if (wanted.isEmpty()) return null
    var matched = 0
    var i = 0
    while (i < text.length && matched < wanted.length) {
        val c = text[i].lowercaseChar()
        when {
            c == wanted[matched] -> matched++
            c.isWhitespace() || c == '-' || c == '_' || c == '.' -> if (matched == 0) return null
            else -> return null
        }
        i++
    }
    if (matched < wanted.length) return null
    val rest = text.substring(i)
    val last = wanted.last()
    // "Codexes": a Latin name followed straight on by more letters is another word.
    if (last.isAsciiLetterOrDigit() && rest.firstOrNull()?.isAsciiLetterOrDigit() == true) return null
    return rest
}

private fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

/** The question once the bot's name is off: punctuation and a joining "to" ("tell Codex to …") or "一下" go. */
private fun cleanRest(rest: String): String = rest.trim()
    .trimStart(*PUNCTUATION)
    .trim()
    .replace(JOINING, "")
    .trimStart(*PUNCTUATION)
    .trim()

private fun String.removeSurroundingPunctuation() = trim(*PUNCTUATION)

private val PUNCTUATION = charArrayOf(',', '.', ':', ';', '!', '?', '，', '。', '：', '；', '！', '？', '、', '"', '“', '”', '\'')

/** "Ask", "tell", "have", after an optional "hey"/"ok"/"please". */
private val BOT_VERB = Regex("""^(?:(?:hey|ok|okay|please)[,\s]+)?(?:ask|tell|have)\s+""", RegexOption.IGNORE_CASE)

/** "Switch to", "go to", "open", "show me". */
private val CHAT_VERB = Regex("""^(?:(?:hey|ok|okay|please)[,\s]+)?(?:switch\s+to|go\s+to|open(?:\s+up)?|show\s+me)\s+""", RegexOption.IGNORE_CASE)

/** 问(问), 让, 叫, 请, 告诉. */
private val ZH_BOT_VERB = Regex("""^(?:请)?(?:问问|问|让|叫|告诉)\s*""")

/** 切换到, 打开, 转到. */
private val ZH_CHAT_VERB = Regex("""^(?:请)?(?:切换到|打开|转到)\s*""")

private val LEADING_ARTICLE = Regex("""^(?:my|the|our)\s+|^我的""", RegexOption.IGNORE_CASE)
private val TRAILING_CHAT = Regex("""\s+(?:chat|conversation|thread)$|(?:的)?(?:对话|聊天)$""", RegexOption.IGNORE_CASE)
private val JOINING = Regex("""^to\s+|^一下""", RegexOption.IGNORE_CASE)

/**
 * Whether a chat titled [title] is the one [query] names: one holds the other, case, spaces and punctuation aside. A
 * search hit that only matched words inside the chat isn't enough to open it in place of asking.
 */
internal fun chatTitleNamed(title: String, query: String): Boolean {
    val t = title.lowercase().filter { it.isLetterOrDigit() }
    val q = query.lowercase().filter { it.isLetterOrDigit() }
    return t.isNotEmpty() && q.isNotEmpty() && (t.contains(q) || q.contains(t))
}
