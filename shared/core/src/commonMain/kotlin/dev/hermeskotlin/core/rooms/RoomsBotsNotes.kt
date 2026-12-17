package dev.hermeskotlin.core.rooms

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * The room log's lines that member changes, room settings, Continue and this app's follow-ups write (rooms-bots,
 * round 3), as notices between the messages. The screen puts each into words.
 */
sealed interface RoomsBotsNote : RoomNote {
    /** A follow-up this app posted so a bot answers another: [summary] says who was asked ([roomFollowUpSummary]). */
    data class AutoFollowUp(val summary: String) : RoomsBotsNote

    /** The roster changed: who came in and who left, by name. */
    data class MembersChanged(val added: List<String>, val removed: List<String>) : RoomsBotsNote

    /** A member couldn't take its turn; [member] null when the log doesn't name one, [error] the gateway's words. */
    data class MemberUnavailable(val member: String?, val error: String?) : RoomsBotsNote

    /** The room's purpose, notes or who answers changed; [routing] and [lead] as they are now. */
    data class SettingsChanged(val routing: String, val lead: String?) : RoomsBotsNote

    /** The discussion hit its round or message limit: Continue gives it one more budget. */
    data object RoundLimit : RoomsBotsNote

    /** The user's Continue gave a paused discussion one more budget. */
    data object Continued : RoomsBotsNote

    /** Automatic routing picked who answers: [members] by name, or everyone when empty. */
    data class Routed(val members: List<String>) : RoomsBotsNote
}

/**
 * The transcript line for one of this area's events, or null when [event] isn't one of them (the rest of
 * [roomLine] decides it then). A follow-up the app posted is a notice, never the user's own bubble.
 */
internal fun roomsBotsLine(event: RoomEvent, members: List<RoomMember>): RoomLine? {
    fun name(memberId: String?): String? = members.firstOrNull { it.memberId == memberId }?.label
    val payload = event.payload
    val note: RoomsBotsNote = when (event.kind) {
        "message.user" -> event.messageText?.takeIf(::isRoomFollowUp)?.let { RoomsBotsNote.AutoFollowUp(roomFollowUpSummary(it)) }
        "room.members_changed" -> {
            val before = payload.roster("previous_members")
            val after = payload.roster("members")
            val beforeIds = before.mapNotNull { it.memberId }.toSet()
            val afterIds = after.mapNotNull { it.memberId }.toSet()
            RoomsBotsNote.MembersChanged(
                added = after.filter { it.memberId !in beforeIds }.map { it.label },
                removed = before.filter { it.memberId !in afterIds }.map { it.label },
            )
        }
        "member.unavailable" -> RoomsBotsNote.MemberUnavailable(
            name(payload.payloadText("member_id")),
            payload.payloadText("error")?.takeIf { it.isNotBlank() },
        )
        "room.context_set" -> {
            val routing = payload.payloadText("routing")?.takeIf { it.isNotBlank() } ?: RoomRouting.EVERYONE
            RoomsBotsNote.SettingsChanged(routing, payload.payloadText("lead_member_id")?.takeIf { it.isNotBlank() }?.let { name(it) ?: it })
        }
        "room.activity" -> RoomsBotsNote.RoundLimit.takeIf { payload.payloadText("status") == "bounded" }
        "room.continued" -> RoomsBotsNote.Continued
        "room.routed" -> RoomsBotsNote.Routed(
            (payload["member_ids"] as? JsonArray).orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                .map { id -> name(id) ?: id },
        )
        else -> null
    } ?: return null
    return RoomLine.System(event.seq, note)
}

private fun JsonObject.roster(key: String): List<RoomMember> = (this[key] as? JsonArray).orEmpty().mapNotNull { row ->
    val obj = row as? JsonObject ?: return@mapNotNull null
    RoomMember(
        memberId = obj.payloadText("member_id"),
        profile = obj.payloadText("profile"),
        handle = obj.payloadText("handle"),
        displayName = obj.payloadText("display_name"),
    )
}

/**
 * The discussion paused at its cap that Continue would carry on: the newest user message's, when its last
 * `room.activity` is `bounded` and no `room.continued` came after it. Null otherwise.
 */
fun roomPausedDiscussion(events: List<RoomEvent>): String? {
    val asked = events.filter { it.kind == "message.user" }.maxByOrNull { it.seq } ?: return null
    val about = events.filter { it.payload.payloadText("discussion_event_id") == asked.eventId }.sortedBy { it.seq }
    val bounded = about.lastOrNull { it.kind == "room.activity" } ?: return null
    if (bounded.payload.payloadText("status") != "bounded") return null
    if (about.any { it.kind == "room.continued" && it.seq > bounded.seq }) return null
    // A newer stop ends it as well: nothing to continue.
    if (events.any { it.kind == "room.stop_requested" && it.seq > bounded.seq }) return null
    return asked.eventId
}

/** The routing modes `groups.context` takes. */
object RoomRouting {
    const val EVERYONE = "everyone"
    const val LEAD = "lead"
    const val AUTO = "auto"

    /** What a gateway that doesn't list its modes takes (`auto` is newer). */
    val LEGACY = listOf(EVERYONE, LEAD)
}
