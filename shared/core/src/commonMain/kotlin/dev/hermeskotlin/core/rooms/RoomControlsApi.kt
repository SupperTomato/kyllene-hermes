package dev.hermeskotlin.core.rooms

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * A hosted room's settings (`groups.state`'s `context`, set with `groups.context`): its purpose and the shared notes
 * every member's turn carries, and who answers a message that names nobody: everyone, a lead that hands it out, or a
 * quick model call that picks ([RoomRouting]).
 */
@Serializable
data class RoomContext(
    val purpose: String = "",
    val notes: String = "",
    val routing: String = RoomRouting.EVERYONE,
    @SerialName("lead_member_id") val leadMemberId: String = "",
) {
    companion object {
        /** The gateway's limits (`session_rules.hosted_rooms`): characters of purpose, UTF-8 bytes of notes. */
        const val MAX_PURPOSE_CHARS = 500
        const val MAX_NOTES_BYTES = 4 * 1024
    }
}

/** A room file read back for viewing (`groups.attachment.download`). */
class RoomDownload(val name: String, val mime: String, val bytes: ByteArray)

/** Why a room control was refused, in the terms the screen tells it. */
enum class RoomControlRefusal {
    /** The gateway doesn't have the method (JSON-RPC -32601): the control hides. */
    Unsupported,

    /** The room is working (or a reply is still being published): stop it first. */
    Busy,

    /** The room changed meanwhile (another client edited its members): read it again. */
    Changed,

    /** Anything else: the gateway's own words say why. */
    Other,
}

/** What [e] means for a room control. */
fun roomControlRefusal(e: Throwable): RoomControlRefusal {
    val rpc = e as? RpcException ?: return RoomControlRefusal.Other
    val reason = rpc.reason.orEmpty()
    return when {
        rpc.code == -32601 || UNKNOWN_METHOD.containsMatchIn(rpc.message) -> RoomControlRefusal.Unsupported
        reason == "room_membership_busy" || reason == "room_busy" || reason == "room_stop_pending" -> RoomControlRefusal.Busy
        reason == "room_membership_conflict" || reason == "revision_conflict" ||
            REVISION.containsMatchIn(rpc.message) -> RoomControlRefusal.Changed
        else -> RoomControlRefusal.Other
    }
}

private val UNKNOWN_METHOD = Regex("method not found|unknown method|no handler", RegexOption.IGNORE_CASE)
private val REVISION = Regex("expected[_ ]revision|stale revision|revision conflict", RegexOption.IGNORE_CASE)

/**
 * The room controls beside [RoomsApi]'s core calls (rooms-bots, round 3): settings, Continue, Discard, file download
 * and member changes. Each one changes the room on the gateway for every client, so the screen asks first.
 */
class RoomControlsApi(private val connection: GatewayConnection) {

    /**
     * `groups.context`: the room's purpose, notes and routing, idempotently by [eventId]; members see them from the
     * next message. [routing] null keeps the room's routing as it is (a gateway older than routing gets none).
     */
    suspend fun setContext(roomId: String, eventId: String, purpose: String, notes: String, routing: String?, leadMemberId: String?): RoomContext? {
        val reply = client().request("groups.context", buildJsonObject {
            put("room_id", roomId)
            put("event_id", eventId)
            put("purpose", purpose)
            put("notes", notes)
            routing?.let { put("routing", it) }
            if (routing == RoomRouting.LEAD) leadMemberId?.let { put("lead_member_id", it) }
        }) as? JsonObject
        val context = reply?.get("context") as? JsonObject ?: return null
        return runCatching { dev.hermeskotlin.core.network.HermesJson.decodeFromJsonElement(RoomContext.serializer(), context) }.getOrNull()
    }

    /** `groups.continue`: one more budget of rounds and messages for the discussion paused at its cap. */
    suspend fun continueDiscussion(roomId: String, discussionEventId: String) {
        client().request("groups.continue", buildJsonObject {
            put("room_id", roomId)
            put("discussion_event_id", discussionEventId)
        }, timeoutMs = SLOW_MS)
    }

    /** `groups.discard`: drops one failed member task for good, the exact attempt the room's state carried. */
    suspend fun discard(roomId: String, action: RoomPendingAction) {
        client().request("groups.discard", buildJsonObject {
            put("room_id", roomId)
            action.memberId?.let { put("member_id", it) }
            action.taskId?.let { put("task_id", it) }
            action.executionGeneration?.let { put("execution_generation", it) }
        }, timeoutMs = SLOW_MS)
    }

