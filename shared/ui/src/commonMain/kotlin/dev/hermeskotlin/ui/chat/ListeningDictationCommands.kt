package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.voice.DictationCommand
import dev.hermeskotlin.ui.voice.VoiceListening
import dev.hermeskotlin.ui.voice.commandIn

/**
 * Does what [text], the words a dictation wrote down, says when it's only a voice command and those are on (Settings ›
 * Voice): true when it was one, so nothing is written. [restore] first puts the composer back as it was before the
 * dictation, without the words shown while they were said.
 */
internal fun ChatViewModel.runDictationCommand(
    text: String,
    listening: VoiceListening = VoiceListening.fromApp(),
    restore: () -> Unit,
): Boolean {
    val command = listening.commandIn(text) ?: return false
    restore()
    when (command) {
        DictationCommand.Send -> send(null)
        DictationCommand.Clear -> composer.clearText()
        // As `/new` typed in the composer: a bot's chat starts its context afresh, a thread keeps its place.
        DictationCommand.NewChat -> {
            composer.setTextAndPlaceCursorAtEnd("/new")
            send(null)
        }
        DictationCommand.ReadAgain -> {
            val reply = state.value.messages.lastOrNull { it is ChatMessage.Assistant && it.text.isNotBlank() } as? ChatMessage.Assistant
            if (reply != null) readAloud(reply.key, reply.text)
        }
        DictationCommand.Stop -> stopReading()
    }
    return true
}
