package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.rooms.isDesktopPass
import dev.hermeskotlin.core.rooms.pickReply
import dev.hermeskotlin.core.rpc.RpcException
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

/** A bot in a room made on this device: a profile on one of the user's gateways. */
@Serializable
data class CrossRoomMember(val gateway: String, val gatewayLabel: String, val profile: String, val label: String) {
    /** One bot is one profile on one gateway: the same profile on two gateways is two members. */
    val key: String get() = "$gateway|$profile"
}

/** One line of a room's transcript: the user's, or a member's reply (or why it gave none). */
@Serializable
data class CrossRoomEntry(
    val id: String,
    val fromUser: Boolean,
    val memberKey: String? = null,
    val name: String,
    val gatewayLabel: String? = null,
    val text: String,
    val at: Long,
    /** The member couldn't be reached or its turn failed; [text] says why. */
    val failed: Boolean = false,
)

/**
 * A group chat made on this device whose members are bots on different gateways (chatlist4, after hermes-bots'
 * AnyChat, MIT). It lives here, not on any gateway: each message goes to each member's own chat on its own gateway
 * ([sessions] by member key) and the replies are merged into [entries].
 */
@Serializable
data class CrossRoom(
    val id: String,
    val name: String,
    val members: List<CrossRoomMember>,
    val sessions: Map<String, String> = emptyMap(),
    val entries: List<CrossRoomEntry> = emptyList(),
    val updatedAt: Long = 0,
)

/** The rooms made on this device, kept in its own store; nothing about them is sent anywhere but to their members. */
class CrossRoomStore(private val store: KeyValueStore, private val now: () -> Long) {
    private val lock = Mutex()
    private val _rooms = MutableStateFlow<List<CrossRoom>>(emptyList())
    val rooms: StateFlow<List<CrossRoom>> = _rooms.asStateFlow()
    private var loaded = false

    suspend fun load(): List<CrossRoom> = lock.withLock { read() }

    private suspend fun read(): List<CrossRoom> {
        if (!loaded) {
            _rooms.value = store.get(KEY)?.let { runCatching { JSON.decodeFromString(LIST, it) }.getOrNull() }.orEmpty()
            loaded = true
        }
        return _rooms.value
    }

    private suspend fun write(rooms: List<CrossRoom>) {
        _rooms.value = rooms.sortedByDescending { it.updatedAt }
        store.put(KEY, JSON.encodeToString(LIST, _rooms.value))
    }

    /** Makes a room of [members] (each once); null when it would have fewer than two. */
    suspend fun create(name: String, members: List<CrossRoomMember>): CrossRoom? = lock.withLock {
        val distinct = members.distinctBy { it.key }
        if (distinct.size < 2) return@withLock null
        val room = CrossRoom(newId(), name.trim().ifEmpty { distinct.joinToString(", ") { it.label } }.take(80), distinct, updatedAt = now())
        write(read() + room)
        room
    }

    suspend fun delete(id: String) = lock.withLock { write(read().filter { it.id != id }) }

    suspend fun rename(id: String, name: String) = update(id) { it.copy(name = name.trim().take(80).ifEmpty { it.name }) }

    /** Changes room [id] as [change] says; the transcript keeps its newest [MAX_ENTRIES]. */
    suspend fun update(id: String, change: (CrossRoom) -> CrossRoom): CrossRoom? = lock.withLock {
        val rooms = read()
        val old = rooms.firstOrNull { it.id == id } ?: return@withLock null
        val new = change(old).let { it.copy(entries = it.entries.takeLast(MAX_ENTRIES)) }
        write(rooms.map { if (it.id == id) new else it })
        new
    }

    fun room(id: String): CrossRoom? = _rooms.value.firstOrNull { it.id == id }

    companion object {
        const val KEY = "chatlist4.cross_rooms"
        const val MAX_ENTRIES = 300
        private val JSON = Json { ignoreUnknownKeys = true }
        private val LIST = ListSerializer(CrossRoom.serializer())
    }
}

