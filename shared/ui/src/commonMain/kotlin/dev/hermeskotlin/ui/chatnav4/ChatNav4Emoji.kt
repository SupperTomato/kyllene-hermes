package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chatnav4.ChatEmojiAsk
import dev.hermeskotlin.core.chatnav4.ChatEmojiStore
import dev.hermeskotlin.core.chatnav4.GatewayChatEmojiAsk
import dev.hermeskotlin.core.chatnav4.chatEmojiQualifies
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import org.koin.mp.KoinPlatform

/*
 * The chat emoji's two ends in the app (chatnav4, R4-2-15): asking for it once a chat has its first real exchange,
 * and drawing it in the chat's place in the list, on a circle of a colour that stays the chat's own.
 */

private fun emojiStoreOrNull(): ChatEmojiStore? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ChatEmojiStore>() }.getOrNull()

private fun connectionOrNull(): GatewayConnection? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull()

/** The colours a chat's emoji circle can take, one per chat by its id, so it keeps its colour. */
private val EMOJI_TINTS = listOf(tintPeriwinkle, tintLilac, tintMint, tintRose, tintAmber, tintSky, tintSilver)

/** Which of [EMOJI_TINTS] the chat [chatId] gets: the same on every device and every run. */
internal fun chatEmojiTintIndex(chatId: String): Int {
    // A fixed string hash (not hashCode's platform one), folded to the tints.
    var h = 0
    for (c in chatId) h = (h * 31 + c.code) and 0x7FFFFFFF
    return h % EMOJI_TINTS.size
}

/**
 * The prompt and reply of [messages]' first real exchange: the first prompt that is more than a greeting or a slash
 * command, and the finished reply after it. Null until there is one.
 */
internal fun firstRealExchange(messages: List<ChatMessage>): Pair<String, String>? {
    for ((i, m) in messages.withIndex()) {
        if (m !is ChatMessage.User || m.hidden || !chatEmojiQualifies(m.text)) continue
        val reply = messages.drop(i + 1).takeWhile { it !is ChatMessage.User }
            .filterIsInstance<ChatMessage.Assistant>()
            .firstOrNull { !it.streaming && it.text.isNotBlank() } ?: return null
        return m.text to reply.text
    }
    return null
}

/**
 * Draws [chatId]'s emoji on its circle at [size] when the chat emoji is on and one was picked; returns whether it did,
 * so the caller draws its usual face otherwise.
 */
@Composable
fun ChatEmojiFace(chatId: String, size: Dp): Boolean {
    if (!LocalAppSettings.current.chatNav4.chatEmoji) return false
    val store = remember { emojiStoreOrNull() } ?: return false
    LaunchedEffect(store) { store.load() }
    val all by store.emoji.collectAsState()
    val emoji = all[chatId] ?: return false
    ChatEmojiCircle(chatId, emoji, size)
    return true
}

/** [emoji] on [chatId]'s own circle at [size]. */
@Composable
internal fun ChatEmojiCircle(chatId: String, emoji: String, size: Dp) {
    val night = Theme[colors][background].luminance() < 0.5f
    val (fill, _) = tintedIconColors(Theme[colors][EMOJI_TINTS[chatEmojiTintIndex(chatId)]], night, Theme[colors][text], Theme[colors][surface2])
    Box(Modifier.size(size).background(fill, CircleShape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Text(emoji, style = Theme[typography][body].copy(fontSize = (size.value * 0.46f).sp, lineHeight = (size.value * 0.56f).sp), singleLine = true)
    }
}

/**
 * Asks for the open chat's emoji once its first real exchange is there, while the chat emoji is on: one call per chat,
 * claimed before it goes, so it is never repeated, not even after a failure.
 */
@Composable
internal fun ChatEmojiAsker(host: ChatNav4Host, messages: List<ChatMessage>, ask: ChatEmojiAsk? = null) {
    if (!host.settings.chatEmoji) return
    val chatId = host.openId ?: return
    val exchange = remember(messages) { runCatching { firstRealExchange(messages) }.getOrNull() } ?: return
    val store = remember { emojiStoreOrNull() } ?: return
    LaunchedEffect(chatId, exchange.first) {
        val picker = ask ?: run {
            val connected = connectionOrNull()?.state?.value as? ConnectionState.Connected ?: return@LaunchedEffect
            GatewayChatEmojiAsk(connected.client, host.profile)
        }
        if (!store.claim(chatId)) return@LaunchedEffect
        // A gateway without llm.oneshot, or a model that fails, leaves the chat with its usual face.
        val emoji = runCatching { picker.pick(exchange.first, exchange.second) }.getOrNull() ?: return@LaunchedEffect
        store.set(chatId, emoji)
    }
}
