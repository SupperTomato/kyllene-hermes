package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import io.ktor.util.date.getTimeMillis
import kotlinx.serialization.json.JsonObject

/** A spoken command about the approvals and questions waiting (English only, matched as a whole utterance). */
sealed interface Approvals3VoiceCommand {
    /** "List questions", "what's waiting", "any approvals?". */
    data object List : Approvals3VoiceCommand

    /** "Read question 2", "read approval one", "read it" ([n] null: the only or first one). */
    data class Read(val n: Int?) : Approvals3VoiceCommand

    /** "Approve 1", "allow two": allow once, never more. */
    data class Approve(val n: Int?) : Approvals3VoiceCommand

    /** "Deny 1", "reject it". */
    data class Deny(val n: Int?) : Approvals3VoiceCommand

    /** "Answer 2 option 1", "answer option three", "option 2". */
    data class Answer(val n: Int?, val option: Int) : Approvals3VoiceCommand

    /** "Yes", "confirm": only heard while an answer waits to be confirmed. */
    data object Yes : Approvals3VoiceCommand

    /** "No", "cancel": only heard while an answer waits to be confirmed. */
    data object No : Approvals3VoiceCommand
}

/** What [raw] says, or null for anything else (then the words go to Hermes as usual). */
fun parseApprovals3Voice(raw: String): Approvals3VoiceCommand? {
    var t = raw.lowercase().replace(PUNCTUATION, " ").replace(SPACES, " ").trim()
    PREFIXES.firstOrNull { t.startsWith("$it ") }?.let { t = t.removePrefix(it).trim() }
    SUFFIXES.firstOrNull { t.endsWith(" $it") }?.let { t = t.removeSuffix(it).trim() }
    if (t.isEmpty() || t.length > 60) return null
    if (t in YES) return Approvals3VoiceCommand.Yes
    if (t in NO) return Approvals3VoiceCommand.No
    if (t in LIST) return Approvals3VoiceCommand.List
    val words = t.split(' ')
    val verb = words.first()
    // The rest without the kind of request said ("approval", "question", "number", "the"): what's left is the number.
    val rest = words.drop(1).filter { it !in NOISE }
    return when (verb) {
        "read" -> if (rest.isEmpty() || rest == listOf("it")) Approvals3VoiceCommand.Read(null) else rest.singleOrNull()?.let(::number)?.let { Approvals3VoiceCommand.Read(it) }
        "approve", "allow" -> target(rest)?.let { Approvals3VoiceCommand.Approve(it.value) }
        "deny", "reject", "refuse" -> target(rest)?.let { Approvals3VoiceCommand.Deny(it.value) }
        "answer", "option", "choose", "pick" -> answer(verb, rest)
        else -> null
    }
}

/** Wraps a nullable number so "approve it" (null) differs from "approve banana" (not a command). */
private class Target(val value: Int?)

private fun target(rest: List<String>): Target? = when {
    rest.isEmpty() || rest == listOf("it") || rest == listOf("that") -> Target(null)
    rest.size == 1 -> number(rest.single())?.let { Target(it) }
    else -> null
}

private fun answer(verb: String, rest: List<String>): Approvals3VoiceCommand? {
    if (verb == "option" || verb == "choose" || verb == "pick") {
        val option = rest.singleOrNull()?.let(::number) ?: return null
        return Approvals3VoiceCommand.Answer(null, option)
    }
    // "answer 2 option 1", "answer option 1", "answer 2 with 1", "answer 2 1".
    val numbers = rest.filter { it != "option" && it != "with" }.map { number(it) ?: return null }
    return when (numbers.size) {
        1 -> Approvals3VoiceCommand.Answer(null, numbers[0])
        2 -> Approvals3VoiceCommand.Answer(numbers[0], numbers[1])
        else -> null
    }
}

private fun number(word: String): Int? = word.toIntOrNull()?.takeIf { it in 1..99 } ?: NUMBERS[word]

