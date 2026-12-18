package dev.hermeskotlin.core.apiserver

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.voice.SpokenAudio
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Gateway voice on the API server: the hermes-audio-api plugin's routes, the engine picked in Settings, the phone. */
class ApiServerVoiceTest {

    private val access = ApiServerAccess(GatewayUrl.parse("http://api.fixture.example:8642"), "fixture-key-0123456789")
    private val seen = mutableListOf<HttpRequestData>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val wav = "RIFF-fixture".encodeToByteArray()

    private fun voice(picked: ApiServerPickedVoice? = null, handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        ApiServerVoice(createHttpClient(MockEngine { request -> seen += request; handler(request) }), picked)

    private fun speakReply() = """{"ok":true,"data_url":"data:audio/wav;base64,${Base64.getEncoder().encodeToString(wav)}","mime_type":"audio/wav","provider":"edge"}"""

    @Test
    fun theApiRoutesAreTriedFirstThenTheV1Mirror(): Unit = runBlocking {
        val onlyV1 = voice { request ->
            if (request.url.encodedPath.startsWith("/v1/")) respond("""{"ok":true,"tts":{"mode":"relay","provider":"edge"},"stt":{"mode":"relay"}}""", HttpStatusCode.OK, json)
            else respond("""{"error":"not found"}""", HttpStatusCode.NotFound, json)
        }
        assertEquals(ApiServerVoiceSupport.Routes("v1/audio", tts = "edge"), onlyV1.support(access))
        assertEquals(listOf("/api/audio/voice-config", "/v1/audio/voice-config"), seen.map { it.url.encodedPath })
        assertTrue(seen.all { it.headers[HttpHeaders.Authorization] == "Bearer fixture-key-0123456789" })
    }

    @Test
    fun withoutThePluginItSaysSo(): Unit = runBlocking {
        val bare = voice { respond("""{"error":"not found"}""", HttpStatusCode.NotFound, json) }
        assertEquals(ApiServerVoiceSupport.Missing, bare.support(access))
        val down = voice { respond("""{"error":"x"}""", HttpStatusCode.InternalServerError, json) }
        assertIs<ApiServerVoiceSupport.Unknown>(down.support(access))
    }

    @Test
    fun theServerVoicesAReplyAndWritesSpeechDown(): Unit = runBlocking {
        val api = voice { request ->
            if (request.url.encodedPath.endsWith("/speak")) respond(speakReply(), HttpStatusCode.OK, json)
            else respond("""{"ok":true,"transcript":" hello there "}""", HttpStatusCode.OK, json)
        }
        val routes = ApiServerVoiceSupport.Routes("api/audio")
        val audio = api.speak(access, routes, "Hi")!!
        assertEquals("audio/wav", audio.mimeType)
        assertContentEquals(wav, audio.bytes)
        assertEquals("hello there", api.transcribe(access, routes, wav, "audio/wav"))
        val sent = HermesJson.parseToJsonElement((seen.last().body as OutgoingContent.ByteArrayContent).bytes().decodeToString()) as JsonObject
        assertTrue(sent["data_url"]!!.jsonPrimitive.content.startsWith("data:audio/wav;base64,"))
    }

    @Test
    fun withoutThePluginTheReplyGoesToThePhonesVoice(): Unit = runBlocking {
        val api = voice { error("no request without the plugin") }
        assertNull(api.speak(access, ApiServerVoiceSupport.Missing, "Hi"))
        assertNull(api.transcribe(access, ApiServerVoiceSupport.Missing, wav, "audio/wav"))
    }

    @Test
    fun theEnginePickedInSettingsComesFirst(): Unit = runBlocking {
        // voice4's speech server answered: the API server isn't asked.
        val server = object : ApiServerPickedVoice {
            override suspend fun voice(access: ApiServerAccess, text: String) = SpokenAudio(wav, "audio/wav")
        }
        assertEquals("audio/wav", voice(server) { error("not asked") }.speak(access, ApiServerVoiceSupport.Routes("api/audio"), "Hi")?.mimeType)

        // The speech server is picked but failed: the phone's voice, never the gateway's.
        val down = object : ApiServerPickedVoice {
            override suspend fun voice(access: ApiServerAccess, text: String): SpokenAudio? = null
            override fun exclusive() = true
        }
        assertNull(voice(down) { error("not asked") }.speak(access, ApiServerVoiceSupport.Routes("api/audio"), "Hi"))

        // Hermes is picked: the server's own voice.
        val hermes = object : ApiServerPickedVoice {
            override suspend fun voice(access: ApiServerAccess, text: String): SpokenAudio? = null
        }
        val api = voice(hermes) { respond(speakReply(), HttpStatusCode.OK, json) }
        assertEquals("audio/wav", api.speak(access, ApiServerVoiceSupport.Routes("api/audio"), "Hi")?.mimeType)
    }
}
