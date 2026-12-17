package dev.hermeskotlin.core.rooms

import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.time.Clock

/** The gateway calls the Desktop room runner makes; [GatewayDesktopRoomPort] in the app, a fake in tests. */
fun interface DesktopRoomPort {
    suspend fun call(method: String, params: JsonObject, timeoutMs: Long): JsonElement
}

/** The mirror as read from the default profile's row, with its CAS revision. */
class DesktopMirrorRead(val snapshot: JsonElement?, val revision: Int, val supportsCas: Boolean) {
    val envelope: DesktopEnvelope get() = normalizeDesktopEnvelope(snapshot)
}

/** Something the drive tells the room as it goes (a member skipped, failed, or slow); the screen words it. */
sealed interface DesktopRoomNotice {
    val member: String
    data class NotHere(override val member: String) : DesktopRoomNotice
    data class Busy(override val member: String) : DesktopRoomNotice
    data class Failed(override val member: String, val error: String) : DesktopRoomNotice
    data class Slow(override val member: String) : DesktopRoomNotice
}

/** How a drive ended: it settled, hit its caps, or the user stopped it. */
enum class DesktopDriveExit { Settled, Capped, Stopped }

data class DesktopDriveResult(val thread: String, val posted: Int, val exit: DesktopDriveExit)

/** What the screen hears while a drive runs. */
interface DesktopDriveListener {
    /** [member] (its label) is taking its turn in [round]; null when none is. */
    fun progress(member: String?, round: Int) {}

    /** The mirror after a confirmed write: the screen shows it before the next roster read. */
    fun written(mirror: JsonObject) {}

    fun notice(notice: DesktopRoomNotice) {}
}

/**
 * Runs one of Desktop's client-side rooms from this app the way Desktop does: the user's message goes into the
 * `hermes-bots-groups` mirror, then each member answering takes its turn in its own hidden `Group: <room> · <thread>`
 * session with Desktop's exact prompt, and its reply is written back, every write a compare-and-swap on the mirror's
 * revision. Up to 3 rounds and 10 member messages per message, a member busy on Desktop sits the round out, and
 * Stop ends it after interrupting the member at work. A member never runs where the gateway has no such profile.
 * After hermes-mobile's roundRunner (MIT).
 */
