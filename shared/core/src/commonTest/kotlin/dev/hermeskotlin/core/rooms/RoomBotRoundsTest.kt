package dev.hermeskotlin.core.rooms

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.roomBotRounds
import dev.hermeskotlin.core.settings.withRoomBotRounds
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomBotRoundsTest {

    private val members = listOf(
        RoomMember(memberId = "m-ada", profile = "ada", handle = "ada", displayName = "Ada"),
        RoomMember(memberId = "m-bob", profile = "bob", handle = "bob", displayName = "Bob"),
    )

    private fun event(seq: Int, kind: String, id: String = "e$seq", actor: String = "gateway", payload: JsonObject = JsonObject(emptyMap())) =
        RoomEvent("r", seq, id, kind, RoomActor(actor, "x"), payload)

    private fun user(seq: Int, text: String, id: String = "u$seq") =
        event(seq, "message.user", id, "user", buildJsonObject { put("text", text); put("thread_id", "main") })

    private fun bot(seq: Int, member: String, text: String, discussion: String) =
        event(seq, "message.member", actor = "member", payload = buildJsonObject {
            put("member_id", member); put("text", text); put("discussion_event_id", discussion)
        })

    private fun settled(seq: Int, discussion: String, status: String = "settled") =
        event(seq, "room.activity", payload = buildJsonObject { put("status", status); put("discussion_event_id", discussion); put("thread_id", "main") })

    /** Ada asked Bob something and the discussion ended before Bob answered her. */
    private val unanswered = listOf(
        user(1, "Plan the trip"),
        bot(2, "m-ada", "@bob what dates suit you?", "u1"),
        bot(3, "m-bob", "Here are some hotels.", "u1"),
        settled(4, "u1"),
    )

    @Test
    fun aMentionLeftUnansweredGetsOneMarkedFollowUpAddressedToTheTarget() {
        val rounds = RoomBotRounds().apply { liveFrom = 0 }
        val text = assertNotNull(rounds.observe(unanswered, members, maxRounds = 3, halted = false))
        assertTrue(text.startsWith(ROOM_FOLLOW_UP_MARK))
        assertTrue("[bot round 2/3]" in text)
        assertTrue("@bob" in text)
        // The speaker is named without @, so the gateway doesn't wake her too.
        assertTrue("Ada addressed you above" in text && "@ada" !in text, text)
        // Read again (the next poll): the same discussion never posts twice.
        assertNull(rounds.observe(unanswered, members, maxRounds = 3, halted = false))
    }

    @Test
    fun offStoppedOrHistoryPostsNothing() {
        assertNull(RoomBotRounds().apply { liveFrom = 0 }.observe(unanswered, members, maxRounds = ROOM_BOT_ROUNDS_OFF, halted = false))
        assertNull(RoomBotRounds().apply { liveFrom = 0 }.observe(unanswered, members, maxRounds = 3, halted = true))
        // Settled before the room was opened: history.
        assertNull(RoomBotRounds().apply { liveFrom = 4 }.observe(unanswered, members, maxRounds = 3, halted = false))
        // Not read yet at all.
        assertNull(RoomBotRounds().observe(unanswered, members, maxRounds = 3, halted = false))
    }

    @Test
    fun anAnswerBackOrANewerUserMessageEndsTheChain() {
        // Bob answered by naming Ada back, so Bob isn't asked again; Bob's own mention of Ada is the one owed now.
        val answered = unanswered.dropLast(1) + bot(4, "m-bob", "@ada next week works", "u1") + settled(5, "u1")
        val text = assertNotNull(RoomBotRounds().apply { liveFrom = 0 }.observe(answered, members, maxRounds = 3, halted = false))
        assertTrue("@ada \u2014 Bob addressed you above" in text && "@bob" !in text, text)
        val newer = unanswered + user(5, "Actually, never mind")
        assertNull(RoomBotRounds().apply { liveFrom = 0 }.observe(newer, members, maxRounds = 3, halted = false))
    }

    @Test
    fun theChainStopsAtItsRoundCapAndCountsItsRounds() {
        val followUp = ROOM_FOLLOW_UP_MARK + "[bot round 2/2] @bob \u2014 Ada addressed you above: reply to them directly if you have something to add, otherwise reply (pass)."
        val chained = unanswered + user(5, followUp) + bot(6, "m-bob", "@ada fine", "u5") + bot(7, "m-ada", "@bob and you?", "u5") + settled(8, "u5")
        assertEquals(2, roomBotRound(chained))
        assertEquals(1, roomBotRound(unanswered))
        assertEquals(0, roomBotRound(emptyList()))
        assertNull(RoomBotRounds().apply { liveFrom = 0 }.observe(chained, members, maxRounds = 2, halted = false))
        assertNotNull(RoomBotRounds().apply { liveFrom = 0 }.observe(chained, members, maxRounds = 3, halted = false))
    }

    @Test
    fun theBotMessageBudgetEndsTheChain() {
        val chatty = listOf(user(1, "Go")) + (2..11).map { bot(it, if (it % 2 == 0) "m-ada" else "m-bob", "@bob more", "u1") } + settled(12, "u1", "bounded")
        assertNull(RoomBotRounds().apply { liveFrom = 0 }.observe(chatty, members, maxRounds = 5, halted = false))
    }

    @Test
    fun aFollowUpShowsAsANoticeNotTheUsersBubble() {
        val text = ROOM_FOLLOW_UP_MARK + "[bot round 2/3] @bob \u2014 Ada addressed you above: reply to them directly if you have something to add, otherwise reply (pass)."
        val line = roomLine(user(9, text), members) as RoomLine.System
        val note = line.note as RoomsBotsNote.AutoFollowUp
        assertEquals("[bot round 2/3] @bob \u2014 Ada addressed you above", note.summary)
        assertTrue(roomLine(user(10, "hello"), members) is RoomLine.Message)
    }

    @Test
    fun memberChangesSettingsAndLimitsAreNotices() {
        val changed = event(1, "room.members_changed", actor = "system", payload = buildJsonObject {
            put("previous_members", buildJsonArray { add(buildJsonObject { put("member_id", "m-ada"); put("display_name", "Ada") }) })
            put("members", buildJsonArray { add(buildJsonObject { put("member_id", "m-cy"); put("display_name", "Cy") }) })
        })
        assertEquals(RoomsBotsNote.MembersChanged(listOf("Cy"), listOf("Ada")), (roomLine(changed, members) as RoomLine.System).note)
        val unavailable = event(2, "member.unavailable", payload = buildJsonObject { put("error", "Members could not be woken") })
        assertEquals(RoomsBotsNote.MemberUnavailable(null, "Members could not be woken"), (roomLine(unavailable, members) as RoomLine.System).note)
        val context = event(3, "room.context_set", actor = "system", payload = buildJsonObject { put("routing", "lead"); put("lead_member_id", "m-bob") })
        assertEquals(RoomsBotsNote.SettingsChanged("lead", "Bob"), (roomLine(context, members) as RoomLine.System).note)
        assertEquals(RoomsBotsNote.RoundLimit, (roomLine(settled(4, "u1", "bounded"), members) as RoomLine.System).note)
        // A discussion that simply settled is machinery.
        assertNull(roomLine(settled(5, "u1"), members))
        val routed = event(6, "room.routed", payload = buildJsonObject { put("member_ids", buildJsonArray { add(JsonPrimitive("m-ada")) }) })
        assertEquals(RoomsBotsNote.Routed(listOf("Ada")), (roomLine(routed, members) as RoomLine.System).note)
    }

    @Test
    fun continueIsOfferedOnlyForTheNewestDiscussionPausedAtItsCap() {
        val bounded = listOf(user(1, "Go"), bot(2, "m-ada", "hi", "u1"), settled(3, "u1", "bounded"))
        assertEquals("u1", roomPausedDiscussion(bounded))
        assertNull(roomPausedDiscussion(bounded.dropLast(1) + settled(3, "u1")))
        assertNull(roomPausedDiscussion(bounded + event(4, "room.continued", payload = buildJsonObject { put("discussion_event_id", "u1") })))
        assertNull(roomPausedDiscussion(bounded + user(4, "Next")))
        assertNull(roomPausedDiscussion(bounded + event(4, "room.stop_requested")))
    }

    @Test
    fun aMemberEditKeepsIdsOfThoseWhoStayAndSaysWhoComesAndGoes() {
        val edit = roomMemberEdit(members, listOf("bob" to "Bob", "cy" to "Cy"))
        assertEquals(listOf("m-bob", "cy"), edit.members.map { it.memberId })
        assertEquals(listOf("Cy"), edit.added)
        assertEquals(listOf("Ada"), edit.removed)
        assertTrue(edit.changes)
        assertTrue(!roomMemberEdit(members, listOf("ada" to "Ada", "bob" to "Bob")).changes)
    }

    @Test
    fun botRoundsAreKeptPerRoomAndOffIsTheDefault() {
        val settings = AppSettings()
        assertEquals(ROOM_BOT_ROUNDS_OFF, settings.roomBotRounds("https://gw", "r"))
        val three = settings.withRoomBotRounds("https://gw", "r", 3)
        assertEquals(3, three.roomBotRounds("https://gw", "r"))
        assertEquals(ROOM_BOT_ROUNDS_OFF, three.roomBotRounds("https://other", "r"))
        assertEquals(emptyMap(), three.withRoomBotRounds("https://gw", "r", 1).roomsBots.roomBotRounds)
        assertEquals(5, settings.withRoomBotRounds("https://gw", "r", 99).roomBotRounds("https://gw", "r"))
    }
}
