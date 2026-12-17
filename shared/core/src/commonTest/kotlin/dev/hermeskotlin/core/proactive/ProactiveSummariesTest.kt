package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProactiveSummariesTest {
    private val url = GatewayUrl.parse("https://hermes.example.test")
    private val stamp: (Double) -> String = { "t${it.toLong()}" }

    private fun msg(id: Long, role: String, text: String, at: Double = id.toDouble()) =
        SessionMessage(id = id, role = role, content = JsonPrimitive(text), timestamp = at)

    @Test
    fun aRecapIsDueOnlyAfterTheChosenTimeAndNeverOnTheFirstVisit() {
        val hour = 3_600_000L
        assertFalse(ProactiveRecap.isDue(seen = null, now = 10 * hour, afterHours = 1))
        assertFalse(ProactiveRecap.isDue(seen = 0, now = 10 * hour, afterHours = 0))
        assertFalse(ProactiveRecap.isDue(seen = 9 * hour + 1, now = 10 * hour, afterHours = 1))
        assertTrue(ProactiveRecap.isDue(seen = 9 * hour, now = 10 * hour, afterHours = 1))
    }

    @Test
    fun theMaterialKeepsTheNewestLinesAndLeavesOutToolsAndSilentReplies() {
        val rows = listOf(
            msg(1, "user", "Plan the trip"),
            SessionMessage(id = 2, role = "assistant", content = JsonPrimitive("calling"), toolCalls = JsonArray(listOf(JsonPrimitive("x")))),
            msg(3, "tool", "{\"ok\":true}"),
            msg(4, "assistant", "[SILENT]"),
            msg(5, "assistant", "Booked the train."),
        )
        val lines = proactiveLines(rows)
        assertEquals(listOf("Plan the trip", "Booked the train."), lines.map { it.text })
        val material = ProactiveRecap.material(lines, stamp)
        assertEquals("[t1] Owner: Plan the trip\n[t5] Bot: Booked the train.", material.text)
        assertEquals("5", material.mark)
        val long = (1..40L).map { msg(it, if (it % 2 == 0L) "assistant" else "user", "x".repeat(800)) }
        val clipped = ProactiveRecap.material(proactiveLines(long), stamp)
        assertTrue(clipped.text.length <= ProactiveRecap.MATERIAL_CHARS)
        assertTrue(clipped.text.endsWith("x"), "the newest line survives")
        assertTrue(clipped.count < 40)
    }

    @Test
    fun aTidiedSummaryIsOnePlainParagraphAndCardsAreTurnedDown() {
        assertEquals("You were fixing the build. It passes now.", tidyProactiveSummary("**You** were fixing the [build](http://x).\n\nIt passes now.", 700))
        assertNull(tidyProactiveSummary("{\"cards\": []}", 700))
        assertNull(tidyProactiveSummary("   ", 700))
        assertEquals(10, tidyProactiveSummary("a".repeat(50), 10)!!.length)
    }

    @Test
    fun aRecapIsWrittenOncePerStateOfTheChat() = runTest {
        var rows = (1..6L).map { msg(it, if (it % 2 == 0L) "assistant" else "user", "line $it") }
        var asked = 0
        val recaps = ProactiveRecaps(
            ProactiveStore(InMemoryKeyValueStore()),
            messages = { _, _, _, _ -> rows },
            writer = { _, prompt, _ ->
                asked++
                assertTrue("Bot: line 6" in prompt)
                "You were on line six."
            },
            now = { 1000L },
        )
        val model = ProactiveModel(null, null)
        val first = assertIs<ProactiveRecapOutcome.Ready>(recaps.recap(url, null, "s1", "Ada", "today", model, stamp))
        assertTrue(first.fresh)
        val again = assertIs<ProactiveRecapOutcome.Ready>(recaps.recap(url, null, "s1", "Ada", "today", model, stamp))
        assertFalse(again.fresh)
        assertEquals(1, asked)
        rows = rows + msg(7, "user", "line 7")
        recaps.recap(url, null, "s1", "Ada", "today", model, stamp)
        assertEquals(2, asked, "the chat moved on, so it's written again")
        rows = rows.take(3)
        assertIs<ProactiveRecapOutcome.TooShort>(recaps.recap(url, null, "s2", "Ada", "today", model, stamp))
    }

    @Test
    fun aFailedWriteIsAFailureNotAnEmptyRecap() = runTest {
        val recaps = ProactiveRecaps(
            ProactiveStore(InMemoryKeyValueStore()),
            messages = { _, _, _, _ -> (1..6L).map { msg(it, "user", "hi $it") } },
            writer = { _, _, _ -> null },
        )
        assertIs<ProactiveRecapOutcome.Failed>(recaps.recap(url, null, "s1", "Ada", "today", ProactiveModel(null, null), stamp))
    }

    @Test
    fun theOverviewIsWrittenOnlyWhenTheChatsMovedOnAndTheGapPassed() = runTest {
        var now = 100_000_000L
        var count = 2
        var asked = 0
        val overview = ProactiveOverviews(
            ProactiveStore(InMemoryKeyValueStore()),
            chats = { _, profile, _ -> listOf(SessionSummary("c-$profile", title = "Chat", messageCount = count, lastActive = 100_000.0)) },
            messages = { _, _, _, _ -> listOf(msg(1, "user", "check the backups"), msg(2, "assistant", "Backups are fine.")) },
            writer = { _, prompt, _ ->
                asked++
                assertTrue("Waiting on the owner: approve a deploy" in prompt)
                assertTrue("## Ada" in prompt && "## Bob" in prompt)
                "Ada needs you to approve a deploy."
            },
            now = { now },
        )
        val bots = listOf(ProactiveOverviewSource(null, "Ada"), ProactiveOverviewSource("bob", "Bob"))
        suspend fun refresh(pressed: Boolean = false) =
            overview.refresh(url, bots, mapOf("" to listOf("approve a deploy")), 30, "today", ProactiveModel(null, null), null, stamp, pressed)
        assertEquals("Ada needs you to approve a deploy.", refresh()?.text)
        now += 60_000
        refresh()
        assertEquals(1, asked, "within the gap")
        now += 31 * 60_000
        refresh()
        assertEquals(1, asked, "nothing moved")
        count = 3
        refresh()
        assertEquals(2, asked, "a chat moved on")
        count = 4
        now += 61_000
        refresh(pressed = true)
        assertEquals(3, asked, "asked for, after the short gap")
    }

    @Test
    fun theOverviewMaterialLeavesOutQuietBotsAndStopsAtItsLimit() {
        val text = ProactiveOverview.material(
            listOf(ProactiveOverviewBot("Quiet", emptyList()), ProactiveOverviewBot("Ada", listOf("a", "b"), listOf("a question"))),
        )
        assertEquals("## Ada\nWaiting on the owner: a question\na\nb", text)
    }

    @Test
    fun theSummaryModelFallsBackToTheAssistantPanelsThenTheBotsOwn() {
        val base = dev.hermeskotlin.core.settings.AppSettings()
        assertEquals(ProactiveModel(null, null), base.proactiveSummaryModel())
        val panel = base.copy(assistantModel = dev.hermeskotlin.core.settings.AssistantModelChoice("fast", "p"))
        assertEquals(ProactiveModel("fast", "p"), panel.proactiveSummaryModel())
        val own = panel.copy(proactive = ProactiveSettings(summaryModel = "mine", summaryProvider = "q"))
        assertEquals(ProactiveModel("mine", "q"), own.proactiveSummaryModel())
    }

    @Test
    fun chatRefsRoundTrip() {
        assertEquals(null to "s1", proactiveChatOf(proactiveChatRef(null, "s1")))
        assertEquals("bob" to "s:2", proactiveChatOf(proactiveChatRef("bob", "s:2")))
        assertNull(proactiveChatOf("nothing"))
    }
}
