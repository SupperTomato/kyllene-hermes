package dev.hermeskotlin.core.cron

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ops4ChatJobsTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun tool(output: String?, name: String = "cronjob_manage", failed: Boolean = false, running: Boolean = false) =
        ToolActivity(id = "t${output.hashCode()}", name = name, output = output, failed = failed, running = running, completed = !running)

    private fun job(text: String): CronJob = json.decodeFromString(text)

    @Test
    fun createdAndRemovedIdsComeFromTheToolsReply() {
        val made = tool("""{"success":true,"job_id":"a1","name":"Morning brief","next_run_at":"2099-01-01T09:00:00+00:00"}""")
        assertEquals(setOf("a1") to emptySet(), Ops4ChatJobs.fromTool(made))
        val gone = tool("""{"success":true,"message":"removed","removed_job":{"id":"a1","name":"Morning brief"}}""")
        assertEquals(emptySet<String>() to setOf("a1"), Ops4ChatJobs.fromTool(gone))
        // A refused call, one still running, another tool, and a reply cut short but still naming the id.
        assertEquals(emptySet<String>() to emptySet(), Ops4ChatJobs.fromTool(tool("""{"success":false,"job_id":"x"}""")))
        assertEquals(emptySet<String>() to emptySet(), Ops4ChatJobs.fromTool(tool("""{"job_id":"x"}""", running = true)))
        assertEquals(emptySet<String>() to emptySet(), Ops4ChatJobs.fromTool(tool("""{"job_id":"x"}""", name = "terminal")))
        assertEquals(setOf("b2") to emptySet(), Ops4ChatJobs.fromTool(tool("""{"success": true, "job_id": "b2", "job": {"prompt": "…""")))
    }

    @Test
    fun aChatsJobsAreTheOnesItMadeMinusTheOnesItRemoved() {
        val messages = listOf(
            ChatMessage.User("u1", "remind me"),
            ChatMessage.Assistant("r1", tools = listOf(tool("""{"success":true,"job_id":"a1"}"""), tool("""{"success":true,"job_id":"b2"}"""))),
            ChatMessage.Assistant("r2", tools = listOf(tool("""{"success":true,"removed_job":{"id":"a1"}}"""))),
        )
        val (made, removed) = Ops4ChatJobs.fromMessages(messages)
        assertEquals(listOf("a1", "b2"), made)
        assertEquals(setOf("a1"), removed)
    }

    @Test
    fun jobsMatchByLinkOrByTheGatewaysOrigin() {
        val jobs = listOf(
            job("""{"id":"a1","name":"linked"}"""),
            job("""{"id":"c3","name":"from telegram","origin":{"platform":"telegram","chat_id":"chat-9"}}"""),
            job("""{"id":"d4","name":"someone else's"}"""),
        )
        assertEquals(listOf("a1", "c3"), Ops4ChatJobs.jobsFor(jobs, listOf("a1"), setOf("chat-9")).map { it.id })
        assertEquals("chat-9", jobs[1].originChatId)
    }

    @Test
    fun theChipSaysRunningThenFailedThenNextThenEnded() {
        val now = 4_102_444_800.0 // 2100-01-01T00:00:00Z
        val scheduled = job("""{"id":"s","next_run_at":"2100-01-01T03:00:00+00:00"}""")
        val running = job("""{"id":"r","run_claim":{"at":"2099-12-31T23:59:00+00:00","pid":1},"next_run_at":"2100-01-02T00:00:00+00:00"}""")
        val failed = job("""{"id":"f","last_status":"error","last_error":"boom","last_run_at":"2099-12-31T23:00:00+00:00","next_run_at":"2100-01-02T00:00:00+00:00"}""")
        val endedRecently = job("""{"id":"e","state":"completed","enabled":false,"last_run_at":"2099-12-31T22:00:00+00:00"}""")
        val endedLongAgo = job("""{"id":"o","state":"completed","enabled":false,"last_run_at":"2099-12-30T00:00:00+00:00"}""")
        assertEquals(Ops4JobsChipKind.Running, Ops4ChatJobs.chip(listOf(scheduled, failed, running), now)?.kind)
        assertEquals(Ops4JobsChipKind.Failed, Ops4ChatJobs.chip(listOf(scheduled, failed), now)?.kind)
        val next = Ops4ChatJobs.chip(listOf(scheduled, endedRecently), now)
        assertEquals(Ops4JobsChipKind.Scheduled, next?.kind)
        assertEquals(now + 3 * 3600, next?.nextRunEpochSeconds)
        assertEquals(Ops4JobsChipKind.Ended, Ops4ChatJobs.chip(listOf(endedRecently), now)?.kind)
        // Six hours after the last run, an ended job leaves the chip, and with it the chip goes.
        assertNull(Ops4ChatJobs.chip(listOf(endedLongAgo), now))
        // A stale claim from yesterday isn't a run in progress.
        val stale = job("""{"id":"x","run_claim":{"at":"2099-12-30T00:00:00+00:00"}}""")
        assertTrue(!stale.ops4Running(now))
    }

    @Test
    fun linksAreKeptPerChatAndWrittenOnlyOnAChange() = runTest {
        val store = InMemoryKeyValueStore()
        val links = Ops4ChatJobLinks(store)
        assertEquals(listOf("a1"), links.record("chat-1", listOf("a1")))
        assertEquals(listOf("a1", "b2"), links.record("chat-1", listOf("a1", "b2")))
        assertEquals(listOf("b2"), links.record("chat-1", emptyList(), removed = listOf("a1")))
        assertEquals(emptyList(), links.jobsOf("chat-2"))
        // A fresh reader sees what was written.
        assertEquals(listOf("b2"), Ops4ChatJobLinks(store).jobsOf("chat-1"))
        // Unchanged: nothing is written (a value planted in the store survives).
        store.put(Ops4ChatJobLinks.KEY, """{"chat-1":["b2"],"planted":["z"]}""")
        val again = Ops4ChatJobLinks(store)
        again.record("chat-1", listOf("b2"))
        assertTrue("planted" in store.get(Ops4ChatJobLinks.KEY).orEmpty())
    }

    @Test
    fun onlyTheLastChatsAreKept() = runTest {
        val links = Ops4ChatJobLinks(InMemoryKeyValueStore())
        repeat(Ops4ChatJobLinks.MAX_CHATS + 5) { links.record("chat-$it", listOf("j$it")) }
        assertEquals(emptyList(), links.jobsOf("chat-0"))
        assertEquals(listOf("j${Ops4ChatJobLinks.MAX_CHATS + 4}"), links.jobsOf("chat-${Ops4ChatJobLinks.MAX_CHATS + 4}"))
    }
}
