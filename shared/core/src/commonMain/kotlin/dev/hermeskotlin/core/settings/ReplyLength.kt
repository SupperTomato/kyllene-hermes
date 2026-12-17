package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Marks the reply-length line in a chat's starting instruction, so the chat knows it was told. */
const val REPLY_LENGTH_TAG = "[Reply length]"

/** The line a new chat is told for [length]; null for [ReplyLength.Default]. */
fun replyLengthDirective(length: ReplyLength): String? = when (length) {
    ReplyLength.Default -> null
    ReplyLength.Concise -> "$REPLY_LENGTH_TAG Keep replies short: answer in a few sentences unless asked for more."
    ReplyLength.Balanced -> "$REPLY_LENGTH_TAG Keep replies to a moderate length: complete, without padding."
    ReplyLength.Detailed -> "$REPLY_LENGTH_TAG Give thorough, detailed replies with explanations and examples."
}

/** Every this many new chats, a model still being measured gets one without the directive. */
internal const val REPLY_LENGTH_PROBE_EVERY = 3

/** Probe replies needed before a model's verdict. */
internal const val REPLY_LENGTH_PROBES_NEEDED = 3

/** A model whose probe replies average fewer output tokens than this is brief already. */
internal const val REPLY_LENGTH_VERBOSE_TOKENS = 350L

/**
 * The reply-length line for the next new chat, and the settings with the new chat counted. With
 * [ModelsUsageSettings.replyLengthAutoOff] a concise directive is left out for a model measured brief (it would cost
 * input tokens for nothing), and, while the model new chats run on is still being measured, every
 * [REPLY_LENGTH_PROBE_EVERY]th chat goes without it, so its natural length can be read.
 */
fun ModelsUsageSettings.newChatReplyLength(): Pair<String?, ModelsUsageSettings> {
    val directive = replyLengthDirective(replyLength) ?: return null to this
    if (replyLength != ReplyLength.Concise || !replyLengthAutoOff) return directive to this
    val meter = replyLengthMeter
    val verdict = meter.lastModel?.let { meter.models[it]?.brief }
    if (verdict == true) return null to this
    if (verdict == false) return directive to this
    val count = meter.newChats + 1
    val counted = copy(replyLengthMeter = meter.copy(newChats = count))
    return (if (count % REPLY_LENGTH_PROBE_EVERY == 0) null else directive) to counted
}

/**
 * The meter after a reply [model] wrote with [outputTokens]; [probe] when its chat was told no reply length, so the
 * reply shows the model's own length. Only probes count toward a verdict, which is final once made.
 */
fun ReplyLengthMeterState.observe(model: String, outputTokens: Long, probe: Boolean): ReplyLengthMeterState {
    val seen = copy(lastModel = model)
    if (!probe || outputTokens <= 0) return seen
    val stat = models[model] ?: ReplyLengthModelStat()
    if (stat.brief != null) return seen
    val probes = stat.probes + 1
    val tokens = stat.outputTokens + outputTokens
    val brief = if (probes >= REPLY_LENGTH_PROBES_NEEDED) tokens / probes < REPLY_LENGTH_VERBOSE_TOKENS else null
    return seen.copy(models = models + (model to ReplyLengthModelStat(probes, tokens, brief)))
}

/** [base] (the user's starting instruction) with the reply-length line for a new chat, counting the chat. */
internal fun SettingsStore.withReplyLength(base: String?): String? {
    ReplyLengthMeter.store.value = this
    val current = settings.value ?: return base
    val (line, next) = current.modelsUsage.newChatReplyLength()
    if (next != current.modelsUsage) update { it.copy(modelsUsage = it.modelsUsage.copy(replyLengthMeter = next.replyLengthMeter)) }
    return listOfNotNull(base, line).joinToString("\n\n").takeIf { it.isNotEmpty() }
}

/**
 * Feeds the reply-length meter from chats' finished turns. Bound to the settings the first time a new chat reads its
 * starting instruction, which comes before any turn of a chat this device started.
 */
object ReplyLengthMeter {
    internal val store = MutableStateFlow<SettingsStore?>(null)

    /**
     * A turn of a chat started here ended in [state]; [toldLength] whether that chat's starting instruction said a
     * reply length. Its last reply's model and output tokens are noted.
     */
    fun turnEnded(state: ChatState, toldLength: Boolean) {
        val settings = store.value ?: return
        val reply = state.messages.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant ?: return
        val model = reply.answeredBy ?: return
        val output = reply.usage?.output ?: return
        settings.update { s ->
            s.copy(modelsUsage = s.modelsUsage.copy(replyLengthMeter = s.modelsUsage.replyLengthMeter.observe(model, output, probe = !toldLength)))
        }
    }

    /** Unbinds, for tests. */
    internal fun reset() = store.update { null }
}
