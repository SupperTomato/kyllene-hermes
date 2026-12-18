package dev.hermeskotlin.core.cache

import dev.hermeskotlin.core.chat.ToolTiming
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A chat list as last read from the gateway; [savedAt] in epoch ms. */
data class SavedList(val sessions: List<SessionSummary>, val savedAt: Long)

/** Accepted by session.steer, but not yet seen in history. For display only. */
@Serializable
data class SavedSteer(val text: String, val afterRow: Long, val replyThreadRoot: Long? = null)

/** A chat's newest rows as last read from the gateway; [savedAt] in epoch ms. */
data class SavedTranscript(
    val rows: List<SessionMessage>,
    val rowsSessionId: String?,
    val savedAt: Long,
    val toolTimings: Map<String, ToolTiming> = emptyMap(),
    val steers: List<SavedSteer> = emptyList(),
)

/**
 * The device's copy of the chat list and of every chat read, so they still show while the gateway can't be reached.
 * What the gateway sends is added to what's saved ([mergeRows], [mergeList]): no count of chats or rows makes a copy
 * go, only deleting the chat, its bot, or the gateway. Copies belong to the account signed in ([bindAccount]): signing
 * out sets them aside ([setAside]) and the same account signing in again gets them back. Nothing here is ever sent
 * back. Rows are sealed with a device key before they're written. A failure to read or write only means no saved
 * copy: the cache never stands in the way of the gateway.
 */
