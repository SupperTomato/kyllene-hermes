package dev.hermeskotlin.ui.chatextras4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chatextras4.ForMeTasks
import dev.hermeskotlin.core.chatextras4.forMeCandidates
import dev.hermeskotlin.core.chatextras4.forMeChatKey
import dev.hermeskotlin.ui.chat.ChatActions
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.CoroutineScope
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The open chat as the round-4 extras see it (chatextras4): which chat it is, the For me store, and the sheets the
 * chat's replies open. Provided by the chat screen ([LocalChatExtras4Chat]); null where there is none (previews).
 */
class ChatExtras4Chat internal constructor(
    val gateway: String,
    val profile: String?,
    val storedSessionId: String?,
    internal val forMe: ForMeTasks?,
    internal val scope: CoroutineScope,
    private val actions: ChatActions?,
) {
    /** The open chat's view-model side (pull here, commands), where there is one. */
    val extras: ChatExtras4? get() = actions?.chatextras4

    /** Connected to the gateway: Continue can go. */
    var connected by mutableStateOf(false)
        internal set

    /** Continue a cut-short turn: `continue` as a prompt of its own (sent only on the tap). */
    fun continueTurn() {
        if (connected) actions?.sendPrompt(CHATEXTRAS4_CONTINUE)
    }

    /** The chat's key in the For me store; null for a chat not stored yet. */
    val forMeKey: String? get() = storedSessionId?.let { forMeChatKey(gateway, profile, it) }

    /** This chat's For me list is open (from a For me card under a reply). */
    var forMeOpen by mutableStateOf(false)

    /** The reply whose lines are offered for Add to For me, while that sheet is open. */
    var addingFrom by mutableStateOf<ChatMessage.Assistant?>(null)
}

val LocalChatExtras4Chat = staticCompositionLocalOf<ChatExtras4Chat?> { null }

/** The open chat's [ChatExtras4Chat], for the chat screen to provide. */
@Composable
fun rememberChatExtras4Chat(gateway: String, profile: String?, storedSessionId: String?, actions: ChatActions?, connected: Boolean): ChatExtras4Chat {
    val scope = rememberCoroutineScope()
    val forMe = remember { forMeStore() }
    LaunchedEffect(forMe) { forMe?.load() }
    val chat = remember(gateway, profile, storedSessionId, forMe, actions) { ChatExtras4Chat(gateway, profile, storedSessionId, forMe, scope, actions) }
    chat.connected = connected
    return chat
}

/** The newest reply's Continue card, when its turn was cut short (CutShortCard.kt). */
@Composable
fun ChatExtras4CutShort(message: ChatMessage.Assistant, last: Boolean) {
    val chat = LocalChatExtras4Chat.current ?: return
    ChatExtras4CutShortCard(message, last, onContinue = chat::continueTurn.takeIf { chat.connected })
}

/** The app's For me store, where the app has one (host tests and previews don't). */
internal fun forMeStore(): ForMeTasks? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ForMeTasks>() }.getOrNull()

/** A reply's More menu rows from chatextras4: Add to For me, when the reply has lines that could be tasks. */
@Composable
internal fun chatextras4ReplyItems(message: ChatMessage, text: String): List<RowMenuItem> {
    val chat = LocalChatExtras4Chat.current ?: return emptyList()
    if (message !is ChatMessage.Assistant || message.streaming || chat.forMe == null || chat.forMeKey == null) return emptyList()
    val candidates = remember(text) { runCatching { forMeCandidates(text) }.getOrDefault(emptyList()) }
    if (candidates.isEmpty()) return emptyList()
    val label = stringResource(Res.string.cx4_forme_add_from_reply)
    return listOf(RowMenuItem(label, Lucide.ListChecks) { chat.addingFrom = message })
}
