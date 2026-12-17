package dev.hermeskotlin.ui.journey

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.journey.JourneyApi
import dev.hermeskotlin.core.journey.JourneyNode
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class JourneyEditsTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val memory = JourneyNode(id = "memory:MEMORY.md:2", label = "Prefers tea", kind = "memory")
    private val skill = JourneyNode(id = "brew-tea", label = "brew-tea")

    private class Gateway {
        val calls = mutableListOf<String>()
        var refuse: String? = null
    }

    // On the test's scheduler, so advanceUntilIdle waits for the calls too.
    private fun TestScope.api(gateway: Gateway) = JourneyApi(createHttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler { request ->
        val body = request.body.toByteArray().decodeToString()
        gateway.calls += "${request.method.value} ${request.url.encodedPath}?${request.url.encodedQuery} $body".trim()
        when {
            request.method == HttpMethod.Get -> respond("""{"nodes":[]}""", HttpStatusCode.OK, json)
            gateway.refuse != null -> respond("""{"detail":"${gateway.refuse}"}""", HttpStatusCode.BadRequest, json)
            request.method == HttpMethod.Delete -> respond("""{"ok":true,"message":"archived 'brew-tea' — restore with: hermes curator restore brew-tea"}""", HttpStatusCode.OK, json)
            else -> respond("""{"ok":true,"message":"updated memory in MEMORY.md"}""", HttpStatusCode.OK, json)
        }
        }
    })))

    @Test
    fun savingRewritesTheNodeInItsProfileAndReadsTheListAgain() = runTest {
        val gateway = Gateway()
        val controller = JourneyController(api(gateway), this)
        controller.load(url, "rin")
        advanceUntilIdle()

        val outcome = controller.save(memory, "Prefers green tea")
        advanceUntilIdle()

        assertEquals(JourneyEditOutcome.Done("updated memory in MEMORY.md"), outcome)
        assertEquals(
            listOf(
                "GET /api/learning/graph?profile=rin",
                """PUT /api/learning/node?profile=rin {"id":"memory:MEMORY.md:2","content":"Prefers green tea","profile":"rin"}""",
                "GET /api/learning/graph?profile=rin",
            ),
            gateway.calls,
        )
    }

    @Test
    fun deletingASkillArchivesIt() = runTest {
        val gateway = Gateway()
        val controller = JourneyController(api(gateway), this)
        controller.load(url, null)
        advanceUntilIdle()

        val outcome = controller.delete(skill)

        assertEquals(JourneyEditOutcome.Done("archived 'brew-tea' — restore with: hermes curator restore brew-tea"), outcome)
        assertEquals("""DELETE /api/learning/node? {"id":"brew-tea"}""", gateway.calls[1])
    }

    @Test
    fun aRefusalSaysWhyAndChangesNothing() = runTest {
        val gateway = Gateway().apply { refuse = "'brew-tea' is pinned — unpin it first (hermes curator unpin brew-tea)" }
        val controller = JourneyController(api(gateway), this)
        controller.load(url, null)
        advanceUntilIdle()

        val outcome = controller.delete(skill)
        advanceUntilIdle()

        assertEquals(JourneyEditOutcome.Failed("'brew-tea' is pinned — unpin it first (hermes curator unpin brew-tea)"), outcome)
        // No second read of the list: nothing changed.
        assertEquals(2, gateway.calls.size)
    }
}