internal fun newId(): String = (1..16).joinToString("") { Random.nextInt(16).toString(16) }

/** How a member's turn in the room went, as the screen says it. */
sealed interface CrossRoomProgress {
    data class Waiting(val memberKey: String) : CrossRoomProgress
    data class Done(val memberKey: String) : CrossRoomProgress
}

/**
 * Sends the user's message in a [CrossRoom]: to each member, and only to the members, in that member's own chat on
 * its own gateway (made on first use, then kept), all at once; each reply is added to the transcript labelled with the
 * bot and its gateway as it comes. A member whose gateway can't be reached, or whose turn fails, says so in the
 * transcript; the others go on. Each member is told the room's other lines since it last spoke, so the replies make
 * one conversation. After hermes-bots' AnyChatRepository and AnyChatMemberSend (MIT).
 */
class CrossRoomSender(
    private val links: GatewayLinkSource,
    private val store: CrossRoomStore,
    /** The saved gateway for an address: a member's gateway that is no longer saved is out of reach. */
    private val gatewayFor: suspend (String) -> SavedGateway?,
    private val now: () -> Long,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    private val pollMs: Long = POLL_MS,
) {
    suspend fun send(roomId: String, text: String, progress: (CrossRoomProgress) -> Unit = {}) {
        val body = text.trim()
        if (body.isEmpty()) return
        val room = store.update(roomId) { it.copy(entries = it.entries + CrossRoomEntry(newId(), true, name = "You", text = body, at = now()), updatedAt = now()) }
            ?: return
        coroutineScope {
            room.members.map { member ->
                async {
                    progress(CrossRoomProgress.Waiting(member.key))
                    try {
                        runMember(room, member)
                    } finally {
                        progress(CrossRoomProgress.Done(member.key))
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun runMember(room: CrossRoom, member: CrossRoomMember) {
        val entry = try {
            val gateway = gatewayFor(member.gateway) ?: throw IllegalStateException("${member.gatewayLabel} isn't one of your gateways now")
            val link = links.open(gateway)
            try {
                val reply = turn(link, room, member)
                reply?.let { CrossRoomEntry(newId(), false, member.key, member.label, member.gatewayLabel, it, now()) }
            } finally {
                link.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrossRoomEntry(newId(), false, member.key, member.label, member.gatewayLabel, e.message ?: "no answer", now(), failed = true)
        } ?: return
        store.update(room.id) { it.copy(entries = it.entries + entry, updatedAt = now()) }
    }

    /** One member's turn: its room chat found or made, the prompt sent, and its reply read; null when it passed. */
    private suspend fun turn(link: GatewayLink, room: CrossRoom, member: CrossRoomMember): String? {
        var (runtime, stored) = openChat(link, room, member)
        val before = (resume(link, stored, member.profile)?.get("messages") as? JsonArray)?.size ?: 0
        val prompt = crossRoomPrompt(store.room(room.id) ?: room, member)
        try {
            link.call("prompt.submit", buildJsonObject { put("session_id", runtime); put("text", prompt) }, SUBMIT_MS)
        } catch (e: RpcException) {
            // A gateway restart gives its chats new live ids: find the chat again once, and send once more.
            if (e.code != SESSION_GONE && e.code != SESSION_NOT_FOUND) throw e
            runtime = openChat(link, room, member).first
            link.call("prompt.submit", buildJsonObject { put("session_id", runtime); put("text", prompt) }, SUBMIT_MS)
        }
        return poll(link, stored, member.profile, before)
    }

    /** The member's chat for this room: resumed when it has one, else made (and remembered). Runtime and stored ids. */
    private suspend fun openChat(link: GatewayLink, room: CrossRoom, member: CrossRoomMember): Pair<String, String> {
        val known = store.room(room.id)?.sessions?.get(member.key) ?: room.sessions[member.key]
        if (known != null) {
            try {
                val res = link.call("session.resume", buildJsonObject {
                    put("session_id", known); put("profile", member.profile); put("omit_messages", true)
                }, RESUME_MS) as? JsonObject
                res.text("session_id")?.let { return it to known }
            } catch (e: RpcException) {
                if (e.code != SESSION_NOT_FOUND) throw e
            }
        }
        val created = link.call("session.create", buildJsonObject {
            put("profile", member.profile)
            put("title", "Luna room \u00B7 ${room.name}")
        }, CREATE_MS) as? JsonObject
        val runtime = created.text("session_id") ?: throw IllegalStateException("its room chat didn't start")
        val stored = created.text("stored_session_id") ?: created.text("session_key") ?: runtime
        store.update(room.id) { it.copy(sessions = it.sessions + (member.key to stored)) }
        return runtime to stored
    }

    private suspend fun resume(link: GatewayLink, stored: String, profile: String): JsonObject? = try {
        link.call("session.resume", buildJsonObject { put("session_id", stored); put("profile", profile) }, RESUME_MS) as? JsonObject
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Waits for the turn to end and reads the newest reply after [before]; a turn still going extends the wait. */
    private suspend fun poll(link: GatewayLink, stored: String, profile: String, before: Int): String? {
        val started = now()
        var deadline = started + TURN_MS
        while (now() < deadline) {
            wait(pollMs)
            val state = resume(link, stored, profile) ?: continue
            val messages = (state["messages"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val busy = (state["running"] as? JsonPrimitive)?.booleanOrNull == true ||
                (state["inflight"]?.let { it !is JsonPrimitive || it.booleanOrNull == true || (it.isString && it.content.isNotEmpty()) } == true &&
                    ((state["inflight"] as? JsonObject)?.get("status") as? JsonPrimitive)?.contentOrNull != "error")
            if (messages.size > before && !busy) {
                val reply = pickReply(messages, before)
                return reply?.takeUnless { isDesktopPass(it) }
            }
            if (busy) deadline = minOf(started + TURN_HARD_MS, maxOf(deadline, now() + TURN_MS))
        }
        throw IllegalStateException("no answer yet; its reply will be in its own chat")
    }

    companion object {
        const val POLL_MS = 3_000L
        const val TURN_MS = 180_000L
        const val TURN_HARD_MS = 30 * 60_000L
        const val SUBMIT_MS = 60_000L
        const val RESUME_MS = 60_000L
        const val CREATE_MS = 60_000L
        const val SESSION_GONE = 4001
        const val SESSION_NOT_FOUND = 4007
    }
}

/**
 * What one member is sent: who is in the room, the lines it hasn't seen since it last spoke (the others' replies and
 * the user's messages), and the user's newest message last.
 */
fun crossRoomPrompt(room: CrossRoom, member: CrossRoomMember, maxChars: Int = PROMPT_CHARS): String {
    val others = room.members.filter { it.key != member.key }.joinToString(", ") { "${it.label} (${it.gatewayLabel})" }
    val lastOwn = room.entries.indexOfLast { it.memberKey == member.key && !it.failed }
    val unseen = room.entries.drop(lastOwn + 1).filter { !it.failed && it.memberKey != member.key }
    val lines = unseen.map { e -> if (e.fromUser) "You: ${e.text}" else "${e.name} (${e.gatewayLabel}): ${e.text}" }
    // The newest lines matter most: older ones are dropped first when it would run long.
    val kept = ArrayDeque<String>()
    var size = 0
    for (line in lines.asReversed()) {
        if (size + line.length > maxChars && kept.isNotEmpty()) break
        kept.addFirst(line.take(maxChars))
        size += line.length
    }
    return buildString {
        append("[Group chat \u201C").append(room.name).append("\u201D, made in Luna. With you: ").append(others.ifEmpty { "nobody else" }).append(".]\n")
        append("Reply to the room in your own words; answer (pass) if you have nothing to add.\n\n")
        kept.forEach { append(it).append('\n') }
    }.trimEnd()
}

const val PROMPT_CHARS = 6_000

private fun JsonObject?.text(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