private val PUNCTUATION = Regex("""[\p{P}\p{S}]+""")
private val SPACES = Regex("""\s+""")
private val PREFIXES = listOf("hey hermes", "hermes", "okay", "ok", "please")
private val SUFFIXES = listOf("please", "now")
private val YES = setOf("yes", "yes confirm", "confirm", "confirmed", "yes please", "yep", "yeah", "do it", "go ahead", "correct", "affirmative")
private val NO = setOf("no", "cancel", "never mind", "nevermind", "don t", "dont", "nope")
private val LIST = setOf(
    "list questions", "list the questions", "list approvals", "list the approvals", "list requests", "list waiting",
    "what s waiting", "whats waiting", "what is waiting", "what needs me", "what needs my approval", "any approvals",
    "any questions", "anything waiting", "read questions", "read approvals", "pending approvals", "waiting questions",
)
private val NOISE = setOf("question", "approval", "request", "number", "the", "item")
private val NUMBERS = mapOf(
    "one" to 1, "first" to 1, "won" to 1, "two" to 2, "second" to 2, "too" to 2, "to" to 2, "three" to 3, "third" to 3,
    "four" to 4, "fourth" to 4, "for" to 4, "five" to 5, "fifth" to 5, "six" to 6, "sixth" to 6, "seven" to 7,
    "seventh" to 7, "eight" to 8, "eighth" to 8, "nine" to 9, "ninth" to 9, "ten" to 10, "tenth" to 10,
)

/**
 * Answering the approvals and questions that wait, by voice, away from their chats: list them, have one read out with
 * numbered options, and answer an approval once (Allow once or Deny) or a single-choice question by number. Every answer
 * is read back first and goes only on a clear "yes" within [CONFIRM_MS]; the request is checked again just before it's
 * sent. "Allow for this chat", "Always allow", typed answers and questions of several parts stay on the phone's screen.
 * Replies are plain English sentences to speak, as the phone's instant commands are.
 */
