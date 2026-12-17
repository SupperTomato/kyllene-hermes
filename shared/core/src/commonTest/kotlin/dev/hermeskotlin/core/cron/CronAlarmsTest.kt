package dev.hermeskotlin.core.cron

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.auth.SessionTokens
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class CronAlarmsTest {

    private val now = Instant.parse("2026-12-17T10:00:00Z").toEpochMilliseconds()

    private fun job(id: String, next: String? = null, last: String? = null, status: String? = null, enabled: Boolean = true, state: String = "scheduled") =
        CronJob(id = id, name = "Job $id", nextRunAt = next, lastRunAt = last, lastStatus = status, enabled = enabled, state = state)

    @Test
    fun theNextCheckIsShortlyAfterTheSoonestRun() {
        val jobs = listOf(
            job("a", next = "2026-12-17T11:00:00+00:00"),
            job("b", next = "2026-12-17T10:30:00Z"),
            job("c", next = "2026-12-17T10:05:00Z", enabled = false),
        )
        assertEquals(Instant.parse("2026-12-17T10:32:00Z").toEpochMilliseconds(), CronAlarmPlan.nextCheckAt(jobs, now))
        assertNull(CronAlarmPlan.nextCheckAt(listOf(job("p", next = "2026-12-17T10:30:00Z", state = "paused")), now))
        assertNull(CronAlarmPlan.nextCheckAt(emptyList(), now))
    }

    @Test
    fun anOverdueRunIsLookedAtAgainSoonButNeverAtOnce() {
        val overdue = listOf(job("a", next = "2026-12-17T09:00:00Z"))
        assertEquals(now + CronAlarmPlan.RECHECK_MILLIS, CronAlarmPlan.nextCheckAt(overdue, now))
        val imminent = listOf(job("a", next = "2026-12-17T09:58:30Z"))
        assertEquals(now + CronAlarmPlan.MIN_WAIT_MILLIS, CronAlarmPlan.nextCheckAt(imminent, now))
    }

    @Test
    fun onlyRunsThatEndedSinceTheLastLookAreTold() {
        val seen = mapOf("/a" to "2026-12-17T08:00:00Z", "/b" to "2026-12-17T08:00:00Z")
        val jobs = listOf(
            job("a", last = "2026-12-17T09:00:00Z", status = "ok"),
            job("b", last = "2026-12-17T08:00:00Z", status = "ok"),
            job("c", last = "2026-12-17T09:00:00Z", status = "ok"),
            job("d", last = "2026-12-17T09:00:00Z", status = "cancelled"),
        )
        assertEquals(listOf("a"), CronAlarmPlan.ended(jobs, seen + ("/d" to "x")).map { it.id })
        val after = CronAlarmPlan.seenAfter(jobs, seen)
        assertEquals("2026-12-17T09:00:00Z", after["/a"])
        assertEquals("2026-12-17T09:00:00Z", after["/c"], "a job not seen before is noted for next time")
        assertTrue(CronAlarmPlan.failed(job("e", status = "error")))
    }

    @Test
    fun theWatcherNotesFirstThenTellsWhatEndedWithTheRunsReply() = runTest {
        var lastRun = "2026-12-17T08:00:00Z"
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val client = createHttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/api/cron/jobs") -> respond(
                    """[{"id":"a","name":"Morning","next_run_at":"2026-12-18T07:00:00Z","last_run_at":"$lastRun","last_status":"ok"}]""",
                    HttpStatusCode.OK, json,
                )
                path.contains("/runs") -> respond("""{"runs":[{"id":"run1","source":"cron"}]}""", HttpStatusCode.OK, json)
                path.endsWith("/messages") -> respond(
                    """{"session_id":"run1","messages":[{"role":"user","content":"go"},{"role":"assistant","content":"All quiet today."}]}""",
                    HttpStatusCode.OK, json,
                )
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        })
        val store = InMemoryKeyValueStore()
        val gateways = GatewayRepository(store)
        gateways.save(SavedGateway("http://100.64.0.1:9119"))
        val tokens = SessionTokens(store)
        tokens.set(GatewayUrl.parse("http://100.64.0.1:9119"), "signed-in")
        val auth = AuthApi(client, PersistentCookiesStorage(store), sessionTokens = tokens)
        val clock = object : Clock { override fun now(): Instant = Instant.fromEpochMilliseconds(now) }
        val watcher = CronAlarmWatcher(CronApi(client), SessionsApi(client), gateways, auth, store, clock)

        val first = watcher.check()
        assertTrue(first.notices.isEmpty(), "the first look only notes where things stand")
        assertEquals(Instant.parse("2026-12-18T07:02:00Z").toEpochMilliseconds(), first.nextAt)

        lastRun = "2026-12-17T09:30:00Z"
        val second = watcher.check()
        val notice = second.notices.single()
        assertEquals("Morning", notice.name)
        assertEquals("run1", notice.runSessionId)
        assertEquals("All quiet today.", notice.text)
        assertEquals(false, notice.failed)
        assertTrue(watcher.check().notices.isEmpty(), "told once")
    }
}
