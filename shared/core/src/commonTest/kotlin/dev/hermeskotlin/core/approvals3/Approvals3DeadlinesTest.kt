package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ClarifyQuestion
import dev.hermeskotlin.core.chat.InputRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Approvals3DeadlinesTest {
    private fun config(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val approval = InputRequest.Approval("a1", "rm -rf build", "recursive delete", null, listOf(ApprovalChoice.Once, ApprovalChoice.Deny))
    private val question = InputRequest.Clarify("q1", listOf(ClarifyQuestion(null, "Which?", listOf("A", "B"))))

    @Test
    fun timeoutsComeFromTheConfigWithHermesDefaults() {
        assertEquals(Approvals3Timeouts(300, 90), Approvals3Timeouts.fromConfig(null))
        assertEquals(Approvals3Timeouts(120, 45), Approvals3Timeouts.fromConfig(config("""{"approvals":{"timeout":120},"agent":{"clarify_timeout":45}}""")))
        // The legacy clarify.timeout wins over agent.clarify_timeout, as resolve_clarify_timeout reads it.
        assertEquals(Approvals3Timeouts(300, 30), Approvals3Timeouts.fromConfig(config("""{"clarify":{"timeout":"30"},"agent":{"clarify_timeout":45}}""")))
        // Zero or less is no limit at all.
        assertEquals(Approvals3Timeouts(null, null), Approvals3Timeouts.fromConfig(config("""{"approvals":{"timeout":0},"agent":{"clarify_timeout":-1}}""")))
    }

    @Test
    fun theDeadlineCountsFromWhenTheRequestWasFirstSeen() {
        var now = 1_000_000L
        val clock = Approvals3DeadlineClock { now }
        assertEquals(1_000_000L + 300_000, clock.deadline(approval))
        now += 60_000
        // Seen again later: it still counts from the first time.
        assertEquals(1_000_000L + 300_000, clock.deadline(approval))
        assertEquals(1_060_000L + 90_000, clock.deadline(question))
        clock.setTimeouts(Approvals3Timeouts(approvalSeconds = null, clarifySeconds = 90))
        assertNull(clock.deadline(approval))
    }

    @Test
    fun aPromptsOwnTimeoutWinsOverTheConfig() {
        val clock = Approvals3DeadlineClock { 0L }
        assertEquals(30_000L, clock.deadline(approval.copy(timeoutSeconds = 30)))
        val parsed = InputRequest.parseEvent("approval.request", config("""{"prompt_id":"p","command":"ls","description":"x","timeout_s":42}"""))
        assertEquals(42L, (parsed as InputRequest.Approval).timeoutSeconds)
        val asked = InputRequest.parseEvent("clarify.request", config("""{"prompt_id":"c","question":"Why?","timeout_s":12}"""))
        assertEquals(12L, (asked as InputRequest.Clarify).timeoutSeconds)
    }

    @Test
    fun aPasswordHasNoDeadline() {
        val secret = InputRequest.Secret("s", InputRequest.Secret.Kind.Sudo, "pw", null, "ls")
        assertNull(Approvals3DeadlineClock { 0L }.deadline(secret))
    }

    @Test
    fun theReminderGoesTwoMinutesBeforeUnlessThatIsTooSoon() {
        assertEquals(180_000L, Approvals3Deadline.reminderAt(deadline = 300_000, now = 0))
        // 2 min before is only 10 s away: none.
        assertNull(Approvals3Deadline.reminderAt(deadline = 130_000, now = 0))
        assertEquals(20_000L, Approvals3Deadline.reminderAt(deadline = 140_000, now = 0))
        assertNull(Approvals3Deadline.reminderAt(deadline = null, now = 0))
    }

    @Test
    fun theCountdownReadsMinutesAndSeconds() {
        assertEquals("4:32", Approvals3Deadline.remainingText(deadline = 272_000, now = 0))
        assertEquals("0:01", Approvals3Deadline.remainingText(deadline = 400, now = 0))
        assertEquals("1:00:05", Approvals3Deadline.remainingText(deadline = 3_605_000, now = 0))
        assertNull(Approvals3Deadline.remainingText(deadline = 1_000, now = 1_000))
    }
}
