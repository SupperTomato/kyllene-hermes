package dev.hermeskotlin.core.rooms

/**
 * Bot-to-bot follow-up rounds in hosted rooms (the app's side of "Max bot rounds").
 *
 * The gateway runs one bounded discussion per user message. After its first round it only wakes a member another
 * bot @mentioned that hasn't spoken since; a peer that already spoke later in the same round counts as answered, so
 * "@a asks @b" often ends the discussion without b ever replying to a. When a discussion settles (`room.activity`
 * `settled` or `bounded`) with a bot's mention another bot never answered (no later message from the target naming
 * the speaker back), this works out a clearly marked follow-up message addressed only to the target(s). Each
 * follow-up is one more round, and one more paid turn per bot it names: the chain stops at the room's max rounds
 * (the user's own message is round 1, so 1 is off), at [ROOM_MAX_BOT_MESSAGES_PER_SEND] bot messages, when the user
 * pressed Stop, or when the user sends something new. Only discussions that settle while the room is open count:
 * history never starts one. After hermesjr's BotChain (MIT, github.com/jimskin03/hermesjr).
 */
class RoomBotRounds {
    /** The log seq the room was read through when it opened; a discussion settled at or before it is history. */
    var liveFrom: Int = -1

    /** Discussions already looked at, so a re-read of the log never posts a second follow-up for one. */
    private val handled = mutableSetOf<String>()

    /**
     * The follow-up to post for the newest discussion that settled in [events] (the open room's whole read log),
     * or null. [maxRounds] is the room's cap (1 = off); [halted] is true after Stop until the user sends again.
     */
    fun observe(events: List<RoomEvent>, members: List<RoomMember>, maxRounds: Int, halted: Boolean): String? {
        if (liveFrom < 0) return null
        var result: String? = null
        for (event in events.sortedBy { it.seq }) {
            if (event.kind != "room.activity" || event.seq <= liveFrom) continue
            val discussion = event.payload.payloadText("discussion_event_id")?.takeIf { it.isNotBlank() } ?: continue
            if (event.payload.payloadText("status") !in SETTLED || discussion in handled) continue
            // Stopped: the discussion is done with, also once the stop is lifted.
            handled += discussion
            if (halted || maxRounds <= ROOM_BOT_ROUNDS_OFF) continue
            result = roomFollowUpFor(events, discussion, members, maxRounds) ?: result
        }
        return result
    }

    private companion object {
        val SETTLED = setOf("settled", "bounded")
    }
}

/** The mark a follow-up this app posted starts with; the transcript shows such a message as a notice. */
const val ROOM_FOLLOW_UP_MARK = "\u21AA "

/** The bot messages one message of the user's may lead to, follow-ups included (Hermes Desktop's group-chat budget). */
const val ROOM_MAX_BOT_MESSAGES_PER_SEND = 10

/** Max bot rounds 1: only the gateway's own discussion, no follow-ups (the default). */
const val ROOM_BOT_ROUNDS_OFF = 1

/** The caps a room offers. Each round past the first is one more paid turn for each bot it names. */
val ROOM_BOT_ROUNDS_CHOICES = listOf(1, 2, 3, 4, 5)

/** Whether [text] is a follow-up this app (or hermesjr) posted rather than the user's own words. */
fun isRoomFollowUp(text: String?): Boolean = text?.startsWith(ROOM_FOLLOW_UP_MARK) == true

/** A follow-up's notice text: who was asked to answer whom, without the mark and the instructions to the bots. */
fun roomFollowUpSummary(text: String): String =
    text.removePrefix(ROOM_FOLLOW_UP_MARK).substringBefore(": reply").trim().take(FOLLOW_UP_SUMMARY_CHARS)

/**
 * The round the newest user message's chain has reached: 1 for the user's own message, one more for each follow-up
 * posted after it; 0 when the room has no user message yet.
 */
