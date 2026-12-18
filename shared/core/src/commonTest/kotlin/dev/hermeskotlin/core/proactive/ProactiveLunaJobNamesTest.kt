package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.inbox.InboxRun
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** New brief and check-in jobs are named as Luna; ones made under the app's old name are still found and shown as Luna. */
class ProactiveLunaJobNamesTest {
    private val oldBrief = "Kyllene: daily brief"
    private val oldMorning = "Kyllene: check-in (morning)"

    @Test
    fun newJobsAreNamedAsLuna() {
        assertEquals("Luna: daily brief", ProactiveBriefJob.draft(ProactiveBriefPlan(), ProactiveModel(null, null)).name)
        assertEquals("Luna: check-in (morning)", ProactiveCheckIns.draft(ProactiveSlot.Morning, ProactiveCheckInPlan())?.name)
        assertEquals("Luna: check-in (radar)", ProactiveCheckIns.name(ProactiveSlot.Radar))
    }

    @Test
    fun anOlderBriefJobIsStillFound() {
        val old = CronJob("old", name = oldBrief)
        assertEquals(old, ProactiveBriefJob.find(listOf(CronJob("x", name = "Other"), old)))
        assertTrue(ProactiveBriefJob.isBrief(oldBrief))
        assertTrue(ProactiveBriefJob.isBrief(ProactiveBriefJob.NAME))
        assertFalse(ProactiveBriefJob.isBrief("Daily brief"))
    }

    @Test
    fun lunasBriefJobWinsOverAnOlderOne() {
        val old = CronJob("old", name = oldBrief)
        val new = CronJob("new", name = ProactiveBriefJob.NAME)
        assertEquals(new, ProactiveBriefJob.find(listOf(old, new)))
        assertEquals(new, ProactiveBriefJob.find(listOf(new, old)))
    }

    @Test
    fun olderCheckInsAreStillFoundByTheirSlot() {
        val oldEvening = CronJob("e", name = "Kyllene: check-in (evening)")
        val newMorning = CronJob("m", name = ProactiveCheckIns.name(ProactiveSlot.Morning))
        val found = ProactiveCheckIns.find(listOf(oldEvening, newMorning, CronJob("x", name = "Other")))
        assertEquals(mapOf(ProactiveSlot.Evening to oldEvening, ProactiveSlot.Morning to newMorning), found)
        assertEquals(ProactiveSlot.Evening, ProactiveCheckIns.slotOf(oldEvening))
        assertNull(ProactiveCheckIns.slotOfName("Kyllene: check-in (supper)"))
    }

    @Test
    fun aSlotWithBothNamesKeepsLunas() {
        val old = CronJob("old", name = oldMorning)
        val new = CronJob("new", name = ProactiveCheckIns.name(ProactiveSlot.Morning))
        assertEquals(new, ProactiveCheckIns.find(listOf(old, new))[ProactiveSlot.Morning])
        assertEquals(new, ProactiveCheckIns.find(listOf(new, old))[ProactiveSlot.Morning])
    }

    @Test
    fun anOlderCheckInsPlanIsReadBack() {
        val draft = ProactiveCheckIns.draft(ProactiveSlot.Morning, ProactiveCheckInPlan(days = setOf(2, 3)))!!
        val schedule = JsonObject(mapOf("kind" to JsonPrimitive("cron"), "expr" to JsonPrimitive(draft.schedule)))
        val old = CronJob("old", name = oldMorning, prompt = draft.prompt, schedule = schedule)
        assertEquals(setOf(2, 3), ProactiveCheckIns.planOf(ProactiveCheckIns.find(listOf(old))).days)
    }

    @Test
    fun notificationTitlesOfEitherNameAreCheckIns() {
        assertTrue(ProactiveCheckIns.isCheckIn(oldMorning))
        assertTrue(ProactiveCheckIns.isCheckIn("Luna: check-in (midday)"))
        assertFalse(ProactiveCheckIns.isCheckIn("Morning check"))
        assertFalse(ProactiveCheckIns.isCheckIn(null))
    }

    @Test
    fun olderNamesAreShownAsLuna() {
        assertEquals("Luna: daily brief", proactiveShownJobName(oldBrief))
        assertEquals("Luna: check-in (morning)", proactiveShownJobName(oldMorning))
        assertEquals("Luna: daily brief", proactiveShownJobName(ProactiveBriefJob.NAME))
        assertEquals("Water the plants", proactiveShownJobName("Water the plants"))
        assertEquals("Luna: daily brief", CronJob("b", name = oldBrief).displayName)
        assertEquals("Luna: check-in (evening)", InboxRun(bot = "default", job = "j", run = "r", label = "Kyllene: check-in (evening)").title)
    }
}
