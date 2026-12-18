package dev.hermeskotlin.ui.proactive

import dev.hermeskotlin.core.approvals3.Approvals3Waiting
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ClarifyQuestion
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.ui.inbox.LunaNeedsYouItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Today's Coming up, and what the Inbox's Needs-you cards are made from. */
class LunaTodayLogicTest {

    private fun job(id: String, nextAt: String?, state: String = "scheduled", enabled: Boolean = true) =
        CronJob(id, name = "Job $id", scheduleDisplay = "every day", state = state, enabled = enabled, nextRunAt = nextAt)

    @Test
    fun comingUpIsTheRestOfTodaySoonestFirst() {
        val now = 1_766_000_000_000L
        val end = now + 6 * 3_600_000L
        fun iso(millis: Long) = java.time.Instant.ofEpochMilli(millis).toString()
        val jobs = listOf(
            job("late", iso(now + 5 * 3_600_000L)),
            job("soon", iso(now + 3_600_000L)),
            job("tomorrow", iso(end + 3_600_000L)),
            job("paused", iso(now + 2 * 3_600_000L), state = "paused"),
            job("off", iso(now + 2 * 3_600_000L), enabled = false),
            job("never", null),
            job("past", iso(now - 60_000L)),
        )
        val shown = todayComingUp(jobs, now, end)
        assertEquals(listOf("soon", "late"), shown.map { it.id })
        assertEquals("Job soon", shown.first().name)
        assertEquals(1, todayComingUp(jobs, now, end, max = 1).size)
    }

    @Test
    fun theEndOfTheDayIsLaterTheSameDay() {
        val now = 1_766_000_000_000L
        val end = todayEndOfDay(now)
        assertTrue(end > now)
        assertTrue(end - now <= 24 * 3_600_000L)
    }

    @Test
    fun anApprovalBecomesACardWithItsCommand() {
        val approval = InputRequest.Approval("a1", command = "git push origin main", description = "git push origin main", toolName = "terminal", choices = listOf(ApprovalChoice.Once, ApprovalChoice.Deny))
        val item = LunaNeedsYouItem.of(Approvals3Waiting("s1", "Fix the link", approval, profile = "coder"))!!
        assertTrue(item.approval)
        assertEquals("git push origin main", item.command)
        // The description says nothing the command doesn't.
        assertNull(item.detail)
        assertEquals("coder", item.profile)
    }

    @Test
    fun aQuestionBecomesACardWithTheQuestion() {
        val question = InputRequest.Clarify("q1", listOf(ClarifyQuestion(qid = null, question = "Which branch?")))
        val item = LunaNeedsYouItem.of(Approvals3Waiting("s2", "Release", question))!!
        assertEquals(false, item.approval)
        assertEquals("Which branch?", item.detail)
        assertNull(item.command)
    }
}
