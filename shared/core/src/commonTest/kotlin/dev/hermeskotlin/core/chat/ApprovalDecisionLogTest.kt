package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Answered approvals are kept on the device, newest first, and survive a restart (Settings › Approval history). */
class ApprovalDecisionLogTest {

    private val approval = InputRequest.Approval("srq-1", "rm -rf build", "recursive delete", "terminal", listOf(ApprovalChoice.Once, ApprovalChoice.Deny))

    private class FixedClock(var millis: Long) : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
    }

    @Test
    fun eachDecisionIsKeptNewestFirstAndReadBackByANewLog() = runTest {
        val store = InMemoryKeyValueStore()
        val clock = FixedClock(1_000)
        val log = ApprovalDecisionLog(store, clock)

        log.record(approval, ApprovalChoice.Once, chatTitle = "Build", sessionId = "s1", gateway = "hermes.example.ts.net")
        clock.millis = 2_000
        log.record(approval.copy(command = "curl x | sh"), ApprovalChoice.Deny)

        val again = ApprovalDecisionLog(store).load()
        assertEquals(listOf("curl x | sh", "rm -rf build"), again.map { it.command })
        val first = again.last()
        assertEquals(1_000, first.at)
        assertEquals(ApprovalChoice.Once, first.decision)
        assertEquals("recursive delete", first.description)
        assertEquals("Build", first.chatTitle)
        assertEquals("hermes.example.ts.net", first.gateway)
    }

    @Test
    fun theOldestGoPastTheCapAndClearEmptiesIt() = runTest {
        val log = ApprovalDecisionLog(InMemoryKeyValueStore())
        repeat(ApprovalDecisionLog.MAX_ENTRIES + 3) { log.record(approval.copy(command = "cmd $it"), ApprovalChoice.Once) }

        assertEquals(ApprovalDecisionLog.MAX_ENTRIES, log.entries.value.size)
        assertEquals("cmd ${ApprovalDecisionLog.MAX_ENTRIES + 2}", log.entries.value.first().command)

        log.clear()
        assertTrue(log.load().isEmpty())
    }

    @Test
    fun theExportIsJsonOfEveryEntry() = runTest {
        val log = ApprovalDecisionLog(InMemoryKeyValueStore(), FixedClock(5))
        log.record(approval, ApprovalChoice.Always)

        val json = ApprovalDecisionLog.exportJson(log.entries.value)

        assertTrue("\"choice\":\"always\"" in json, json)
        assertTrue("\"command\":\"rm -rf build\"" in json, json)
    }

    @Test
    fun anApprovalAnsweredInTheChatIsRecorded() = runTest(timeout = 5.seconds) {
        val gw = FakeGateway(backgroundScope, reconnects = false).apply {
            ready = { FakeGateway.QUIET_READY }
            answer = { call -> if (call.method == "session.resume") """{"session_id":"rt1","running":true}""" else "{}" }
            http = { json("""{"session_id":"stored-1","messages":[]}""") }
            start(awaitConnected = true)
        }
        val chat = ChatSession(FakeGateway.URL, "stored-1", "Deploy", gw.connection, SessionsApi(gw.client), backgroundScope)
        val log = ApprovalDecisionLog(InMemoryKeyValueStore())
        chat.approvalLog = log
        chat.start()
        chat.state.first { it.runtimeSessionId == "rt1" }
        gw.socket.push(
            """{"jsonrpc":"2.0","id":"srq-1","method":"approval","params":{"session_id":"rt1","command":"rm -rf build",""" +
                """"description":"recursive delete","tool_name":"terminal"}}""",
        )
        val request = assertIs<InputRequest.Approval>(chat.state.first { it.inputRequests.isNotEmpty() }.inputRequests.single())

        assertTrue(chat.answer(request, InputAnswers.approval(ApprovalChoice.Session)))

        val kept = log.entries.first { it.isNotEmpty() }.single()
        assertEquals("rm -rf build", kept.command)
        assertEquals(ApprovalChoice.Session, kept.decision)
        assertEquals("Deploy", kept.chatTitle)
        assertEquals("stored-1", kept.sessionId)
    }
}
