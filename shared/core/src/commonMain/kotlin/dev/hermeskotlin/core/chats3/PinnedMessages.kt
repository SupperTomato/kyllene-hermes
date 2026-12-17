package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * A message pinned in its chat. [messageKey] finds it again (`row-<id>` for a stored row); a reply pinned while it was
 * live has a key the next load renames, so [opening] (its first words) finds it then.
 */
@Serializable
data class PinnedMessage(val messageKey: String, val opening: String, val role: String, val pinnedAt: Long)

/** The pins of every chat, on this device: by chat ([chatPinKey]), oldest pin first. */
class PinnedMessagesStore(private val store: KeyValueStore, private val now: () -> Long) {
    private val mutex = Mutex()
    private var loaded = false
    private val _pins = MutableStateFlow<Map<String, List<PinnedMessage>>>(emptyMap())

    val pins: StateFlow<Map<String, List<PinnedMessage>>> = _pins.asStateFlow()

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** Pins [message] in [chat], or unpins it when it is pinned. */
    suspend fun toggle(chat: String, message: ChatMessage) = mutex.withLock {
        val all = stored()
        val list = all[chat].orEmpty()
        val text = pinnableText(message) ?: return@withLock
        val existing = resolvePins(list, listOf(message)).firstOrNull { it.second != null }?.first
        val next = if (existing != null) list - existing
        else (list + PinnedMessage(message.key, pinOpening(text), roleOf(message), now())).takeLast(MAX_PINS)
        write(if (next.isEmpty()) all - chat else all + (chat to next))
    }

    suspend fun unpin(chat: String, pin: PinnedMessage) = mutex.withLock {
        val all = stored()
        val next = all[chat].orEmpty() - pin
        write(if (next.isEmpty()) all - chat else all + (chat to next))
    }

    /** Drops the pins of [chat] (it was deleted). */
    suspend fun forget(chat: String) = mutex.withLock {
        val all = stored()
        if (chat in all) write(all - chat)
    }

    private suspend fun write(all: Map<String, List<PinnedMessage>>) {
        if (all.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, all))
        _pins.value = all
    }

    private suspend fun stored(): Map<String, List<PinnedMessage>> {
        if (loaded) return _pins.value
        val all = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _pins.value = all
        return all
    }

    companion object {
        /** A chat keeps this many pins; pinning more lets the oldest go. */
        const val MAX_PINS = 20
        private const val KEY = "chats3.pinned_messages.v1"
        private val SERIALIZER = MapSerializer(String.serializer(), ListSerializer(PinnedMessage.serializer()))
    }
}

/** Which chat a pin belongs to: the gateway's address, the profile (empty for the launch one) and the stored id. */
fun chatPinKey(gateway: String, profile: String?, sessionId: String): String = "$gateway|${profile.orEmpty()}|$sessionId"

/** The text a message can be pinned (or saved) by: a prompt's or a finished reply's; null for anything else. */
fun pinnableText(message: ChatMessage): String? = when (message) {
    is ChatMessage.User -> message.text.takeIf { it.isNotBlank() && !message.hidden }
    is ChatMessage.Assistant -> message.text.takeIf { it.isNotBlank() && !message.streaming }
    else -> null
}

private fun roleOf(message: ChatMessage): String = if (message is ChatMessage.User) "user" else "assistant"

/** A pin's opening: the first [PIN_OPENING] characters, spaces folded. */
fun pinOpening(text: String): String = text.replace(Regex("\\s+"), " ").trim().take(PIN_OPENING)

private const val PIN_OPENING = 80

/**
 * Each pin with the index of its message in [messages]: by key, else the first message of the same role that opens
 * the same way; null where the message isn't loaded (an older page, or gone).
 */
fun resolvePins(pins: List<PinnedMessage>, messages: List<ChatMessage>): List<Pair<PinnedMessage, Int?>> {
    val byKey = messages.withIndex().associateBy({ it.value.key }, { it.index })
    return pins.map { pin ->
        val index = byKey[pin.messageKey] ?: messages.indexOfFirst { m ->
            roleOf(m) == pin.role && pinnableText(m)?.let(::pinOpening) == pin.opening
        }.takeIf { it >= 0 }
        pin to index
    }
}