class OfflineCache(
    private val dao: OfflineDao,
    private val sealer: Sealer,
    /** Where sealing and JSON run; tests keep them on their own dispatcher. */
    private val work: CoroutineContext = Dispatchers.Default,
    private val now: () -> Long,
) {
    suspend fun savedList(gateway: GatewayUrl, profile: String?, filter: SessionListFilter): SavedList? = quietly {
        val rows = dao.list(gateway.value, profile.key, filter.name)
        if (rows.isEmpty()) return@quietly null
        // A row that no longer opens (the key was reset) spoils the order the list had: show none of it.
        val sessions = rows.map { open(it.row, SessionSummary.serializer()) ?: return@quietly null }
        SavedList(sessions, rows.minOf { it.savedAt })
    }

    /** Saves [sessions] in their order, then the saved chats they don't list, which stay ([mergeList]). */
    suspend fun saveList(gateway: GatewayUrl, profile: String?, filter: SessionListFilter, sessions: List<SessionSummary>) = quietly {
        if (skipsProfile(gateway, profile)) return@quietly Unit
        val at = now()
        val saved = dao.list(gateway.value, profile.key, filter.name).map { open(it.row, SessionSummary.serializer()) }
        // Rows that no longer open (the key was reset) can't be kept readable: the new list stands alone then.
        val kept = if (saved.any { it == null }) emptyList() else saved.filterNotNull()
        val rows = mergeList(kept, sessions).mapIndexed { index, session ->
            SavedListRow(gateway.value, profile.key, filter.name, session.id, index, at, seal(session, SessionSummary.serializer()))
        }
        dao.replaceList(gateway.value, profile.key, filter.name, rows)
    }

    suspend fun savedTranscript(gateway: GatewayUrl, profile: String?, sessionId: String): SavedTranscript? = quietly {
        val transcript = dao.transcript(gateway.value, profile.key, sessionId) ?: return@quietly null
        val timings = mutableMapOf<String, ToolTiming>()
        var steers = emptyList<SavedSteer>()
        val rows = dao.messages(gateway.value, profile.key, sessionId).mapNotNull {
            if (it.position == STEERS) {
                steers = open(it.row, ListSerializer(SavedSteer.serializer())).orEmpty()
                return@mapNotNull null
            }
            val cached = open(it.row, JsonObject.serializer()) ?: return@quietly null
            val row = json.decodeFromJsonElement(SessionMessage.serializer(), cached)
            val callId = row.toolCallId?.takeIf { row.role == "tool" }
            if (callId != null) cached[TOOL_TIMING]?.let { value ->
                runCatching { json.decodeFromJsonElement(ToolTiming.serializer(), value) }.getOrNull()
                    ?.let { timing -> timings[callId] = timing }
            }
            row
        }
        if (rows.isEmpty() && steers.isEmpty()) return@quietly null
        SavedTranscript(rows, transcript.rowsSessionId, transcript.savedAt, timings, steers)
    }

    /**
     * Adds [rows] to what [sessionId] has saved ([mergeRows]): the rows read replace their saved copies, and saved
     * rows older than any read (pages read before, while scrolling back) stay. Every chat read is kept.
     */
    suspend fun saveTranscript(
        gateway: GatewayUrl,
        profile: String?,
        sessionId: String,
        rows: List<SessionMessage>,
        rowsSessionId: String?,
        toolTimings: Map<String, ToolTiming> = emptyMap(),
        steers: List<SavedSteer> = emptyList(),
        steersOnly: Boolean = false,
    ) = quietly {
        if (skipsProfile(gateway, profile)) return@quietly Unit
        // What's saved and still opens; rows that don't (the key was reset) leave the new rows standing alone.
        val before = savedTranscript(gateway, profile, sessionId)
        val newest = mergeRows(before?.rows.orEmpty(), rows)
        val allTimings = before?.toolTimings.orEmpty() + toolTimings
        val sealed = newest.map { row ->
            val timing = row.toolCallId?.takeIf { row.role == "tool" }?.let(allTimings::get)
            suspend fun sealRow(message: SessionMessage): ByteArray {
                if (timing == null) return seal(message, SessionMessage.serializer())
                // Extra fields in the sealed row are ignored by older Luna versions.
                val fields = json.encodeToJsonElement(SessionMessage.serializer(), message) as JsonObject
                val withTiming = JsonObject(fields + (TOOL_TIMING to json.encodeToJsonElement(ToolTiming.serializer(), timing)))
                return seal<JsonElement>(withTiming, JsonElement.serializer())
            }
            sealRow(row).takeIf { it.size <= MAX_ROW_BYTES }
                // Too big to read back (a huge tool output): kept without its text, which says so.
                ?: sealRow(row.copy(
                    content = JsonPrimitive(TOO_BIG_NOTE), displayContent = null, reasoning = null,
                    displayReasoning = null, displayCommentary = null,
                ))
        }
        // Still too big (huge tool-call arguments): that row alone isn't kept; the rest of the chat is.
        val fits = sealed.map { it.size <= MAX_ROW_BYTES }
        val kept = newest.filterIndexed { index, _ -> fits[index] }
        val pending = if (steers.isEmpty()) null else {
            seal(steers, ListSerializer(SavedSteer.serializer())).takeIf { it.size <= MAX_ROW_BYTES }
        }
        if (kept.isEmpty() && pending == null) return@quietly dao.forgetTranscript(gateway.value, profile.key, sessionId)
        val transcript = SavedTranscriptRow(
            gateway = gateway.value,
            profile = profile.key,
            sessionId = sessionId,
            rowsSessionId = rowsSessionId,
            savedAt = if (steersOnly) dao.transcript(gateway.value, profile.key, sessionId)?.savedAt ?: now() else now(),
        )
        val saved = sealed.filter { it.size <= MAX_ROW_BYTES }.mapIndexed { index, row -> SavedMessageRow(gateway.value, profile.key, sessionId, index, row) }
        val extra = pending?.let { SavedMessageRow(gateway.value, profile.key, sessionId, STEERS, it) }
        dao.replaceTranscript(transcript, saved + listOfNotNull(extra))
    }

    /**
     * Profiles whose chats are never written here (a private profile, Settings › Chats): reads still answer with what
     * was saved before, nothing new is saved. Set by the app from its settings.
     */
    var skipsProfile: (GatewayUrl, String?) -> Boolean = { _, _ -> false }

    /** The chats saved from [profile] on [gateway], as (stored id, when saved in epoch ms), the newest saved first. */
    suspend fun savedChats(gateway: GatewayUrl, profile: String?): List<Pair<String, Long>> =
        quietly { dao.transcriptsOf(gateway.value, profile.key).map { it.sessionId to it.savedAt } }.orEmpty()

    /** Drops [sessionId] from the device: it was deleted, or the gateway no longer has it. */
    suspend fun forgetChat(gateway: GatewayUrl, profile: String?, sessionId: String) = quietly {
        dao.forgetTranscript(gateway.value, profile.key, sessionId)
        dao.removeListRow(gateway.value, profile.key, sessionId)
    }

    /** Drops everything saved from [gateway], set-aside copies too: the gateway was removed. */
    suspend fun forgetGateway(gateway: GatewayUrl) = quietly {
        dao.forgetGateway(gateway.value)
        dao.gatewayKeys().filter { isSetAside(it, gateway.value) }.forEach { dao.forgetGateway(it) }
        dao.forgetGateway(ownerKey(gateway.value))
    }

    /** Drops only what is saved under [gateway] now, leaving copies set aside for an account. */
    suspend fun forgetCurrentCopies(gateway: GatewayUrl) = quietly { dao.forgetGateway(gateway.value) }

    /**
     * Signing out of [gateway]: its copies go under a key no gateway reads, the account's they were saved for
     * ([bindAccount]), or one nobody's when that isn't known. They stay on the device; the next account to sign in
     * there doesn't see them. Null when it failed.
     */
    suspend fun setAside(gateway: GatewayUrl) = quietly {
        val owner = owner(gateway.value)
        moveAside(gateway.value, owner)
        dao.forgetGateway(ownerKey(gateway.value))
    }

    /**
     * [account] (as the gateway names it at sign-in) signed in to [gateway]: copies saved there for another, or for
     * no known account, are set aside, and the ones set aside for [account] come back. Null when it failed.
     */
    suspend fun bindAccount(gateway: GatewayUrl, account: String) = quietly {
        val current = owner(gateway.value)
        if (current == account) return@quietly Unit
        moveAside(gateway.value, current)
        val mine = accountKey(account, gateway.value)
        if (mine in dao.gatewayKeys()) dao.moveGateway(mine, gateway.value)
        dao.forgetGateway(ownerKey(gateway.value))
        dao.insertMessages(listOf(SavedMessageRow(ownerKey(gateway.value), "", "", 0, sealer.seal(account))))
    }

    private suspend fun moveAside(gateway: String, owner: String?) {
        val keys = dao.gatewayKeys()
        if (gateway !in keys) return
        // An account key already in use (an earlier sign-out not taken back) isn't merged into: a key of nobody's.
        val target = owner?.let { accountKey(it, gateway) }?.takeIf { it !in keys } ?: "$SET_ASIDE${now()}:${Random.nextLong().toULong()}:$gateway"
        dao.moveGateway(gateway, target)
    }

    private suspend fun owner(gateway: String): String? =
        dao.messages(ownerKey(gateway), "", "").firstOrNull()?.let { sealer.open(it.row) }

    /** Drops everything saved from [profile] on [gateway]: it was deleted (a bot, with its chats). */
    suspend fun forgetProfile(gateway: GatewayUrl, profile: String) = quietly { dao.forgetProfile(gateway.value, profile) }

    private suspend fun <T> seal(value: T, serializer: KSerializer<T>): ByteArray = sealer.seal(json.encodeToString(serializer, value))

    private suspend fun <T> open(bytes: ByteArray, serializer: KSerializer<T>): T? =
        sealer.open(bytes)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    // Off the main thread: sealing and JSON for a hundred rows is real work.
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        withContext(work) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private val String?.key: String get() = this ?: ""

    companion object {
        /**
         * [saved] with [received] laid over it. [received] is the chat's newest rows (with any earlier pages read), so
         * a saved row with an id inside or past what it covers but missing from it was taken out on the gateway (a
         * turn undone) and goes; saved rows older than all of it stay, in front. Without ids, [received] stands alone.
         */
        fun mergeRows(saved: List<SessionMessage>, received: List<SessionMessage>): List<SessionMessage> {
            val first = received.mapNotNull { it.id }.minOrNull() ?: return received.ifEmpty { saved }
            val older = saved.filter { row -> row.id.let { it != null && it < first } }
            return older + received
        }

        /** [received] in its order, then the saved chats it no longer lists, in theirs. */
        fun mergeList(saved: List<SessionSummary>, received: List<SessionSummary>): List<SessionSummary> {
            val ids = received.mapTo(HashSet()) { it.id }
            return (received + saved.filter { it.id !in ids }).distinctBy { it.id }
        }

        private const val SET_ASIDE = "set-aside:"
        private fun accountKey(account: String, gateway: String) = "${SET_ASIDE}account:${account.length}:$account:$gateway"
        private fun ownerKey(gateway: String) = "owner:$gateway"
        private fun isSetAside(key: String, gateway: String) = key.startsWith(SET_ASIDE) && key.endsWith(":$gateway")

        /** Android reads a database row through a 2 MB window; a sealed row over this isn't saved. */
        const val MAX_ROW_BYTES = 1_000_000

        /** What a row too big to keep shows instead of its text. */
        const val TOO_BIG_NOTE = "(Too long to keep on this device. Hermes has the full text.)"

        // A separate sealed entry outside the gateway row positions, even before the first row arrives.
        private const val STEERS = -1
        private const val TOOL_TIMING = "_luna_tool_timing"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
