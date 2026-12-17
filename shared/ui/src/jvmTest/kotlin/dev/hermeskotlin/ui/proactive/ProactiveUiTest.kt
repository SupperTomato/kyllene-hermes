package dev.hermeskotlin.ui.proactive

import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.proactive.ProactiveActivityRow
import dev.hermeskotlin.core.proactive.ProactiveBriefItem
import dev.hermeskotlin.core.proactive.ProactiveCheckInPlan
import dev.hermeskotlin.core.proactive.ProactiveIdea
import dev.hermeskotlin.core.proactive.ProactiveSlot
import dev.hermeskotlin.ui.components.localMoment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProactiveUiTest {
    @Test
    fun savingCheckInsMakesChangesAndDeletesOnlyWhatDiffers() {
        val plan = ProactiveCheckInPlan(
            slots = mapOf(ProactiveSlot.Morning to 8 * 60, ProactiveSlot.Evening to 19 * 60, ProactiveSlot.Midday to 23 * 60 + 30),
            quietFrom = 22 * 60,
            quietUntil = 7 * 60,
        )
        val jobs = mapOf(ProactiveSlot.Evening to CronJob("e"), ProactiveSlot.Radar to CronJob("r"))
        val changes = checkInChanges(plan, jobs)
        assertEquals(listOf(ProactiveSlot.Morning), changes.create)
        assertEquals(listOf(ProactiveSlot.Evening), changes.update)
        assertEquals(listOf(ProactiveSlot.Radar), changes.delete)
        // 23:30 is in quiet hours: no job, and the confirmation says so.
        assertEquals(listOf(ProactiveSlot.Midday), changes.blocked)
        assertTrue(!changes.none)
    }

    @Test
    fun nothingSwitchedOnAndNothingThereChangesNothing() {
        assertTrue(checkInChanges(ProactiveCheckInPlan(), emptyMap()).none)
    }

    @Test
    fun theBriefsButtonsSayWhatTheItemIs() {
        val item = ProactiveBriefItem("Renew the passport", detail = "Expires in March", action = "Book the appointment")
        assertEquals("Yes, please go ahead with this from my daily brief: Book the appointment", briefYes(item))
        assertEquals("> Renew the passport\n> Expires in March\n\n", briefQuote(item))
        assertEquals("> Call back\n\n", briefQuote(ProactiveBriefItem("Call back")))
    }

    @Test
    fun tryItAsksForTheCardsAction() {
        val card = ProactiveIdea("1", "Draft the reply", detail = "They asked on Monday", action = "Draft a reply to the landlord")
        assertEquals("Please go ahead with this suggestion: Draft a reply to the landlord\n\n(Why: They asked on Monday)", ideaTry(card))
        assertEquals("Please go ahead with this suggestion: Read it", ideaTry(ProactiveIdea("2", "Read it")))
    }

    @Test
    fun awayIsAtLeastAnHour() {
        assertEquals(1, recapAwayHours(0, 10_000))
        assertEquals(26, recapAwayHours(0, 26 * 3_600_000L + 5))
    }

    @Test
    fun activityIsGroupedByDayNewestFirst() {
        val day = 86_400.0
        val noon = (localMoment(1_700_000_000_000).let { 1_700_000_000.0 - (it.hour * 3600 + it.minute * 60) }) + 12 * 3600
        val rows = listOf(
            ProactiveActivityRow(noon - day, "yesterday", sessionId = "a"),
            ProactiveActivityRow(noon, "today 1", sessionId = "b"),
            ProactiveActivityRow(noon + 60, "today 2", sessionId = "c"),
        )
        val grouped = activityByDay(rows)
        assertEquals(2, grouped.size)
        assertEquals(listOf("today 1", "today 2"), grouped[0].second.map { it.title })
        assertEquals(listOf("yesterday"), grouped[1].second.map { it.title })
    }

    @Test
    fun clockTimesArePadded() {
        assertEquals("07:05", hm(7 * 60 + 5))
        assertEquals("22:00", hm(22 * 60))
    }
}