class Approvals3VoiceTriage(
    private val requests: Approvals3Requests,
    private val now: () -> Long = { getTimeMillis() },
) {
    /** The order the last list was said in, so "approve 2" means what was heard as 2. */
    private var numbered: kotlin.collections.List<String> = emptyList()

    private class Pending(val requestId: String, val answer: JsonObject, val said: String, val at: Long)

    private var pending: Pending? = null

    /** What to say back to [text], or null when it isn't about waiting requests (it goes to Hermes). */
    suspend fun reply(text: String): String? {
        val command = parseApprovals3Voice(text) ?: return null
        val waiting = requests.waiting()
        when (command) {
            Approvals3VoiceCommand.Yes, Approvals3VoiceCommand.No -> {
                val asked = pending ?: return null
                pending = null
                if (command == Approvals3VoiceCommand.No) return "Cancelled. Nothing was sent."
                if (now() - asked.at > CONFIRM_MS) return "That took too long, so nothing was sent. Say it again to answer."
                // Checked again: answered elsewhere, or withdrawn, while it was read back.
                if (requests.find(asked.requestId) == null) return "That request isn't waiting any more. Nothing was sent."
                return if (requests.answer(asked.requestId, asked.answer)) "Done: ${asked.said}." else "It couldn't be sent. Try again in the app."
            }
            Approvals3VoiceCommand.List -> {
                pending = null
                if (waiting.isEmpty()) {
                    numbered = emptyList()
                    return "Nothing is waiting for you."
                }
                numbered = waiting.map { it.request.id }
                val lines = waiting.mapIndexed { i, item -> "${i + 1}: ${summary(item)}" }
                val count = if (waiting.size == 1) "One request is waiting." else "${waiting.size} requests are waiting."
                return "$count ${lines.joinToString(" ")} Say read, approve or deny with its number."
            }
            is Approvals3VoiceCommand.Read -> {
                val item = pick(command.n, waiting) ?: return missing(command.n, waiting)
                return read(item)
            }
            is Approvals3VoiceCommand.Approve, is Approvals3VoiceCommand.Deny -> {
                val n = if (command is Approvals3VoiceCommand.Approve) command.n else (command as Approvals3VoiceCommand.Deny).n
                val item = pick(n, waiting) ?: return missing(n, waiting)
                val approval = item.request as? InputRequest.Approval ?: return "That's a question, not an approval. Say answer with an option number."
                val allow = command is Approvals3VoiceCommand.Approve
                val what = approval.command.ifBlank { approval.description }.take(MAX_SPOKEN)
                val where = item.title.ifBlank { "a chat" }
                val choice = if (allow) ApprovalChoice.Once else ApprovalChoice.Deny
                val said = if (allow) "allowed once" else "denied"
                pending = Pending(approval.id, InputAnswers.approval(choice), said, now())
                return if (allow) {
                    "Allow once, in $where: $what? Say yes to confirm, or no."
                } else {
                    "Deny, in $where: $what? Say yes to confirm, or no."
                }
            }
            is Approvals3VoiceCommand.Answer -> {
                val questions = waiting.filter { it.request is InputRequest.Clarify }
                // "Option 2" with one question waiting; else the question's number is needed.
                val item = (if (command.n == null) questions.singleOrNull() else pick(command.n, waiting))
                    ?: return if (questions.isEmpty()) "No question is waiting." else "Which one? Say answer, its number, then the option."
                val clarify = item.request as? InputRequest.Clarify ?: return "That's an approval. Say approve or deny with its number."
                val question = clarify.questions.singleOrNull()
                if (question == null || question.multiSelect || question.choices.isEmpty()) {
                    return "That question needs the screen: open the chat to answer it."
                }
                val choice = question.choices.getOrNull(command.option - 1)
                    ?: return "There's no option ${command.option}. It has ${question.choices.size}."
                pending = Pending(clarify.id, InputAnswers.clarify(clarify, listOf(listOf(choice))), "answered $choice", now())
                return "Answer ${question.question.take(MAX_SPOKEN)} with: $choice? Say yes to confirm, or no."
            }
        }
    }

    private fun pick(n: Int?, waiting: kotlin.collections.List<Approvals3Waiting>): Approvals3Waiting? {
        if (n == null) return waiting.singleOrNull() ?: waiting.firstOrNull()?.takeIf { numbered.isEmpty() && waiting.size == 1 }
        val id = numbered.getOrNull(n - 1)
        if (id != null) return waiting.firstOrNull { it.request.id == id }
        return if (numbered.isEmpty()) waiting.getOrNull(n - 1) else null
    }

    private fun missing(n: Int?, waiting: kotlin.collections.List<Approvals3Waiting>): String = when {
        waiting.isEmpty() -> "Nothing is waiting for you."
        n == null -> "${waiting.size} requests are waiting. Say list questions, then use a number."
        else -> "Number $n isn't waiting any more. Say list questions to hear what is."
    }

    private fun summary(item: Approvals3Waiting): String {
        val where = item.title.ifBlank { "a chat" }
        return when (val request = item.request) {
            is InputRequest.Approval -> "an approval in $where: ${request.description.ifBlank { request.command }.take(MAX_SPOKEN)}."
            is InputRequest.Clarify -> "a question in $where: ${request.questions.firstOrNull()?.question.orEmpty().take(MAX_SPOKEN)}."
            else -> "a request in $where."
        }
    }

    private fun read(item: Approvals3Waiting): String {
        val where = item.title.ifBlank { "a chat" }
        return when (val request = item.request) {
            is InputRequest.Approval -> buildString {
                append("Approval in $where. ")
                if (request.description.isNotBlank()) append("${request.description.take(MAX_SPOKEN)}. ")
                if (request.command.isNotBlank()) append("Command: ${request.command.take(MAX_SPOKEN)}. ")
                append("Say approve or deny.")
            }
            is InputRequest.Clarify -> {
                val question = request.questions.singleOrNull()
                if (question == null || question.multiSelect || question.choices.isEmpty()) {
                    "Question in $where: ${request.questions.firstOrNull()?.question.orEmpty().take(MAX_SPOKEN)}. It needs the screen to answer."
                } else {
                    val options = question.choices.mapIndexed { i, choice -> "Option ${i + 1}: $choice." }.joinToString(" ")
                    "Question in $where: ${question.question.take(MAX_SPOKEN)}. $options Say answer with the option number."
                }
            }
            else -> "A request in $where that needs the screen."
        }
    }

    companion object {
        /** How long a read-back answer waits for its "yes". */
        const val CONFIRM_MS = 45_000L
        private const val MAX_SPOKEN = 200
    }
}
