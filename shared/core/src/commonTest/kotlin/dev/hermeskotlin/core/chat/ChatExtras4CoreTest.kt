package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** chatextras4's core pieces that hang off the chat: suggestions, pulling a chat here, receipts, cut-short turns. */
class ChatExtras4CoreTest {
    private fun obj(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })

    // ── prompt.suggestion ────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun aSuggestionCountsOnlyForTheNewestFinishedTurn() {
        var track = PromptSuggestionTrack()
            .track("message.start", obj("turn_id" to "t1"))
            .track("prompt.suggestion", obj("text" to "Too early", "turn_id" to "t1"))
        assertNull(track.text, "before message.complete")
        track = track.track("message.complete", null)
            .track("prompt.suggestion", obj("text" to "Old turn", "turn_id" to "t0"))
        assertNull(track.text, "another turn's")
        track = track.track("prompt.suggestion", obj("text" to "  Show me the diff  ", "turn_id" to "t1"))
        assertEquals("Show me the diff", track.offered(hasDraft = false, busy = false, blocked = false))
        assertNull(track.offered(hasDraft = true, busy = false, blocked = false))
        assertNull(track.offered(hasDraft = false, busy = true, blocked = false))
        assertNull(track.dismiss().offered(hasDraft = false, busy = false, blocked = false))
        // The next turn clears it.
        assertNull(track.track("message.start", obj("turn_id" to "t2")).text)
    }

    @Test
    fun aMalformedSuggestionLeavesTheChatAsItWas() {
        val state = ChatState().withPromptSuggestion("message.start", obj("turn_id" to "t1"))
            .withPromptSuggestion("message.complete", null)
        val same = state.withPromptSuggestion("prompt.suggestion", buildJsonObject { put("text", 3); put("turn_id", "t1") })
        assertNull(same.promptSuggestion.text)
        val long = state.withPromptSuggestion("prompt.suggestion", obj("text" to "x".repeat(5_000), "turn_id" to "t1"))
        assertEquals(PromptSuggestionTrack.MAX_CHARS, long.promptSuggestion.text?.length)
    }

    // ── session.takeover ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun takeoverAnswersAndRefusalsAreRead() {
        assertEquals(TakeoverOutcome.Pulled("desktop", already = false), takeoverResult(obj("status" to "pulled", "holder_surface" to "desktop"), dryRun = false))
        assertEquals(TakeoverOutcome.Pulled(null, already = true), takeoverResult(obj("status" to "already"), dryRun = false))
        assertEquals(
            TakeoverOutcome.Available("tui", busy = true),
            takeoverResult(buildJsonObject { put("status", "available"); put("holder_surface", "tui"); put("busy", true) }, dryRun = true),
        )
        assertEquals(TakeoverOutcome.Unsupported, takeoverRefusal(-32601, null, "unknown method", null))
        assertEquals(TakeoverOutcome.Busy("desktop"), takeoverRefusal(4090, "TAKEOVER_BUSY", "busy", "desktop"))
        assertEquals(TakeoverOutcome.Raced, takeoverRefusal(4090, "TAKEOVER_RACED", "raced", null))
        assertEquals(TakeoverOutcome.Elsewhere(null), takeoverRefusal(4090, "TAKEOVER_FOREIGN", "foreign", null))
        assertEquals(TakeoverOutcome.AtCapacity, takeoverRefusal(4090, "MAX_CONCURRENT_SESSIONS", "cap", null))
        assertEquals(TakeoverOutcome.Failed("First line"), takeoverRefusal(4000, "OTHER", "First line\nsecond", null))
    }

    @Test
    fun beingTakenOverRaisesOneNotice() {
        val once = ChatState().withTakenOver("session.taken_over", obj("by_surface" to "desktop"))
        val twice = once.withTakenOver("session.taken_over", obj("by_surface" to "mobile"))
        val notices = twice.notices.filter { it.key == TAKEN_OVER_NOTICE_KEY }
        assertEquals(1, notices.size)
        assertTrue("a phone" in notices.single().text)
        assertEquals(once, once.withTakenOver("message.delta", null))
    }

    // ── receipts ─────────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun receiptsReadHermesToolResults() {
        val job = toolReceipt(
            "cronjob_manage", """{"action":"create","name":"Morning brief"}""",
            """{"success":true,"gateway_running":false,"job":{"job_id":"a1b2","name":"Morning brief","schedule":"0 7 * * *","next_run_at":"2026-12-19T07:00:00+00:00","deliver":["origin"]}}""",
        )
        assertEquals(ToolReceipt.Job("create", "a1b2", "Morning brief", "0 7 * * *", "2026-12-19T07:00:00+00:00", listOf("origin"), paused = false, offline = true), job)
        val removed = toolReceipt("cronjob_manage", """{"action":"remove","job_id":"a1b2"}""", """{"success":true,"removed_job":{"id":"a1b2","name":"Morning brief"}}""")
        assertIs<ToolReceipt.Job>(removed)
        assertNull(removed.next)
        val task = toolReceipt("kanban_create", """{"title":"Book the venue","assignee":"ops"}""", """{"ok":true,"task_id":"t_9","status":"todo","gated":true,"gated_by":"t_8"}""")
        assertEquals(ToolReceipt.Task("t_9", null, "Book the venue", "ops", "todo", "t_8"), task)
        val memory = toolReceipt("memory", """{"action":"add","target":"user","content":"Likes tea"}""", """{"success":true,"done":true,"target":"user"}""")
        assertEquals(ToolReceipt.Memory(user = true, actions = mapOf("add" to 1), pending = false, unchanged = false), memory)
        val staged = toolReceipt("memory", """{"action":"replace","target":"memory"}""", """{"success":true,"staged":true,"pending_id":"p1","target":"memory"}""")
        assertEquals(true, (staged as ToolReceipt.Memory).pending)
        val forMe = toolReceipt(FOR_ME_TOOL, null, """{"ok":true,"filed":["Call the bank"," ","Sign the form"]}""")
        assertEquals(ToolReceipt.ForMe(listOf("Call the bank", "Sign the form")), forMe)
    }

    @Test
    fun anOddResultKeepsThePlainToolLine() {
        assertNull(toolReceipt("terminal", "{}", """{"success":true}"""))
        assertNull(toolReceipt("cronjob_manage", """{"action":"create"}""", """{"success":false,"error":"bad cron"}"""))
        assertNull(toolReceipt("cronjob_manage", """{"action":"create"}""", "not json"))
        assertNull(toolReceipt("kanban_create", """{"title":"x"}""", """{"ok":true,"task_id":"../../etc"}"""))
        assertNull(toolReceipt("memory", """{"action":"wipe","target":"user"}""", """{"success":true,"done":true}"""))
        assertNull(toolReceipt(FOR_ME_TOOL, null, """{"ok":false,"error":"items"}"""))
    }

    // ── cut-short turns ──────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun cutShortTurnsAreFoundByCodeOrByHermessWords() {
        val truncated = ChatMessage.Assistant("a", text = "Half an answer", outcome = TurnOutcome.Error, failureCode = "truncated")
        assertEquals(CutShort.Truncated, dev.hermeskotlin.core.chatextras4.CutShorts.of(truncated))
        val steps = ChatMessage.Assistant(
            "b", text = "I ran out of steps for this turn (90 tool calls) before finishing. Say continue to pick it up.",
            outcome = TurnOutcome.Complete,
        )
        assertEquals(CutShort.OutOfSteps, dev.hermeskotlin.core.chatextras4.CutShorts.of(steps))
        assertNull(dev.hermeskotlin.core.chatextras4.CutShorts.of(truncated.copy(outcome = TurnOutcome.Interrupted)))
        assertNull(dev.hermeskotlin.core.chatextras4.CutShorts.of(truncated.copy(streaming = true)))
        assertNull(dev.hermeskotlin.core.chatextras4.CutShorts.of(ChatMessage.Assistant("c", text = "Done.", outcome = TurnOutcome.Complete)))
    }
}

private typealias CutShort = dev.hermeskotlin.core.chatextras4.CutShort
