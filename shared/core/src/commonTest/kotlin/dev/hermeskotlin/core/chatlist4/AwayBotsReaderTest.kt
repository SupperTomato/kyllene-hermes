package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.ProfilesApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bots from several gateways in one roster: the other signed-in gateways' profiles, read only while watched. */
class AwayBotsReaderTest {

    private val here = SavedGateway("https://here.fixture.example", name = "Here")
    private val mac = SavedGateway("https://mac.fixture.example", name = "Mac")
    private val box = SavedGateway("https://box.fixture.example", name = "Box")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun theOtherSignedInGatewaysBotsAreReadWhileWatchedOnly() = runTest {
        val reads = mutableListOf<String>()
        var macDown = false
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        // Signed in to Here and Mac; Box is saved but signed out.
        for (gw in listOf(here, mac)) {
            cookies.addCookie(Url(gw.url + "/api"), Cookie(name = "hermes_session_at", value = "x", domain = Url(gw.url).host, path = "/"))
        }
        // On the test's clock, so each read has finished when the test looks.
        val client = createHttpClient(MockEngine(MockEngineConfig().apply { dispatcher = StandardTestDispatcher(testScheduler); addHandler { request ->
            if (request.url.encodedPath == "/api/profiles") reads += request.url.host
            when {
                request.url.encodedPath == "/api/profiles/active" -> respond("""{"current":"default"}""", HttpStatusCode.OK, json)
                request.url.host == "mac.fixture.example" && macDown -> respond("", HttpStatusCode.ServiceUnavailable)
                else -> respond(
                    """{"profiles":[{"name":"scribe","display_name":"Scribe"},{"name":"default","is_default":true}]}""",
                    HttpStatusCode.OK, json,
                )
            }
        } }), cookies)
        val repo = GatewayRepository(InMemoryKeyValueStore())
        repo.save(here)
        repo.save(mac)
        repo.save(box)
        val reader = AwayBotsReader(ProfilesApi(client), repo, AuthApi(client, cookies))

        val watching = launch { reader.watch(here.gatewayUrl) }
        runCurrent()
        assertEquals(listOf("mac.fixture.example"), reads, "only the other signed-in gateway")
        val away = reader.state.value.single()
        assertEquals(mac.url, away.gateway.url)
        // The default first, then by name; keyed by gateway and profile.
        assertEquals(listOf("default", "scribe"), away.bots.map { it.name })

        // A gateway that stops answering keeps what it showed.
        macDown = true
        advanceTimeBy(AWAY_BOTS_EVERY_MS + 1)
        assertEquals(2, reads.size)
        assertTrue(reader.state.value.single().failed)
        assertEquals(2, reader.state.value.single().bots.size)

        // Stopped watching: nothing more is read.
        watching.cancel()
        advanceTimeBy(AWAY_BOTS_EVERY_MS * 5)
        assertEquals(2, reads.size)
        reader.clear()
        assertTrue(reader.state.value.isEmpty())
    }
}