class DesktopRoomRunner(
    private val port: DesktopRoomPort,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val pollMs: Long = TURN_POLL_MS,
) {
    @kotlin.concurrent.Volatile
    private var stopRequested = false

    @kotlin.concurrent.Volatile
    private var active: String? = null

    val stopping: Boolean get() = stopRequested

    /** Stop after the current turn, interrupting the member at work now. */
    suspend fun stop() {
        stopRequested = true
        val runtime = active ?: return
        runCatching { port.call("session.interrupt", buildJsonObject { put("session_id", runtime) }, 10_000) }
    }

    /** Reads the mirror and its revision from the default profile's row. */
    suspend fun readMirror(): DesktopMirrorRead {
        val result = port.call("profiles.list", buildJsonObject { put("include_sessions", false) }, 20_000) as? JsonObject
        val rows = (result?.get("profiles") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val row = rows.firstOrNull { (it["name"] as? JsonPrimitive)?.contentOrNull == "default" }
            ?: rows.firstOrNull { (it["is_default"] as? JsonPrimitive)?.booleanOrNull == true }
            ?: throw DesktopRoomGone("This gateway has no default profile to hold Desktop's rooms.")
        val revisions = row["ui_meta_revisions"] as? JsonObject
        return DesktopMirrorRead(
            snapshot = (row["ui_meta"] as? JsonObject)?.get(DESKTOP_ROOMS_KEY),
            revision = (revisions?.get(DESKTOP_ROOMS_KEY) as? JsonPrimitive)?.intOrNull ?: 0,
            supportsCas = revisions != null,
        )
    }

    /**
     * Adds [entries] to [roomKey] with a compare-and-swap, re-reading and re-applying on every attempt; a conflict
     * waits and retries, up to [CAS_ATTEMPTS]. A gateway without per-key revisions is refused: writing blind could
     * lose what Desktop wrote at the same moment.
     */
    suspend fun writeMirror(roomKey: String, entries: List<DesktopNewEntry>): DesktopMirrorRead {
        var last: Exception? = null
        for (attempt in 0 until CAS_ATTEMPTS) {
            if (attempt > 0) wait(minOf(4_000L, 250L shl (attempt - 1)))
            try {
                val read = readMirror()
                if (!read.supportsCas) throw DesktopNoCas()
                val (envelope, _) = applyDesktopWrite(read.snapshot, read.revision, roomKey, entries, now())
                val writeRevision = read.revision + 1
                val result = port.call("profiles.configure", buildJsonObject {
                    put("name", "default")
                    put("ui_meta", JsonObject(mapOf(DESKTOP_ROOMS_KEY to envelope.toJson())))
                    put("ui_meta_expected_revisions", JsonObject(mapOf(DESKTOP_ROOMS_KEY to JsonPrimitive(read.revision))))
                }, 20_000) as? JsonObject
                val applied = result?.get("applied") as? JsonObject
                if ((applied?.get("ui_meta") as? JsonPrimitive)?.booleanOrNull != true) throw DesktopConflict()
                val confirmed = readMirror()
                if (confirmed.revision < writeRevision) throw DesktopConflict()
                return confirmed
            } catch (e: CancellationException) {
                throw e
            } catch (e: DesktopRoomGone) {
                throw e
            } catch (e: DesktopMirrorFull) {
                throw e
            } catch (e: DesktopNoCas) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: DesktopConflict()
    }

    /**
     * Posts [text] into room [roomId] (in [thread], or a new one) and runs its members' rounds. [roster] is this
     * gateway's profiles as members (title and display name), so names read as Desktop shows them.
     */
    suspend fun drive(roomId: String, thread: String?, text: String, roster: List<DesktopEngineMember>, listener: DesktopDriveListener = object : DesktopDriveListener {}): DesktopDriveResult {
        stopRequested = false
        val first = readMirror()
        if (!first.supportsCas) throw DesktopNoCas()
        val roomKey = findDesktopRoomKey(first.envelope, roomId) ?: throw DesktopRoomGone("This room no longer exists on Hermes Desktop.")
        var room: Map<String, JsonElement> = first.envelope.room(roomKey)!!
        val members = desktopEngineMembers(room, roster)
        val titleId = (room["roomId"] as? JsonPrimitive)?.contentOrNull ?: (room["name"] as? JsonPrimitive)?.contentOrNull ?: roomId
        val threadId = thread ?: mintDesktopThreadId(now())
        fun name() = (room["name"] as? JsonPrimitive)?.contentOrNull ?: titleId
        fun log() = desktopEntries(room, DesktopRoomMarks.fullTexts)
        fun adopt(read: DesktopMirrorRead) {
            room = read.envelope.room(roomKey) ?: throw DesktopRoomGone("This room was deleted on Hermes Desktop.")
        }
        suspend fun append(fromUser: Boolean, name: String, source: String?, body: String) {
            val id = mintDesktopEntryId()
            DesktopRoomMarks.fullTexts[id] = body
            val read = writeMirror(roomKey, listOf(DesktopNewEntry(id, fromUser, name, source, body, threadId)))
            adopt(read)
            (read.snapshot as? JsonObject)?.let(listener::written)
        }

        // 1. The user's message, as Desktop stores it (trimmed, at most 8000 chars).
        append(true, "You", null, compactDesktopText(normalizeDesktopText(text), DESKTOP_HISTORY_LINE_CHARS).first)

        val failed = mutableSetOf<String>()
        var posted = 0
        var continuations = 0

        /** One member's turn: true spoke, false didn't, null the drive stops. */
        suspend fun runMember(member: DesktopEngineMember, round: Int): Boolean? {
            if (stopRequested) return null
            if (member.key in failed) return false
            val label = desktopDisplayName(member)
            if (roster.none { it.name == member.name }) {
                listener.notice(DesktopRoomNotice.NotHere(label))
                return false
            }
            adopt(readMirror())
            val entries = log()
            val markKey = "$roomId::$threadId::${member.name}"
            listener.progress(label, round)
            try {
                val title = "Group: $titleId \u00B7 $threadId"
                var runtime: String
                var stored: String?
                try {
                    val res = port.call("session.resume", buildJsonObject {
                        put("session_id", title); put("profile", member.name); put("omit_messages", true)
                    }, 180_000) as? JsonObject
                    runtime = res.text("session_id").orEmpty()
                    stored = res.text("session_key") ?: res.text("stored_session_id")
                } catch (e: RpcException) {
                    if (e.code != SESSION_NOT_FOUND) throw IllegalStateException("couldn't check its room session, so no new one was started")
                    val created = port.call("session.create", buildJsonObject {
                        put("profile", member.name); put("title", title); put("hidden", true)
                        put("room_plumbing", true); put("follow_profile_config", true)
                    }, 60_000) as? JsonObject
                    runtime = created.text("session_id").orEmpty()
                    stored = created.text("stored_session_id")
                }
                if (runtime.isEmpty()) throw IllegalStateException("its room session didn't start")
                val target = stored ?: title
                active = runtime
                try {
                    var before = 0
                    var leftover: String? = null
                    var snapshot: JsonObject? = null
                    try {
                        snapshot = port.call("session.resume", buildJsonObject { put("session_id", target); put("profile", member.name) }, 180_000) as? JsonObject
                        before = (snapshot?.get("messages") as? JsonArray)?.size ?: (snapshot?.get("message_count") as? JsonPrimitive)?.intOrNull ?: 0
                        leftover = snapshot?.takeIf { retainedError(it) != null }?.get("inflight")?.toString()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A lazy session: nothing stored yet.
                    }
                    // Never prompt into a session Desktop is using, or one waiting on the user.
                    if (busy(snapshot) || awaitingUser(snapshot)) {
                        listener.notice(DesktopRoomNotice.Busy(label))
                        return false
                    }
                    val inThread = entries.filter { it.thread == threadId }
                    val mark = DesktopRoomMarks.watermarks[markKey]
                    val delta = if (mark != null) {
                        val at = entries.indexOfFirst { it.id == mark }
                        (if (at >= 0) entries.drop(at + 1) else entries).filter { it.thread == threadId }
                    } else {
                        val since = lastRoomPromptAt(snapshot)
                        inThread.filter { since == null || it.at > since }
                    }
                    if (delta.isEmpty()) return false
                    val prompt = desktopTurnPrompt(name(), members, member, formatDesktopDeltaLines(delta, member, roster))
                    val anchor = entries.lastOrNull()?.id
                    var live = runtime
                    try {
                        port.call("prompt.submit", buildJsonObject { put("session_id", runtime); put("text", prompt) }, 60_000)
                    } catch (e: RpcException) {
                        if (e.code != SESSION_GONE) throw e
                        val res = port.call("session.resume", buildJsonObject {
                            put("session_id", target); put("profile", member.name); put("omit_messages", true)
                        }, 180_000) as? JsonObject
                        live = res.text("session_id") ?: throw e
                        port.call("prompt.submit", buildJsonObject { put("session_id", live); put("text", prompt) }, 60_000)
                    }
                    active = live
                    val reply = pollTurn(member, label, target, before, leftover, listener)
                    if (anchor != null) DesktopRoomMarks.watermarks[markKey] = anchor
                    val spoke = reply != null && !isDesktopPass(reply)
                    if (spoke) {
                        val body = compactDesktopText(normalizeDesktopText(reply), DESKTOP_HISTORY_LINE_CHARS).first
                        val last = log().lastOrNull()
                        val source = member.connectionLabel ?: member.connectionId
                        val duplicate = last != null && !last.fromUser && last.name == member.name && last.source.orEmpty() == source.orEmpty() &&
                            last.thread == threadId && now() - last.at <= DUPLICATE_WINDOW_MS && last.text == body.trim()
                        if (!duplicate) append(false, member.name, source, body)
                    }
                    // Step over the member's own entries, as Desktop does.
                    val after = log()
                    var at = if (anchor != null) after.indexOfFirst { it.id == anchor } else -1
                    while (at + 1 < after.size && desktopAuthoredBy(after[at + 1], member)) at++
                    if (at >= 0) after[at].id?.let { DesktopRoomMarks.watermarks[markKey] = it }
                    return spoke
                } finally {
                    active = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DesktopRoomGone) {
                throw e
            } catch (e: Exception) {
                failed += member.key
                listener.notice(DesktopRoomNotice.Failed(label, e.message ?: "turn failed"))
                return false
            }
        }

        try {
            for (round in 0 until DESKTOP_MAX_ROUNDS) {
                val threadLog = log().filter { it.thread == threadId }
                // Members the user told to stop sit out until addressed again.
                val held = desktopHolds(log(), members, (room["holdDetection"] as? JsonPrimitive)?.booleanOrNull != false)
                val responders = rotateDesktopSpeakers(desktopResponders(threadLog, members), round).filter { it.key !in held }
                var spoke = 0
                for (member in responders) {
                    if (stopRequested) return DesktopDriveResult(threadId, posted, DesktopDriveExit.Stopped)
                    if (posted >= DESKTOP_MAX_MESSAGES) return DesktopDriveResult(threadId, posted, DesktopDriveExit.Capped)
                    when (runMember(member, round + 1)) {
                        null -> return DesktopDriveResult(threadId, posted, DesktopDriveExit.Stopped)
                        true -> { posted++; spoke++ }
                        false -> Unit
                    }
                }
                if (spoke == 0) {
                    val pending = desktopUnaddressed(log().filter { it.thread == threadId }, members)
                    continuations++
                    if (pending.isNotEmpty() && continuations <= DESKTOP_MAX_CONTINUATIONS && posted < DESKTOP_MAX_MESSAGES) {
                        for (member in members.filter { it.key in pending && it.key !in held }) {
                            if (stopRequested) return DesktopDriveResult(threadId, posted, DesktopDriveExit.Stopped)
                            if (posted >= DESKTOP_MAX_MESSAGES) break
                            when (runMember(member, round + 1)) {
                                null -> return DesktopDriveResult(threadId, posted, DesktopDriveExit.Stopped)
                                true -> { posted++; spoke++ }
                                false -> Unit
                            }
                        }
                    }
                    if (spoke == 0) {
                        val capped = pending.isNotEmpty() && (continuations > DESKTOP_MAX_CONTINUATIONS || posted >= DESKTOP_MAX_MESSAGES)
                        return DesktopDriveResult(threadId, posted, if (capped) DesktopDriveExit.Capped else DesktopDriveExit.Settled)
                    }
                }
            }
            return DesktopDriveResult(threadId, posted, DesktopDriveExit.Capped)
        } finally {
            listener.progress(null, 0)
        }
    }

    /** Waits for the member's turn to end and reads its reply: the newest real answer, else a pass, else null. */
    private suspend fun pollTurn(member: DesktopEngineMember, label: String, target: String, before: Int, leftover: String?, listener: DesktopDriveListener): String? {
        val started = now()
        var deadline = started + TURN_TIMEOUT_MS
        while (now() < deadline) {
            wait(pollMs)
            val state = try {
                port.call("session.resume", buildJsonObject { put("session_id", target); put("profile", member.name) }, 180_000) as? JsonObject
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            val messages = (state?.get("messages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val isBusy = busy(state)
            val awaiting = awaitingUser(state)
            val failure = state?.let(::retainedError)
            val died = failure != null && (messages.size > before || state["inflight"]?.toString() != leftover)
            if ((messages.size > before || died) && !isBusy && !awaiting) {
                val reply = if (messages.size > before) pickReply(messages, before) else null
                if (reply != null) return reply
                if (failure != null) throw IllegalStateException(failure)
                return null
            }
            if (isBusy || awaiting) deadline = minOf(started + TURN_HARD_CAP_MS, maxOf(deadline, now() + TURN_TIMEOUT_MS))
        }
        listener.notice(DesktopRoomNotice.Slow(label))
        return null
    }

    companion object {
        const val CAS_ATTEMPTS = 6
        const val TURN_POLL_MS = 5_000L
        const val TURN_TIMEOUT_MS = 180_000L
        const val TURN_HARD_CAP_MS = 180 * 60_000L
        const val DUPLICATE_WINDOW_MS = 10 * 60_000L

        /** `session.resume`: no such session. */
        const val SESSION_NOT_FOUND = 4007

        /** `prompt.submit`: the live session went away. */
        const val SESSION_GONE = 4001
    }
}

/** The gateway rejected a mirror write (another client wrote first, or it was too big). */
class DesktopConflict : Exception("Hermes rejected the Desktop room update.")

/** The gateway has no per-key revisions on profile metadata: writing could lose Desktop's own writes. */
class DesktopNoCas : Exception("This gateway can't update Desktop's rooms safely (no metadata revisions).")

/** Process-wide memory of what each member has seen (by room, thread and member) and of full texts written here. */
object DesktopRoomMarks {
    val watermarks: MutableMap<String, String> = mutableMapOf()
    val fullTexts: MutableMap<String, String> = mutableMapOf()
}

private fun JsonObject?.text(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

private fun retainedError(state: JsonObject): String? {
    val inflight = state["inflight"] as? JsonObject ?: return null
    if ((inflight["status"] as? JsonPrimitive)?.contentOrNull != "error") return null
    return (inflight["error"] as? JsonPrimitive)?.contentOrNull ?: "turn failed"
}

private fun busy(state: JsonObject?): Boolean {
    if (state == null) return false
    if ((state["running"] as? JsonPrimitive)?.booleanOrNull == true) return true
    val inflight = state["inflight"]
    val inFlight = when (inflight) {
        null -> false
        is JsonPrimitive -> inflight.booleanOrNull == true || (inflight.isString && inflight.content.isNotEmpty())
        else -> true
    }
    return inFlight && retainedError(state) == null
}

private fun awaitingUser(state: JsonObject?): Boolean {
    if (state == null) return false
    val open = (state["open_requests"] as? JsonArray).orEmpty().any { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.isString == true }
    val approval = (state["pending_approval"] as? JsonObject)?.get("request_id") != null
    return open || approval
}

private fun messageText(message: JsonObject): String = when (val content = message["content"]) {
    is JsonPrimitive -> content.contentOrNull.orEmpty()
    is JsonArray -> content.joinToString("") { part -> (part as? JsonPrimitive)?.contentOrNull ?: ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty() }
    else -> (message["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()
}

/** `pickGroupTurnReply`: the newest real assistant answer after [before], else the newest pass. */
internal fun pickReply(messages: List<JsonObject>, before: Int): String? {
    var pass: String? = null
    for (i in messages.indices.reversed()) {
        if (i < before) break
        val message = messages[i]
        if ((message["role"] as? JsonPrimitive)?.contentOrNull != "assistant") continue
        val text = messageText(message).trim()
        if (isDesktopPass(text)) {
            if (pass == null) pass = text
            continue
        }
        return text
    }
    return pass
}

/** When the member last got a room prompt (its newest `[Group chat: "` user message), epoch ms. */
private fun lastRoomPromptAt(state: JsonObject?): Double? {
    val messages = (state?.get("messages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    for (message in messages.asReversed()) {
        if ((message["role"] as? JsonPrimitive)?.contentOrNull != "user") continue
        if (!messageText(message).startsWith(DESKTOP_PROMPT_HEADER_PREFIX)) continue
        val at = (message["timestamp"] as? JsonPrimitive)?.takeUnless { it.isString }?.contentOrNull?.toDoubleOrNull() ?: continue
        return kotlin.math.round(at * 1000)
    }
    return null
}
