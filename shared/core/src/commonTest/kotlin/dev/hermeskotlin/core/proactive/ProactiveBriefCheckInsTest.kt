package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionMessage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProactiveBriefCheckInsTest {
    private val url = GatewayUrl.parse("https://hermes.example.test")

    private val answer = """
        Here you go:
        ```json
        {"greeting": "Good morning", "headline": "Send the invoice", "summary": "A light day.",
         "sections": [
          {"id": "coming_up", "title": "Coming up", "items": [{"title": "Dentist", "when": "In 4 days"}]},
          {"id": "today", "title": "Today", "items": [{"title": "Standup", "time": "09:30", "kind": "schedule", "area": "work"},
                                                       {"title": "Pick a venue", "kind": "decision"}]},
          {"id": "due", "title": "Due soon", "items": [{"title": "Invoice", "when": "Overdue"}, {"detail": "no title"}]},
          {"id": "money", "title": "Money", "items": []}
         ]}
        ```
    """.trimIndent()

    @Test
    fun aBriefIsReadFromAFencedAnswerInTheCardsOrder() {
        val brief = assertNotNull(parseProactiveBrief(answer, at = 5.0))
        assertEquals("Send the invoice", brief.headline)
        assertEquals(listOf("today", "due", "coming_up"), brief.sections.map { it.id }, "empty sections dropped, known order kept")
        assertEquals(listOf("Invoice"), brief.sections[1].items.map { it.title }, "an item without a title is skipped")
        assertTrue(brief.sections[1].items.single().overdue)
        assertEquals(listOf("Pick a venue"), brief.decisions.map { it.title })
        val rows = brief.widgetRows()
        assertEquals("Invoice", rows.first().text)
        assertTrue(rows.first().warn)
        assertEquals("09:30 Standup", rows[1].text)
        assertNull(parseProactiveBrief("No brief today, sorry."))
        assertNull(parseProactiveBrief("{\"note\": 1}"))
    }

    @Test
    fun theBriefJobIsOneConfirmedDraftFoundAgainByName() {
        val draft = ProactiveBriefJob.draft(ProactiveBriefPlan(morningHour = 6, evening = true, eveningHour = 19), ProactiveModel("m", "p"))
        assertEquals("0 6,19 * * *", draft.schedule)
        assertEquals("local", draft.deliver)
        assertEquals("m", draft.model)
        assertTrue("ONE JSON object" in draft.prompt)
        val jobs = listOf(CronJob("a", name = "Other"), CronJob("b", name = ProactiveBriefJob.NAME))
        assertEquals("b", ProactiveBriefJob.find(jobs)?.id)
    }

    @Test
    fun theNewestBriefComesFromTheJobsLatestRunThatParses() = runTest {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val cron = CronApi(createHttpClient(MockEngine { request ->
            assertTrue(request.url.encodedPath.endsWith("/api/cron/jobs/b/runs"))
            respond("""{"runs":[{"id":"r-old","last_active":10},{"id":"r-new","last_active":20}]}""", HttpStatusCode.OK, json)
        }))
        val reader = ProactiveBriefReader(cron) { _, _, session, _ ->
            when (session) {
                "r-new" -> listOf(SessionMessage(role = "assistant", content = JsonPrimitive("I couldn't write it today.")))
                else -> listOf(SessionMessage(role = "assistant", content = JsonPrimitive(answer), timestamp = 11.0))
            }
        }
        val brief = assertNotNull(reader.latest(url, CronJob("b", name = ProactiveBriefJob.NAME)))
        assertEquals(11.0, brief.at)
    }

    @Test
    fun checkInsSkipQuietHoursAndTheRadarRunsOnlyInActiveHours() {
        val plan = ProactiveCheckInPlan(
            slots = mapOf(ProactiveSlot.Morning to 8 * 60 + 15, ProactiveSlot.Evening to 23 * 60),
            days = setOf(1, 2, 3, 4, 5),
            quietFrom = 22 * 60,
            quietUntil = 7 * 60,
        )
        assertEquals("15 8 * * 1,2,3,4,5", ProactiveCheckIns.schedule(ProactiveSlot.Morning, plan))
        assertNull(ProactiveCheckIns.schedule(ProactiveSlot.Evening, plan), "23:00 is inside quiet hours")
        assertEquals("0 7-21/2 * * 1,2,3,4,5", ProactiveCheckIns.schedule(ProactiveSlot.Radar, plan))
        assertEquals("*/30 7-21 * * *", ProactiveCheckIns.schedule(ProactiveSlot.Radar, plan.copy(pace = ProactivePace.Close, days = (1..7).toSet())))
        // Quiet hours in the middle of the day leave a list.
        val split = plan.copy(quietFrom = 12 * 60, quietUntil = 14 * 60, pace = ProactivePace.Calm)
        assertEquals("0 0,4,8,14,18,22 * * 1,2,3,4,5", ProactiveCheckIns.schedule(ProactiveSlot.Radar, split))
        assertEquals("0 * * * 0,6", ProactiveCheckIns.schedule(ProactiveSlot.Radar, plan.copy(quietFrom = 0, quietUntil = 0, pace = ProactivePace.Brisk, days = setOf(6, 7))))
    }

    @Test
    fun thePreferencesLiveInTheJobAndAreReadBack() {
        val prefs = ProactivePreferences(tellMe = "Bills due\nFlights", never = "Sports scores", how = "One sentence.")
        val plan = ProactiveCheckInPlan(preferences = prefs, autonomy = ProactiveAutonomy.Act, days = setOf(1, 7))
        val draft = assertNotNull(ProactiveCheckIns.draft(ProactiveSlot.Morning, plan))
        assertEquals(ProactiveCheckIns.name(ProactiveSlot.Morning), draft.name)
        assertEquals("inbox", draft.deliver)
        assertTrue("[SILENT]" in draft.prompt)
        assertEquals(prefs, ProactiveCheckIns.preferencesOf(draft.prompt))
        val job = CronJob("j", name = draft.name, prompt = draft.prompt, schedule = JsonObject(mapOf("kind" to JsonPrimitive("cron"), "expr" to JsonPrimitive(draft.schedule))))
        val read = ProactiveCheckIns.planOf(ProactiveCheckIns.find(listOf(job, CronJob("x", name = "Other"))))
        assertEquals(ProactiveAutonomy.Act, read.autonomy)
        assertEquals(setOf(1, 7), read.days)
        assertEquals(8 * 60, read.slots[ProactiveSlot.Morning])
        assertEquals(ProactivePreferences(), ProactiveCheckIns.preferencesOf("no markers"))
    }

    @Test
    fun aCheckInsTroubleAndTheGatewaysClockAreSaid() {
        assertEquals(ProactiveCheckInTrouble.Failed, proactiveCheckInTrouble(CronJob("a", lastStatus = "error", lastError = "boom")))
        assertEquals(ProactiveCheckInTrouble.Missed, proactiveCheckInTrouble(CronJob("a", fireError = JsonPrimitive("busy"))))
        assertEquals(ProactiveCheckInTrouble.Undelivered, proactiveCheckInTrouble(CronJob("a", lastStatus = "delivery_failed")))
        assertNull(proactiveCheckInTrouble(CronJob("a", lastStatus = "ok")))
        assertEquals("08:00" to "-08:00", proactiveGatewayClock("2026-12-17T08:00:00-08:00"))
        assertEquals("16:00" to "UTC", proactiveGatewayClock("2026-12-17T16:00:00Z"))
        assertNull(proactiveGatewayClock(null))
        val soonest = proactiveNextCheckIn(
            listOf(
                CronJob("late", nextRunAt = "2026-12-17T20:00:00+00:00"),
                CronJob("soon", nextRunAt = "2026-12-17T09:00:00+00:00"),
                CronJob("paused", state = "paused", nextRunAt = "2026-12-17T08:00:00+00:00"),
            ),
        )
        assertEquals("soon", soonest?.id)
        assertFalse(ProactiveCheckIns.quiet(12 * 60, 0, 0))
    }
}
