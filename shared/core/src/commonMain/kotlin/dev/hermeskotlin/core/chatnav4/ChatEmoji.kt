package dev.hermeskotlin.core.chatnav4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * An emoji per chat, picked by the model (chatnav4, R4-2-15): after a chat's first real exchange, one one-shot model
 * call (`llm.oneshot`, which opens no session and touches no chat) picks an emoji for its topic. Kept on this device
 * only, by chat id, so a rename keeps it; each chat is asked once, ever. After apollo's conversation emoji
 * (jeph/apollo @b94b013, MIT), written afresh without its plugin.
 */

/** The emoji picked for each chat, and the chats already asked about (whether or not an emoji came back). */
@Serializable
data class ChatEmojiBook(
    val emoji: Map<String, String> = emptyMap(),
    val asked: Set<String> = emptySet(),
)

/** [ChatEmojiBook] in the device's [KeyValueStore]. */
class ChatEmojiStore(private val store: KeyValueStore) {
    private val _emoji = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Each chat's emoji by chat id; empty until read. */
    val emoji: StateFlow<Map<String, String>> = _emoji.asStateFlow()

    private val mutex = Mutex()
    private var book: ChatEmojiBook? = null

    private suspend fun stored(): ChatEmojiBook {
        book?.let { return it }
        val read = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(ChatEmojiBook.serializer(), it) }.getOrNull() } ?: ChatEmojiBook()
        book = read
        _emoji.value = read.emoji
        return read
    }

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /**
     * Claims the one ask [chatId] gets: true the first time, false ever after, so a chat is never asked about twice,
     * even when the first ask failed.
     */
    suspend fun claim(chatId: String): Boolean = mutex.withLock {
        val now = stored()
        if (chatId in now.asked || chatId in now.emoji) return@withLock false
        save(now.copy(asked = now.asked + chatId))
        true
    }

    suspend fun set(chatId: String, emoji: String) = mutex.withLock {
        val now = stored()
        save(now.copy(emoji = now.emoji + (chatId to emoji), asked = now.asked + chatId))
    }

    /** Forgets the chats that are gone. */
    suspend fun forget(chatIds: Collection<String>) = mutex.withLock {
        val now = stored()
        save(now.copy(emoji = now.emoji - chatIds.toSet(), asked = now.asked - chatIds.toSet()))
    }

    private suspend fun save(next: ChatEmojiBook) {
        book = next
        _emoji.value = next.emoji
        store.put(KEY, HermesJson.encodeToString(ChatEmojiBook.serializer(), next))
    }

    private companion object {
        const val KEY = "chatnav4_chat_emoji.v1"
    }
}

/** Words that alone make a greeting or a nod, not a topic. */
private val SMALL_TALK = setOf(
    "hi", "hello", "hey", "yo", "hiya", "thanks", "thank", "you", "thx", "ok", "okay", "cool", "good", "morning", "evening",
    "night", "afternoon", "there", "hermes", "please", "yes", "no", "sure", "great", "nice", "test", "testing",
)

/**
 * Whether [prompt] is a real start to pick an emoji from: not empty, not a slash command, not a greeting or a nod
 * ("hi", "thanks!", "good morning Hermes").
 */
fun chatEmojiQualifies(prompt: String): Boolean {
    val text = prompt.trim()
    if (text.isEmpty() || text.startsWith("/")) return false
    val words = text.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return false
    return words.any { it !in SMALL_TALK }
}

private fun isEmojiCodePoint(cp: Int): Boolean =
    cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x1F000..0x1F2FF || cp in 0x2B00..0x2BFF || cp == 0x2190 || cp in 0x2300..0x23FF

private fun codePoints(text: String): List<Int> {
    val out = ArrayList<Int>(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            out += ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000
            i += 2
        } else {
            out += c.code
            i++
        }
    }
    return out
}

private fun StringBuilder.appendCodePoint(cp: Int) {
    if (cp < 0x10000) append(cp.toChar()) else {
        val v = cp - 0x10000
        append((0xD800 + (v shr 10)).toChar())
        append((0xDC00 + (v and 0x3FF)).toChar())
    }
}

/**
 * The first emoji in the model's [reply], with what joins onto it (a variation selector, a skin tone, a zero-width
 * joined sequence, a flag's second letter); null when there's none.
 */
fun chatEmojiFrom(reply: String): String? {
    val cps = codePoints(reply)
    val start = cps.indexOfFirst { isEmojiCodePoint(it) }
    if (start < 0) return null
    val out = StringBuilder()
    var i = start
    out.appendCodePoint(cps[i])
    // A flag is two regional letters.
    if (cps[i] in 0x1F1E6..0x1F1FF && cps.getOrNull(i + 1) in 0x1F1E6..0x1F1FF) {
        out.appendCodePoint(cps[i + 1])
        return out.toString()
    }
    i++
    while (i < cps.size) {
        val cp = cps[i]
        when {
            cp == 0xFE0F || cp in 0x1F3FB..0x1F3FF -> { out.appendCodePoint(cp); i++ }
            cp == 0x200D && i + 1 < cps.size && isEmojiCodePoint(cps[i + 1]) -> {
                out.appendCodePoint(cp)
                out.appendCodePoint(cps[i + 1])
                i += 2
            }
            else -> break
        }
    }
    return out.toString()
}

/** Asks the model for one emoji for a chat's start; null when it gave none. Throws when the gateway couldn't be asked. */
fun interface ChatEmojiAsk {
    suspend fun pick(prompt: String, reply: String): String?
}

/** [ChatEmojiAsk] through the gateway's `llm.oneshot` on [client], under [profile]. */
class GatewayChatEmojiAsk(private val client: JsonRpcClient, private val profile: String?) : ChatEmojiAsk {
    override suspend fun pick(prompt: String, reply: String): String? {
        val answer = client.request(
            "llm.oneshot",
            buildJsonObject {
                put("instructions", INSTRUCTIONS)
                put("input", "User: ${prompt.take(800)}\n\nAssistant: ${reply.take(800)}")
                put("temperature", 0.2)
                put("max_tokens", 8)
                profile?.let { put("profile", it) }
            },
            timeoutMs = 30_000,
        ) as? JsonObject
        return answer?.get("text")?.jsonPrimitive?.contentOrNull?.let(::chatEmojiFrom)
    }

    private companion object {
        const val INSTRUCTIONS = "Pick one emoji that best stands for the topic of this conversation. Reply with the emoji only."
    }
}
