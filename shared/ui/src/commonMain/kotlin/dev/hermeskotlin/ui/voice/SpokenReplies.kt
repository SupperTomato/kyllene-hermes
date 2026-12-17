package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.voice.DictationCommand
import dev.hermeskotlin.core.voice.dictationCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Typed messages sent anywhere in the app (the composer, a picked prompt, an edit, Explain, the assistant panel, a
 * notification's reply), so the voice doesn't talk over someone who switched to typing: automatic speech stops, and a
 * voice chat ends where Settings › Voice says so. Told on the main thread.
 */
object TypedInputs {
    private val listeners = MutableStateFlow(emptyList<(GatewayUrl?) -> Unit>())

    /** [onTyped] hears of each typed message, by its gateway (null: not known); the returned action stops it. */
    fun listen(onTyped: (GatewayUrl?) -> Unit): () -> Unit {
        listeners.update { it + onTyped }
        return { listeners.update { all -> all.filterNot { it === onTyped } } }
    }

    /** A message was typed and sent to [gateway]. */
    fun sent(gateway: GatewayUrl?) {
        listeners.value.forEach { runCatching { it(gateway) } }
    }
}

/**
 * A chat's replies to dictated messages, read aloud once they're finished (Settings › Voice › Read replies to
 * dictated messages): a lighter hands-free mode between dictation and a voice chat. A message counts as dictated when
 * the words the last dictation put in the composer go with it; a typed one, here or anywhere else in the app, stops
 * what's waiting to be read and what's being read.
 */
class SpokenReplies(
    private val voice: VoiceController,
    private val scope: CoroutineScope,
    private val listening: VoiceListening = VoiceListening.fromApp(),
) {
    /** What the last dictation wrote into the composer; null once it's gone with a message, or none was. */
    private var dictated: String? = null
    private var waiting: Job? = null

    init {
        val stop = TypedInputs.listen { waiting?.cancel() }
        scope.coroutineContext[Job]?.invokeOnCompletion { stop() }
    }

    /** Dictation wrote [text] into the composer. */
    fun dictated(text: String) {
        dictated = text.trim().takeIf { it.isNotEmpty() }
    }

    /**
     * A message is going from the composer, [text] as it's sent, in [session]. A dictated one's reply is read once it's
     * done, where that's on; a typed one quiets the voice, here and across the app ([TypedInputs]).
     */
    fun sending(session: ChatSession, text: String, gateway: GatewayUrl, profile: String?) {
        val spoken = dictated?.let { it in text } == true
        dictated = null
        waiting?.cancel()
        if (!spoken) {
            TypedInputs.sent(gateway)
            return
        }
        if (!listening.prefs.listenReadSpokenReplies) return
        val from = session.state.value.messages.size
        waiting = scope.launch {
            // The turn starts once the gateway takes it, and is read once it's over.
            withTimeoutOrNull(TURN_START_MS) { session.state.first { it.running } } ?: return@launch
            session.state.first { !it.running }
            val reply = session.state.value.messages.drop(from).lastOrNull { it is ChatMessage.Assistant && it.text.isNotBlank() }
                as? ChatMessage.Assistant ?: return@launch
            voice.readAloud(reply.key, reply.text, gateway, profile, automatic = true)
        }
    }

    private companion object {
        const val TURN_START_MS = 15_000L
    }
}

/**
 * What saying [text] alone while dictating does where voice commands are on (Settings › Voice): the command, or null
 * for words to be written down as they are.
 */
fun VoiceListening.commandIn(text: String): DictationCommand? = if (prefs.listenDictationCommands) dictationCommand(text) else null