    /** `groups.attachment.download`: one committed file of the message [eventId], whole. */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun download(roomId: String, eventId: String, attachmentId: String): RoomDownload {
        val reply = client().request("groups.attachment.download", buildJsonObject {
            put("room_id", roomId)
            put("event_id", eventId)
            put("attachment_id", attachmentId)
        }, timeoutMs = SLOW_MS) as? JsonObject ?: throw RpcException(0, "The gateway didn't send the file.")
        fun text(key: String) = (reply[key] as? JsonPrimitive)?.contentOrNull
        val data = text("data_base64") ?: throw RpcException(0, "The gateway didn't send the file.")
        val bytes = runCatching { Base64.decode(data) }.getOrElse { throw RpcException(0, "The gateway's file couldn't be read.") }
        return RoomDownload(text("name")?.takeIf { it.isNotBlank() } ?: attachmentId, text("mime") ?: "application/octet-stream", bytes)
    }

    /**
     * Replaces the room's roster with [members], keeping the room and its history. `groups.members.update` (with
     * the [expectedRevision] it was read at) where the gateway has it, else `groups.set_members`, as [method] names
     * it. The room must be idle: a busy one is refused (see [roomControlRefusal]).
     */
    suspend fun updateMembers(method: String, roomId: String, eventId: String, expectedRevision: Int, members: List<RoomMemberInput>): Room? {
        val reply = client().request(method, buildJsonObject {
            put("room_id", roomId)
            put("event_id", eventId)
            if (method == MEMBERS_UPDATE) put("expected_revision", expectedRevision)
            putJsonArray("members") {
                members.forEach { member ->
                    add(buildJsonObject {
                        put("member_id", member.memberId)
                        put("profile", member.profile)
                        put("handle", member.handle)
                        member.displayName?.let { put("display_name", it) }
                    })
                }
            }
        }, timeoutMs = SLOW_MS) as? JsonObject
        val room = reply?.get("room") ?: return null
        return runCatching { dev.hermeskotlin.core.network.HermesJson.decodeFromJsonElement(Room.serializer(), room) }.getOrNull()
    }

    private fun client(): JsonRpcClient = (connection.state.value as? ConnectionState.Connected)?.client
        ?: throw RpcException(0, "Not connected to the gateway.")

    companion object {
        /** The current gateway's member edit (with the room's revision); [SET_MEMBERS] is hermesjr's name for it. */
        const val MEMBERS_UPDATE = "groups.members.update"
        const val SET_MEMBERS = "groups.set_members"

        /** The member edit [methods] (a gateway's `groups.capabilities` list) offer, or null when it has none. */
        fun membersMethod(methods: List<String>): String? = when {
            MEMBERS_UPDATE in methods -> MEMBERS_UPDATE
            SET_MEMBERS in methods -> SET_MEMBERS
            else -> null
        }

        private const val SLOW_MS = 60_000L
    }
}

/** What a member edit changes: the roster to send, and who comes in and goes, for the ask before it's sent. */
data class RoomMemberEdit(val members: List<RoomMemberInput>, val added: List<String>, val removed: List<String>) {
    val changes: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()
}

/**
 * The roster [current] becomes with [picked] (profile name to label): members kept keep their ids, handles and
 * names, so their history stays theirs; new ones join under their profile name, as a new room seats them.
 */
fun roomMemberEdit(current: List<RoomMember>, picked: List<Pair<String, String>>): RoomMemberEdit {
    val kept = current.associateBy { it.profile ?: it.memberId }
    val members = picked.distinctBy { it.first }.map { (profile, label) ->
        val old = kept[profile]
        if (old?.memberId != null) {
            RoomMemberInput(memberId = old.memberId, profile = old.profile ?: profile, handle = old.handle ?: profile, displayName = old.displayName ?: label)
        } else {
            RoomMemberInput(memberId = profile, profile = profile, handle = profile, displayName = label)
        }
    }
    val pickedProfiles = picked.map { it.first }.toSet()
    val currentProfiles = current.mapNotNull { it.profile ?: it.memberId }.toSet()
    return RoomMemberEdit(
        members = members,
        added = picked.filter { it.first !in currentProfiles }.map { it.second },
        removed = current.filter { (it.profile ?: it.memberId) !in pickedProfiles }.map { it.label },
    )
}

/** A room holds 2 to 6 bots, as a new room does. */
val ROOM_MEMBER_RANGE = 2..6
