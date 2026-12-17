package dev.hermeskotlin.core.magpie

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.sessions.SessionTotals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatsReplyTest {

    private val sample = """
        {
          "schema": 1, "fetched_at": "2026-01-02T03:04:05+00:00", "errors": [], "days": 7,
          "chats": [
            {"id": "chat-a", "title": "Plan the trip", "source": "local", "openable": true,
             "started_at": "2026-01-01T10:00:00+00:00", "last_at": "2026-01-02T02:00:00+00:00", "subagents": 2,
             "matched": true, "estimate": false, "cost": 0.42, "cost_source": "magpie", "requests": 12, "errors": 1,
             "tokens": {"fresh": 1000, "cached": 5000, "cache_write": 200, "output": 300},
             "models": [{"name": "Model A", "requests": 9, "cost": 0.4}, {"name": "group/model-b", "requests": 3, "cost": 0.02}],
             "activity": [[3, 4, 0.1, 0], [90, 8, 0.32, 1]]},
            {"id": "chat-b", "title": "", "source": "oneshot", "openable": false,
             "started_at": "2026-01-01T09:00:00+00:00", "last_at": "2026-01-01T09:05:00+00:00", "subagents": 0,
             "matched": false, "estimate": true, "cost": null, "cost_source": "none", "requests": 3, "errors": null,
             "tokens": {"fresh": 50, "cached": 0, "cache_write": 0, "output": 20},
             "models": [{"name": "model-a", "requests": 0, "cost": null}], "activity": []},
            {"id": "chat-c", "title": "Odd", "source": "tool", "matched": true, "cost": "0.9", "cost_source": "price",
             "requests": "4", "tokens": {"fresh": 1}, "models": [{"name": "model-c", "requests": 4, "cost": 0.9}],
             "activity": [[5, 2]]}
          ],
          "totals": {"chats": 3, "matched": 2, "estimated": 1, "requests": 16, "tokens": 6501, "cost": 1.32, "estimated_cost": 0, "errors": 1},
          "truncated": false, "filter": "the key's own requests",
          "unmatched": {"requests": 5, "cost": 0.05, "no_session": 4, "other_session": 1},
          "day_start": "2026-01-01T03:04:05+00:00", "activity_slot_s": 900
        }
    """.trimIndent()

    private fun reply(): ChatsReply = MagpieApi.parseReply(sample).decodeMagpie()

    @Test
    fun decodesTheReply() {
        val reply = reply()
        assertEquals(7, reply.days)
        assertEquals(3, reply.chats.size)
        assertEquals(900, reply.activitySlotSeconds)
        assertEquals(4, reply.unmatched.noSession)
        assertEquals(1.32, reply.totals.cost)
        val a = reply.chats[0]
        assertEquals(ChatsCostSource.Magpie, a.kind)
        assertEquals(6500L, a.tokens.total)
        assertEquals(1L, a.errors)
        assertEquals(listOf(ChatsSlot(3, 4, 0.1, 0), ChatsSlot(90, 8, 0.32, 1)), a.slots)
        val b = reply.chats[1]
        assertNull(b.cost)
        assertNull(b.errors)
        assertEquals(ChatsCostSource.None, b.kind)
        assertTrue(b.estimate)
    }

    @Test
    fun toleratesQuotedNumbersAndShortCells() {
        val c = reply().chats[2]
        assertEquals(0.9, c.cost)
        assertEquals(4L, c.requests)
        assertEquals(ChatsCostSource.Price, c.kind)
        assertEquals(listOf(ChatsSlot(5, 2, 0.0, 0)), c.slots)
        assertEquals(1L, c.tokens.total)
    }

    @Test
    fun anEmptyReplyDecodesToDefaults() {
        val reply: ChatsReply = MagpieApi.parseReply("""{"errors": ["chats: boom"], "chats": [], "totals": {}, "unmatched": {}}""").decodeMagpie()
        assertTrue(reply.chats.isEmpty())
        assertEquals(0, reply.totals.chats)
        assertEquals(30, reply.days)
    }

    @Test
    fun sortsByCostTokensRequestsAndRecency() {
        val chats = reply().chats
        assertEquals(listOf("chat-c", "chat-a", "chat-b"), chatsSorted(chats, ChatsSort.Cost).map { it.id })
        assertEquals(listOf("chat-a", "chat-b", "chat-c"), chatsSorted(chats, ChatsSort.Tokens).map { it.id })
        assertEquals(listOf("chat-a", "chat-c", "chat-b"), chatsSorted(chats, ChatsSort.Requests).map { it.id })
        assertEquals(listOf("chat-a", "chat-b", "chat-c"), chatsSorted(chats, ChatsSort.Recent).map { it.id })
    }

    @Test
    fun sumsModelsAcrossChatsUnderOneName() {
        val totals = chatsModelTotals(reply().chats)
        assertEquals(listOf("model-c", "Model A", "group/model-b"), totals.map { it.name })
        val a = totals.single { it.name == "Model A" }
        // "Model A" and "model-a" are one model; the display name wins.
        assertEquals(2, a.chats)
        assertEquals(9L, a.requests)
        assertEquals("model-b", chatsModelName("group/model-b"))
        assertEquals(chatsModelKey("Model A"), chatsModelKey("group/model-a"))
    }

    @Test
    fun matchesTheOpenChatByItsOwnIdFirst() {
        val reply = reply()
        val exact = reply.chatsMatch(listOf("chat-b", "chat-a"))
        assertEquals("chat-b", exact?.chat?.id)
        assertEquals(true, exact?.exact)
    }

    @Test
    fun matchesAContinuedChatByAnEarlierId() {
        val reply = reply()
        val match = reply.chatsMatch(listOf("chat-z", "", "chat-a"))
        assertEquals("chat-a", match?.chat?.id)
        assertFalse(match!!.exact)
        assertNull(reply.chatsMatch(listOf("chat-z", "chat-y")))
        assertNull(reply.chatsMatch(emptyList()))
    }

    @Test
    fun aSessionRowListsItsEarlierIds() {
        val totals = HermesJson.decodeFromString(
            SessionTotals.serializer(),
            """{"input_tokens": 5, "parent_session_id": "seg-2", "_lineage_root_id": "seg-1", "_lineage_ids": ["seg-1", "seg-2", "seg-3"]}""",
        )
        assertEquals(listOf("seg-1", "seg-2"), totals.earlierIds("seg-3"))
        assertEquals(emptyList(), SessionTotals().earlierIds("seg-3"))
        // Matching with them finds the chat under its first session's id.
        val reply = ChatsReply(chats = listOf(ChatsChat(id = "seg-1", title = "Continued")))
        val match = reply.chatsMatch(listOf("seg-3") + totals.earlierIds("seg-3"))
        assertEquals("seg-1", match?.chat?.id)
        assertFalse(match!!.exact)
    }
}
