package dev.hermeskotlin.core.voice

/** What saying only a command while dictating does, instead of writing it down (Settings › Voice). */
enum class DictationCommand {
    /** Sends the message in the composer. */
    Send,

    /** Empties the composer. */
    Clear,

    /** Starts a new chat, as `/new` does. */
    NewChat,

    /** Reads the last reply aloud again. */
    ReadAgain,

    /** Stops the reply being read aloud; nothing is written. */
    Stop,
}

/**
 * The command [transcript] is when it says nothing else ("Send.", "okay, clear it", "发送"), in any of the app's
 * languages; null for anything else, which is written down as it is. A whole utterance only, as the voice chat's
 * "stop" is: "send the report to Anna" is a message.
 */
fun dictationCommand(transcript: String): DictationCommand? {
    var text = transcript.lowercase().replace(COMMAND_PUNCTUATION, " ").replace(COMMAND_SPACES, " ").trim()
    COMMAND_PREFIXES.firstOrNull { text.startsWith("$it ") }?.let { text = text.removePrefix(it).trim() }
    COMMAND_SUFFIXES.firstOrNull { text.endsWith(" $it") }?.let { text = text.removeSuffix(it).trim() }
    if (text.isEmpty()) return null
    // Chinese is said without spaces: the whole of it, as it is.
    val bare = text.replace(" ", "")
    return COMMANDS.entries.firstOrNull { (_, phrases) -> text in phrases || bare in phrases }?.key
}

private val COMMAND_PUNCTUATION = Regex("""[\p{P}\p{S}]+""")
private val COMMAND_SPACES = Regex("""\s+""")
private val COMMAND_PREFIXES = listOf("hey hermes", "hermes", "okay", "ok", "please", "now")
private val COMMAND_SUFFIXES = listOf("please", "it", "now", "that", "this")

private val COMMANDS: Map<DictationCommand, Set<String>> = mapOf(
    DictationCommand.Send to setOf(
        "send", "send message", "send the message", "send it",
        "发送", "发送消息", "发出去", "发吧", "发送吧",
        "senden", "abschicken", "nachricht senden",
        "enviar", "envía", "envia", "enviar mensaje", "enviar mensagem", "manda",
        "envoyer", "envoie", "envoyer le message",
        "küldés", "küldd", "küldd el",
    ),
    DictationCommand.Clear to setOf(
        "clear", "clear all", "clear the message", "delete all", "erase",
        "清除", "清空", "全部删除", "删掉",
        "löschen", "alles löschen", "leeren",
        "borrar", "borrar todo", "limpar", "apagar tudo",
        "effacer", "tout effacer",
        "törlés", "töröld", "mindet töröld",
    ),
    DictationCommand.NewChat to setOf(
        "new chat", "new conversation", "start a new chat", "start a new conversation",
        "新对话", "新聊天", "新建对话", "开始新对话",
        "neuer chat", "neues gespräch",
        "nuevo chat", "nueva conversación", "novo chat", "nova conversa",
        "nouvelle discussion", "nouvelle conversation",
        "új csevegés", "új beszélgetés",
    ),
    DictationCommand.ReadAgain to setOf(
        "read again", "read it again", "read that again", "repeat", "say it again", "read the last reply",
        "再读一遍", "重读", "再说一遍", "重复",
        "nochmal vorlesen", "noch einmal vorlesen", "wiederholen",
        "leer otra vez", "repetir", "ler de novo", "ler novamente",
        "relire", "répète", "répéter",
        "olvasd újra", "ismételd",
    ),
    DictationCommand.Stop to setOf(
        "stop", "stop reading", "be quiet", "quiet", "cancel",
        "停止", "停", "别读了", "安静", "取消",
        "stopp", "halt", "abbrechen",
        "para", "parar", "detente", "cancelar",
        "arrête", "arrêter", "annuler",
        "állj", "elég", "mégse",
    ),
)
