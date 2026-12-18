package dev.hermeskotlin.core.chatextras4

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** For me lists (on the device only) and the shareable replay's Safe Share. Invented data only. */
class ChatExtras4StoresTest {
    private var clock = 1_000L

    @Test
    fun forMeKeepsShortOpenStepsPerChatAndSurvivesARestart() = runTest {
        val kv = InMemoryKeyValueStore()
        val tasks = ForMeTasks(kv) { clock++ }
        val chat = forMeChatKey("https://gateway.example", null, "s1")
        val first = tasks.add(chat, "- [ ] **Call** the  fixture bank")!!
        assertEquals("Call the fixture bank", first.text)
        assertNull(tasks.add(chat, "call the fixture bank"), "already open")
        assertNull(tasks.add(chat, "   "))
        tasks.add(chat, "x".repeat(400))!!.also { assertTrue(it.text.length <= ForMeTasks.MAX_TEXT) }
        tasks.toggle(chat, first.id)
        assertFalse(tasks.tasks.value[chat]!!.first().open)
        tasks.clearDone(chat)
        assertEquals(1, tasks.tasks.value[chat]!!.size)
        val reopened = ForMeTasks(kv) { clock++ }
        reopened.load()
        assertEquals(tasks.tasks.value, reopened.tasks.value)
        assertEquals("s1", forMeSessionId(chat))
        assertEquals(1, reopened.tasks.value.openCount())
    }

    @Test
    fun anAgentBatchIsCappedAndAChatKeepsItsNewestFifty() = runTest {
        val tasks = ForMeTasks(InMemoryKeyValueStore()) { clock++ }
        val added = tasks.addAll("c", (1..15).map { "Step $it" }, ForMeTask.BY_AGENT)
        assertEquals(ForMeTasks.MAX_BATCH, added.size)
        assertTrue(added.all { it.by == ForMeTask.BY_AGENT })
        repeat(60) { tasks.add("d", "Item $it") }
        assertEquals(ForMeTasks.MAX_PER_CHAT, tasks.tasks.value["d"]!!.size)
        assertEquals("Item 59", tasks.tasks.value["d"]!!.last().text)
    }

    @Test
    fun aFiledCallIsFiledOnce() = runTest {
        val calls = ForMeFiledCalls(InMemoryKeyValueStore())
        assertTrue(calls.claim("call-1"))
        assertFalse(calls.claim("call-1"))
        assertTrue(calls.filed("call-1"))
        assertFalse(calls.filed("call-2"))
    }

    @Test
    fun candidatesAreListItemsThenShortParagraphsNeverCode() {
        val reply = """
            Here's what's left for you:

            1. Sign in to the fixture portal
            2. **Approve** the invoice
            - [ ] Call Sam at the office

            ```
            rm -rf build
            ```

            Bring your passport on Monday.

            ${"A long explanation. ".repeat(30)}
        """.trimIndent()
        assertEquals(
            listOf("Sign in to the fixture portal", "Approve the invoice", "Call Sam at the office", "Here's what's left for you:", "Bring your passport on Monday."),
            forMeCandidates(reply),
        )
    }

    @Test
    fun safeShareLeavesOutToolDetailReasoningAndSecrets() {
        val messages = listOf(
            ChatMessage.User("u1", "Mail fixture.person@example.com the report from /home/fixture/reports/q3.pdf"),
            ChatMessage.Assistant(
                "a1",
                text = "Done. I used the key sk-proj-ABCDEFGHIJKLMNOPQRSTUV123456 and Bearer abcdefghijklmnopqrstuvwxyz012345.",
                reasoning = "Private chain of thought",
                tools = listOf(ToolActivity("t1", "terminal", summary = "cat /home/fixture/.env", input = "cat /home/fixture/.env", output = "API_TOKEN=supersecretvalue")),
            ),
        )
        val replay = ChatReplays.build("Q3 <report>", "session-123", "fixture-model", messages, safeShare = true)
        val all = ChatReplays.json(replay) + ChatReplays.markdown(replay) + ChatReplays.html(replay)
        for (leak in listOf("fixture.person@example.com", "/home/fixture", "sk-proj-", "abcdefghijklmnopqrstuvwxyz012345", "supersecretvalue", "Private chain", "session-123")) {
            assertFalse(leak in all, "leaked $leak")
        }
        assertTrue("[REDACTED_EMAIL_1]" in all)
        assertTrue("Used terminal." in all)
        assertTrue("Q3 &lt;report&gt;" in ChatReplays.html(replay), "escaped in HTML")
        assertEquals(1, replay.prompts)
        assertEquals(1, replay.toolCalls)
        assertTrue(replay.redactions.total >= 4)
        assertEquals("hermes-replay-q3-report.md", ChatReplays.fileName(replay, "md"))

        val full = ChatReplays.build("Q3", "session-123", null, messages, safeShare = false)
        assertTrue("Private chain of thought" in ChatReplays.markdown(full))
        assertTrue("session-123" in ChatReplays.json(full))
    }
}
