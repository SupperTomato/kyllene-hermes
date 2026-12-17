package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ClarifyQuestion
import dev.hermeskotlin.core.chat.InputRequest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Approvals3VoiceTriageTest {
    private class FakeRequests(val items: MutableList<Approvals3Waiting>) : Approvals3Requests(null, null) {
        val answered = mutableListOf<Pair<String, JsonObject>>()
        override fun waiting() = items.toList()
        override suspend fun answer(requestId: String, result: JsonObject): Boolean {
            answered += requestId to result
            items.removeAll { it.request.id == requestId }
            return true
        }
    }

    private val approval = Approvals3Waiting(
        "chat-1", "Build bot",
        InputRequest.Approval("a1", "rm -rf build", "recursive delete", null, listOf(ApprovalChoice.Once, ApprovalChoice.Session, ApprovalChoice.Always, ApprovalChoice.Deny)),
    )
    private val question = Approvals3Waiting(
        "chat-2", "Trip",
        InputRequest.Clarify("q1", listOf(ClarifyQuestion(null, "Which train?", listOf("Early", "Late")))),
    )

    @Test
    fun commandsAreMatchedAsAWholeUtterance() {
        assertEquals(Approvals3VoiceCommand.List, parseApprovals3Voice("Hey Hermes, list questions."))
        assertEquals(Approvals3VoiceCommand.List, parseApprovals3Voice("What's waiting?"))
        assertEquals(Approvals3VoiceCommand.Read(2), parseApprovals3Voice("read question two"))
        assertEquals(Approvals3VoiceCommand.Approve(1), parseApprovals3Voice("Approve number 1"))
        assertEquals(Approvals3VoiceCommand.Deny(null), parseApprovals3Voice("deny it"))
        assertEquals(Approvals3VoiceCommand.Answer(2, 1), parseApprovals3Voice("answer 2 option one"))
        assertEquals(Approvals3VoiceCommand.Answer(null, 3), parseApprovals3Voice("option three"))
        assertEquals(Approvals3VoiceCommand.Yes, parseApprovals3Voice("Yes, confirm."))
        assertNull(parseApprovals3Voice("approve the budget and email it to Sam"))
        assertNull(parseApprovals3Voice("read me the news"))
        assertNull(parseApprovals3Voice("what's the weather"))
    }

    @Test
    fun listThenApproveReadsBackAndSendsOnlyOnYes() = runTest {
        val requests = FakeRequests(mutableListOf(approval, question))
        val triage = Approvals3VoiceTriage(requests) { 0L }
        val listed = triage.reply("list questions")!!
        assertTrue(listed.startsWith("2 requests are waiting. 1: an approval in Build bot: recursive delete."), listed)
        val readBack = triage.reply("approve 1")!!
        assertEquals("Allow once, in Build bot: rm -rf build? Say yes to confirm, or no.", readBack)
        assertTrue(requests.answered.isEmpty())
        assertEquals("Done: allowed once.", triage.reply("yes"))
        val (id, result) = requests.answered.single()
        assertEquals("a1", id)
        // Once, never a wider choice.
        assertEquals("once", result["choice"]!!.jsonPrimitive.content)
    }

    @Test
    fun noCancelsAndAYesWithNothingAskedGoesToHermes() = runTest {
        val requests = FakeRequests(mutableListOf(approval))
        val triage = Approvals3VoiceTriage(requests) { 0L }
        assertNull(triage.reply("yes"))
        triage.reply("deny 1")
        assertEquals("Cancelled. Nothing was sent.", triage.reply("no"))
        assertNull(triage.reply("yes"))
        assertTrue(requests.answered.isEmpty())
    }

    @Test
    fun aYesAfterTheWindowSendsNothing() = runTest {
        var now = 0L
        val requests = FakeRequests(mutableListOf(approval))
        val triage = Approvals3VoiceTriage(requests) { now }
        triage.reply("approve it")
        now += Approvals3VoiceTriage.CONFIRM_MS + 1
        assertTrue(triage.reply("yes")!!.startsWith("That took too long"))
        assertTrue(requests.answered.isEmpty())
    }

    @Test
    fun theLiveRequestIsCheckedAgainBeforeSending() = runTest {
        val requests = FakeRequests(mutableListOf(approval))
        val triage = Approvals3VoiceTriage(requests) { 0L }
        triage.reply("approve it")
        // Answered on the desktop meanwhile.
        requests.items.clear()
        assertEquals("That request isn't waiting any more. Nothing was sent.", triage.reply("yes"))
        assertTrue(requests.answered.isEmpty())
    }

    @Test
    fun aQuestionIsAnsweredByOptionNumber() = runTest {
        val requests = FakeRequests(mutableListOf(question))
        val triage = Approvals3VoiceTriage(requests) { 0L }
        assertEquals("Question in Trip: Which train?. Option 1: Early. Option 2: Late. Say answer with the option number.", triage.reply("read it"))
        assertEquals("Answer Which train? with: Late? Say yes to confirm, or no.", triage.reply("option 2"))
        assertEquals("Done: answered Late.", triage.reply("confirm"))
        assertEquals("Late", requests.answered.single().second["answer"]!!.jsonPrimitive.content)
        assertTrue(triage.reply("option 9")!!.startsWith("No question is waiting"))
    }

    @Test
    fun questionsThatNeedTheScreenStayThere() = runTest {
        val multi = Approvals3Waiting(
            "chat-3", "Plan",
            InputRequest.Clarify("q2", listOf(ClarifyQuestion(null, "Which days?", listOf("Mon", "Tue"), multiSelect = true))),
        )
        val triage = Approvals3VoiceTriage(FakeRequests(mutableListOf(multi))) { 0L }
        assertEquals("That question needs the screen: open the chat to answer it.", triage.reply("option 1"))
        assertEquals("That's a question, not an approval. Say answer with an option number.", triage.reply("approve 1"))
    }
}
