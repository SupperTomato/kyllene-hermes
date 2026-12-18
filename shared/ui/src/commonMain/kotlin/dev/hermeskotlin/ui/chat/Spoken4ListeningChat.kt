package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Volume2
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.ui.files.LocalFilesChat
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun spoken4ListeningItems(message: ChatMessage.Assistant, text: String, speakable: Boolean): List<RowMenuItem> {
    val chat = LocalFilesChat.current?.chat ?: return emptyList()
    if (!speakable) return emptyList()
    return listOf(RowMenuItem(stringResource(Res.string.spoken4_queue_add), Lucide.Volume2) { chat.enqueueListening(message.key, text) })
}
