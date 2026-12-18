package dev.hermeskotlin.core.botscreen

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.param
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The `display.*` calls, the gateway's offer of the screen, the keys, and Copy through the `luna-screen` plugin. */
class BotScreenApiTest {
    private suspend fun gateway(scope: CoroutineScope, answer: (FakeGateway.Call) -> String?) =
        FakeGateway(scope, reconnects = false).also {
            it.answer = answer
            it.start()
        }

    @Test
    fun theStatusIsReadForTheProfile() = runTest {
        val gateway = gateway(backgroundScope) {
            """{"profile":"scribe","supported":true,"installed":false,"missing":["Xvnc","xfce4-session"],"running":false,"geometry":"1440x900","install_command":"sudo apt-get install -y tigervnc-standalone-server xfce4","placement":"terminal:docker","lease":{"holder":"agent","epoch":3},"profile_key":"/srv/p/scribe"}"""
        }

        val status = DisplayApi(gateway.connection).status("scribe")!!

        assertTrue(status.supported)
        assertEquals(listOf("Xvnc", "xfce4-session"), status.missing)
        assertEquals("sudo apt-get install -y tigervnc-standalone-server xfce4", status.installCommand)
        assertTrue(status.inSandbox)
        assertEquals(3L, status.lease.epoch)
        assertEquals("/srv/p/scribe", status.profileKey)
    }

    @Test
    fun aGatewayWithoutTheScreenIsNotAnError() = runTest {
        val gateway = gateway(backgroundScope) { call -> call.error(-32601, "method not found") }
        val api = DisplayApi(gateway.connection)

        assertNull(api.status("scribe"))
        assertNull(api.observe("scribe"))
        assertEquals(BotScreenAvailability.Missing, BotScreenOffer(gateway.connection).check())
    }

    @Test
    fun aGatewayWithTheScreenOffersIt() = runTest {
        val gateway = gateway(backgroundScope) { """{"supported":true,"installed":true,"running":false}""" }
        val offer = BotScreenOffer(gateway.connection)

        assertEquals(BotScreenAvailability.Offered, offer.check())
        assertEquals(BotScreenAvailability.Offered, offer.check())
        // Asked once per connection.
        assertEquals(1, gateway.sent("display.status").size)
        assertNull(gateway.sent("display.status").single().param("profile"))
    }

    @Test
    fun withoutAConnectionTheOfferIsUnknownAndCallsSaySo() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false)

        assertEquals(BotScreenAvailability.Unknown, BotScreenOffer(gateway.connection).check())
        assertIs<GatewayUnreachable>(runCatching { DisplayApi(gateway.connection).status(null) }.exceptionOrNull())
    }

    @Test
    fun takingOverAndHandingBackNameTheViewer() = runTest {
        val gateway = gateway(backgroundScope) { call ->
            when (call.method) {
                "display.lease.acquire" -> """{"lease":{"holder":"human","viewer_hash":"ab","epoch":4}}"""
                "display.lease.release" -> """{"lease":{"holder":"agent","epoch":5}}"""
                else -> "{}"
            }
        }
        val api = DisplayApi(gateway.connection)

        assertEquals(DisplayLease.HUMAN, api.acquire("scribe", "v1")?.holder)
        assertEquals(DisplayLease.AGENT, api.release("scribe", "v1")?.holder)
        assertEquals("v1", gateway.sent("display.lease.acquire").single().param("viewer_id"))
        assertEquals("v1", gateway.sent("display.lease.release").single().param("viewer_id"))
    }

    @Test
    fun keysAreX11KeySymbolsAndChordsLetGo() {
        assertEquals(0x61, botScreenKeysym('a'))
        assertEquals(0xE9, botScreenKeysym('é'))
        assertEquals(0xFF0D, botScreenKeysym('\n'))
        assertEquals(0x01000000 or 0x4E2D, botScreenKeysym('中'))
        assertEquals(0, botScreenKeysym('\u0001'))

        val chord = botScreenChord(0x63, listOf(BotScreenModifier.Ctrl, BotScreenModifier.Shift))
        assertEquals(
            listOf(0xFFE3 to true, 0xFFE1 to true, 0x63 to true, 0x63 to false, 0xFFE1 to false, 0xFFE3 to false),
            chord.map { it.keysym to it.down },
        )
        assertEquals(6, BOT_SCREEN_CTRL_ALT_DEL.size)
        assertEquals(4, botScreenTyping("hi").size)
    }

    @Test
    fun copyReadsTheSelectionForTheHolderThroughThePlugin() = runTest {
        var seenPath = ""
        var seenBody = ""
        var seenMethod = HttpMethod.Get
        val api = BotScreenCopyApi(createHttpClient(MockEngine { request ->
            seenPath = request.url.encodedPath
            seenMethod = request.method
            seenBody = request.body.toByteArray().decodeToString()
            respond("""{"text":"one-time code 123456"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }))

        val read = assertIs<ApiResult.Success<BotScreenSelection>>(api.selection(GatewayUrl.parse("https://hermes.example.ts.net"), "scribe", "V1"))

        assertEquals("one-time code 123456", read.value.text)
        assertEquals("/api/plugins/luna-screen/selection", seenPath)
        assertEquals(HttpMethod.Post, seenMethod)
        assertTrue("\"viewer_id\":\"V1\"" in seenBody && "\"profile\":\"scribe\"" in seenBody, seenBody)
    }

    @Test
    fun withoutThePluginCopySaysNotFound() = runTest {
        val api = BotScreenCopyApi(createHttpClient(MockEngine {
            respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
        }))

        val health = api.health(GatewayUrl.parse("https://hermes.example.ts.net"))

        assertIs<ApiResult.Failed>(health)
        assertEquals(404, health.status)
    }
}
