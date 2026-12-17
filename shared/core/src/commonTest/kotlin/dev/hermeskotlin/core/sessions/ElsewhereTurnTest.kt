package dev.hermeskotlin.core.sessions

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

class ElsewhereTurnTest {

    private val url = GatewayUrl.parse("http://100.64.0.1:9119")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val now = 1_800_000_000.0
    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds((now * 1000).toLong())
    }

    @Test
    fun aFreshDescriptionIsATurnRunningAndAStaleOrClearedOneIsNot() {
        assertEquals(
            ElsewhereTurn("executing tool: terminal", 12),
            elsewhereTurn(SessionActivity(now - 5, "  executing tool: terminal ", 12), now),
        )
        assertNull(elsewhereTurn(SessionActivity(now - 5, ""), now), "cleared when the turn ended")
        assertNull(elsewhereTurn(SessionActivity(now - ELSEWHERE_STALE_SECONDS - 1, "receiving stream response"), now))
        assertNull(elsewhereTurn(SessionActivity(null, "receiving stream response"), now))
    }

    @Test
    fun followingReadsTheChatUntilTheTurnEndsAndAsksNothingWhileOneRunsHere() = runTest {
        val replies = ArrayDeque(
            listOf(
                """{"id":"s1","last_activity_at":${now - 2},"last_activity_description":"receiving stream response","message_count":4}""",
                """{"id":"s1","last_activity_at":${now - 1},"last_activity_description":"receiving stream response","message_count":4}""",
                """{"id":"s1","last_activity_at":${now - 1},"last_activity_description":"executing tool: web_search","message_count":6}""",
                """{"id":"s1","last_activity_at":$now,"last_activity_description":"","message_count":8}""",
            ),
        )
        val paths = mutableListOf<String>()
        val client = createHttpClient(MockEngine { request ->
            paths += request.url.encodedPath + "?" + request.url.encodedQuery
            respond(replies.removeFirst(), HttpStatusCode.OK, json)
        })
        val turns = ElsewhereTurns(SessionActivityApi(client), clock)
        val seen = turns.follow(url, "s1", "work") { false }.take(3).toList()
        assertEquals(listOf("receiving stream response", "executing tool: web_search", null), seen.map { it?.description })
        assertEquals("/api/sessions/s1?profile=work", paths.first())
        assertEquals(4, paths.size, "the same turn read twice is emitted once")

        var asked = 0
        val idle = createHttpClient(MockEngine { asked++; respond("{}", HttpStatusCode.OK, json) })
        val quiet = ElsewhereTurns(SessionActivityApi(idle), clock).follow(url, "s1", null) { true }.take(1).toList()
        assertEquals(listOf<ElsewhereTurn?>(null), quiet)
        assertEquals(0, asked)
    }
}
