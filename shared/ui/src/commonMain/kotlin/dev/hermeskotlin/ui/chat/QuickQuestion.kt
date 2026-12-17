package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.Playground
import dev.hermeskotlin.core.magpie.PlaygroundChatReply
import dev.hermeskotlin.core.magpie.PlaygroundReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.slash.SlashCommand
import org.koin.mp.KoinPlatform

/** `/quick` and `/q`: a one-off question a fast model answers directly, without the agent, its memory or tools. */
internal val QUICK_COMMANDS = setOf("quick", "q")

/** One quick question and its answer, kept on this device for `/quick continue`. */
internal data class QuickExchange(val question: String, val answer: String, val model: String)

/** The quick questions asked since the app started, newest last. */
internal object QuickHistory {
    private val exchanges = ArrayDeque<QuickExchange>()

    fun add(exchange: QuickExchange) {
        exchanges.addLast(exchange)
        while (exchanges.size > QUICK_HISTORY_KEPT) exchanges.removeFirst()
    }

    fun last(): QuickExchange? = exchanges.lastOrNull()
}

private const val QUICK_HISTORY_KEPT = 20
private const val QUICK_SYSTEM = "Answer briefly and directly. You have no tools or memory; say so if the question needs them."
private const val QUICK_MAX_TOKENS = 1000

/** What `/quick <arg>` asks for. */
internal sealed interface QuickRequest {
    data class Ask(val question: String) : QuickRequest
    data class UseModel(val model: String) : QuickRequest
    data object Continue : QuickRequest
    data object Help : QuickRequest
}

internal fun quickRequest(arg: String): QuickRequest {
    val text = arg.trim()
    return when {
        text.isEmpty() -> QuickRequest.Help
        text.equals("continue", ignoreCase = true) -> QuickRequest.Continue
        text.startsWith("model ", ignoreCase = true) -> QuickRequest.UseModel(text.substringAfter(' ').trim())
        else -> QuickRequest.Ask(text)
    }
}

/** The prompt that hands a quick question and its answer to the agent. */
internal fun quickHandOff(exchange: QuickExchange): String =
    "I asked a quick model (${exchange.model}) without you: \"${exchange.question}\"\n\nIt answered:\n${exchange.answer}\n\n" +
        "Please check that answer and carry on from it."

/**
 * Runs `/quick` in [chat]: the question goes to the Magpie plugin's `playground/chat` on the quick model (Settings'
 * pick, else Hermes's own), and the answer shows as a card on this device; `/quick continue` sends the last one to
 * the agent as a normal prompt. Without the Magpie plugin it says so.
 */
internal suspend fun runQuickQuestion(chat: ChatSession, command: SlashCommand) {
    val label = "/${command.name} ${command.arg}".trimEnd()
    val koin = KoinPlatform.getKoinOrNull()
    val settings = koin?.getOrNull<SettingsStore>()
    when (val request = quickRequest(command.arg)) {
        QuickRequest.Help -> chat.showCommandOutput(label, QUICK_HELP)
        is QuickRequest.UseModel -> {
            settings?.update { it.copy(modelsUsage = it.modelsUsage.copy(quickModel = request.model.ifBlank { null })) }
            chat.showCommandOutput(label, "Quick questions now go to ${request.model}.")
        }
        QuickRequest.Continue -> {
            val last = QuickHistory.last() ?: return chat.showCommandOutput(label, "No quick question to continue yet.", failed = true)
            chat.send(quickHandOff(last))
        }
        is QuickRequest.Ask -> {
            val magpie = koin?.getOrNull<MagpieApi>() ?: return chat.showCommandOutput(label, NO_MAGPIE, failed = true)
            val listed = (magpie.get(chat.gateway, Playground.ROUTE, profile = chat.profile) as? ApiResult.Success)?.value
                ?.let { runCatching { it.decodeMagpie<PlaygroundReply>() }.getOrNull() }
                ?: return chat.showCommandOutput(label, NO_MAGPIE, failed = true)
            val model = settings?.settings?.value?.modelsUsage?.quickModel?.takeIf { it.isNotBlank() }
                ?: listed.hermesModel.takeIf { it.isNotBlank() } ?: listed.chat.firstOrNull()?.id
                ?: return chat.showCommandOutput(label, NO_MAGPIE, failed = true)
            val body = Playground.chatBody(listOf(model), request.question, QUICK_SYSTEM, QUICK_MAX_TOKENS)
            when (val reply = magpie.post(chat.gateway, Playground.CHAT_ROUTE, body, chat.profile)) {
                is ApiResult.Success -> {
                    val result = runCatching { reply.value.decodeMagpie<PlaygroundChatReply>() }.getOrNull()?.results?.firstOrNull()
                    if (result == null || !result.answered) {
                        chat.showCommandOutput(label, result?.error?.ifBlank { null } ?: "No answer came back.", failed = true)
                    } else {
                        val by = result.served.ifBlank { result.model.ifBlank { model } }
                        QuickHistory.add(QuickExchange(request.question, result.text, by))
                        chat.showCommandOutput(label, "${result.text}\n\n— $by · /quick continue hands this to Hermes")
                    }
                }
                else -> chat.showCommandOutput(label, reply.errorMessage ?: "The quick question didn't go.", failed = true)
            }
        }
    }
}

private const val NO_MAGPIE = "Quick questions go through the Magpie page plugin, which this gateway doesn't have."
private const val QUICK_HELP = "/quick <question> asks a fast model directly, without the agent, its memory or tools.\n" +
    "/quick continue hands the last answer to Hermes. /quick model <id> picks the model."
