package dev.hermeskotlin.core.insights

import dev.hermeskotlin.core.admin.KanbanFleetApi
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionSummary
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ops4DayReplayTest {
    private val now = 4_102_444_800.0 // 2100-01-01T00:00:00Z
    private val hour = 3_600.0
    private val json = Json { ignoreUnknownKeys = true }

    private fun session(id: String, started: Double, last: Double, source: String = "desktop") =
        SessionSummary(id = id, title = "Chat $id", source = source, startedAt = started, lastActive = last)

    @Test
    fun hoursCountActiveChatsRunsAndFailuresAndTheDigestSumsThem() {
        val sessions = listOf(
            session("a", now - 3 * hour + 60, now - 1 * hour + 30),   // active over three hours, started in the window
            session("b", now - 30 * hour, now - 23.5 * hour),          // older start, active in the first hour
            session("old", now - 40 * hour, now - 30 * hour),          // outside the window
            session("r1", now - 2 * hour + 10, now - 2 * hour + 70, source = "cron"),
        )
        val jobs = listOf(
            json.decodeFromString<CronJob>("""{"id":"j","name":"Brief","last_status":"error","last_error":"boom","last_run_at":"2099-12-31T22:30:00+00:00"}"""),
            json.decodeFromString<CronJob>("""{"id":"k","name":"Old","last_status":"error","last_run_at":"2099-12-29T00:00:00+00:00"}"""),
        )
        val usage = json.decodeFromString<UsageReport>("""{"daily":[{"day":"2100-01-01","input_tokens":1000,"output_tokens":234}],"period_days":1}""")
        val replay = Ops4DayReplayBuilder.build(now, sessions, jobs, usage, mapOf("done" to 3, "archived" to 1, "running" to 2))
        assertEquals(24, replay.hours.size)
        assertEquals(now - 24 * hour, replay.hours.first().startEpochSeconds)
        // "a" spans hours 21, 22 and 23 (counting from 24 hours ago); "b" the first.
        assertEquals(listOf(0, 21, 22, 23), replay.hours.withIndex().filter { it.value.active > 0 }.map { it.index })
        assertEquals(1, replay.hours[22].cronRuns)
        assertEquals(1, replay.hours[22].failures)
        assertEquals(1, replay.hours[21].started)
        val d = replay.digest
        assertEquals(2, d.chats)
        assertEquals(1, d.chatsStarted)
        assertEquals(1234L, d.tokensToday)
        assertEquals(1, d.cronRuns)
        assertEquals(1, d.failures)
        assertEquals(4, d.kanbanDone)
        assertEquals(2, d.kanbanRunning)
        assertEquals(listOf(Ops4ReplayKind.Failure, Ops4ReplayKind.CronRun), replay.itemsIn(22).map { it.kind })
        assertTrue(replay.itemsIn(5).isEmpty())
    }

    @Test
    fun aQuietDayHasEmptyHoursAndNoBusiestHour() {
        val replay = Ops4DayReplayBuilder.build(now, emptyList(), emptyList(), null, null)
        assertTrue(replay.hours.all { it.active == 0 && it.cronRuns == 0 })
        assertNull(replay.digest.busiestHour)
        assertNull(replay.digest.tokensToday)
        assertNull(replay.digest.kanbanDone)
    }

    @Test
    fun loadingReadsEverySourceAndKeepsGoingWhenAPartFails() = runTest {
        var archived: String? = null
        val client = createHttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/api/sessions") archived = request.url.parameters["archived"]
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                request.url.encodedPath == "/api/sessions" -> respond(
                    """{"sessions":[{"id":"a","title":"Chat a","source":"telegram","started_at":${now - hour},"last_active":${now - 60}}],"total":1,"limit":100,"offset":0}""",
                    HttpStatusCode.OK, json,
                )
                request.url.encodedPath == "/api/cron/jobs" -> respond("[]", HttpStatusCode.OK, json)
                else -> respond("""{"detail":"nope"}""", HttpStatusCode.InternalServerError, json)
            }
        })
        val api = Ops4DayReplayApi(client, CronApi(client), InsightsApi(client), KanbanFleetApi(client))
        val replay = assertIs<ApiResult.Success<Ops4DayReplay>>(api.load(GatewayUrl.parse("https://gateway.fixture.example"), null, now)).value
        assertEquals(1, replay.digest.chats)
        assertNull(replay.digest.tokensToday)
        assertEquals("include", archived)
    }
}