fun roomBotRound(events: List<RoomEvent>): Int {
    val users = events.filter { it.kind == "message.user" }.sortedBy { it.seq }
    if (users.isEmpty()) return 0
    var start = users.lastIndex
    while (start > 0 && isRoomFollowUp(users[start].messageText)) start--
    return users.size - start
}

/**
 * The follow-up for [discussion], if it is the newest user message's, the chain has rounds left under [maxRounds]
 * and bot messages left under the budget, and some bot named another that never answered it.
 */
internal fun roomFollowUpFor(events: List<RoomEvent>, discussion: String, members: List<RoomMember>, maxRounds: Int): String? {
    val users = events.filter { it.kind == "message.user" }.sortedBy { it.seq }
    val index = users.indexOfLast { it.eventId == discussion }
    // A newer user message took over: its own discussion decides.
    if (index < 0 || index != users.lastIndex) return null
    var start = index
    while (start > 0 && isRoomFollowUp(users[start].messageText)) start--
    val round = index - start + 1
    if (round >= maxRounds) return null
    val chain = users.subList(start, index + 1).map { it.eventId }.toSet()
    val replies = events.filter { it.kind == "message.member" }.sortedBy { it.seq }
    val spent = replies.count { it.payload.payloadText("discussion_event_id") in chain }
    if (spent >= ROOM_MAX_BOT_MESSAGES_PER_SEND) return null
    val messages = replies.filter { it.payload.payloadText("discussion_event_id") == discussion }
    val byHandle = members.mapNotNull { member -> member.mentionName()?.let { it.lowercase() to member } }.toMap()
    // Target member id -> the names of the bots that addressed it, in the order they did.
    val owed = linkedMapOf<String, LinkedHashSet<String>>()
    messages.forEachIndexed { at, message ->
        val speakerId = message.memberIdOf() ?: return@forEachIndexed
        val speaker = members.firstOrNull { it.memberId == speakerId } ?: return@forEachIndexed
        for (target in mentioned(message.messageText.orEmpty(), byHandle)) {
            if (target.memberId == speaker.memberId) continue
            val answered = messages.drop(at + 1).any { later ->
                later.memberIdOf() == target.memberId && mentioned(later.messageText.orEmpty(), byHandle).any { it.memberId == speaker.memberId }
            }
            if (!answered) owed.getOrPut(target.memberId ?: continue) { linkedSetOf() } += speaker.label
        }
    }
    if (owed.isEmpty()) return null
    val parts = owed.mapNotNull { (targetId, speakers) ->
        val handle = members.firstOrNull { it.memberId == targetId }?.mentionName() ?: return@mapNotNull null
        // The speakers are named without "@": the gateway wakes every @handle a user message names.
        "@$handle \u2014 ${speakers.joinToString(" and ")} addressed you above"
    }
    if (parts.isEmpty()) return null
    return ROOM_FOLLOW_UP_MARK + "[bot round ${round + 1}/$maxRounds] " + parts.joinToString("; ") +
        ": reply to them directly if you have something to add, otherwise reply (pass)."
}

/** The name a member is @mentioned by: its handle, else its profile. */
private fun RoomMember.mentionName(): String? = handle?.takeIf { it.isNotBlank() } ?: profile?.takeIf { it.isNotBlank() }

private fun RoomEvent.memberIdOf(): String? =
    payload.payloadText("member_id")?.takeIf { it.isNotBlank() } ?: actor.id.takeIf { actor.kind == "member" && it.isNotBlank() }

private val MENTION = Regex("@([A-Za-z0-9][A-Za-z0-9._:-]*)")

private fun mentioned(text: String, byHandle: Map<String, RoomMember>): List<RoomMember> =
    MENTION.findAll(text).mapNotNull { match ->
        val raw = match.groupValues[1].lowercase()
        byHandle[raw] ?: byHandle[raw.trimEnd('.', ':', '-', '_')]
    }.distinct().toList()

private const val FOLLOW_UP_SUMMARY_CHARS = 200
