package dev.hermeskotlin.core.magpie

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.plugins.PluginsApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaygroundReplyTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val list = """
        {"schema":4,"fetched_at":"2026-12-10T12:00:00+00:00","errors":[],
         "chat":[["acme/model-a","Model A",0.15,0.6,128000],
                 ["acme/model-b","",3,15,null],
                 ["beta/model-c",null,null,null,32000],
                 ["odd"]],
         "speech":[{"id":"free-tts/voice-a","name":"voice-a","free":true},{"id":"acme-tts/voice-b","name":"voice-b","free":false}],
         "hermes_model":"acme/model-b"}
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(list).decodeMagpie<PlaygroundReply>()

    private fun api(engine: MockEngine) = createHttpClient(engine).let { MagpieApi(it, PluginsApi(it)) }

    @Test
    fun decodesChatRowsAndSpeechModels() {
        val r = reply()
        assertEquals(4, r.chat.size)
        val a = r.chat[0]
        assertEquals("acme/model-a", a.id)
        assertEquals("Model A", a.label)
        assertEquals(0.15, a.priceIn)
        assertEquals(0.6, a.priceOut)
        assertEquals(128_000L, a.context)
        assertEquals("acme/model-b", r.chat[1].label)
        assertEquals(false, r.chat[2].priced)
        assertNull(r.chat[3].context)
        assertEquals(true, r.speech[0].free)
        assertEquals("acme/model-b", r.hermesModel)
    }

    @Test
    fun picksHermesModelFirstAndSearches() {
        val r = reply()
        assertEquals(listOf("acme/model-b", "acme/model-a"), Playground.defaultModels(r))
        assertEquals(listOf("acme/model-a", "acme/model-b"), Playground.defaultModels(r.copy(hermesModel = "gone")))
        assertEquals(listOf("acme/model-a"), Playground.search(r.chat, "MODEL A").map { it.id })
        assertEquals(3, Playground.search(r.chat, "model").size)
        assertTrue(Playground.search(r.chat, "  ").isEmpty())
    }

    @Test
    fun estimatesTheMostARunCanCost() {
        val r = reply()
        // 40 characters of prompt → 10 tokens, + 8 for the frame.
        val e = Playground.estimate(listOf(r.model("acme/model-b"), r.model("beta/model-c")), "x".repeat(40), "", 400)
        assertEquals(18, e.tokensIn)
        assertEquals((18 * 3.0 + 400 * 15.0) / 1_000_000, e.cost, 1e-12)
        assertEquals(1, e.unknown)
    }

    @Test
    fun theChatBodyAsksToRunAndCapsItsParts() {
        val body = Playground.chatBody(listOf("a", "", "b", "c", "d"), "hello", "be brief", 5000)
        assertEquals(true, body["run"]!!.jsonPrimitive.boolean)
        assertEquals(listOf("a", "b", "c"), body["models"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(2000, body["max_tokens"]!!.jsonPrimitive.int)
        val speech = Playground.speechBody("free-tts/voice-a", " ", "y".repeat(400))
        assertEquals("alloy", speech["voice"]!!.jsonPrimitive.content)
        assertEquals(300, speech["text"]!!.jsonPrimitive.content.length)
        assertEquals(true, speech["run"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun runsAChatThroughThePluginAndReadsEachResult() = runTest {
        var path: String? = null
        var sent: String? = null
        val api = api(MockEngine {
            path = "${it.method.value} ${it.url.encodedPath}"
            sent = (it.body as? TextContent)?.text
            respond(
                """
                {"schema":4,"errors":[],"max_tokens":400,"results":[
                  {"model":"acme/model-a","ok":true,"ms":1200,"text":"Hi there.","reasoning":false,"in":20,"out":5,"cached":0,
                   "tps":4.2,"cost":0.000006,"finish":"stop","served":"acme/model-a"},
                  {"model":"acme/model-b","ok":true,"ms":800,"text":"Hello!","in":21,"out":3,"tps":3.8,"cost":0.0002,
                   "finish":"stop","served":"acme/model-b-2"},
                  {"model":"beta/model-c","ok":true,"ms":3000,"text":"","reasoning":true,"in":20,"out":400,"finish":"length"},
                  {"model":"gone/model","ok":false,"ms":150,"error":"404 model not found"}]}
                """.trimIndent(),
                HttpStatusCode.OK, json,
            )
        })
        val body = Playground.chatBody(listOf("acme/model-a", "acme/model-b"), "Say hi", "", 400)
        val result = assertIs<ApiResult.Success<JsonObject>>(api.post(url, Playground.CHAT_ROUTE, body))

        assertEquals("POST /api/plugins/magpie-stats/playground/chat", path)
        assertTrue(sent.orEmpty().contains("\"run\":true"), sent)
        val chat = result.value.decodeMagpie<PlaygroundChatReply>()
        assertEquals(400, chat.maxTokens)
        assertEquals(4, chat.results.size)
        val a = chat.results[0]
        assertEquals(20L, a.tokensIn)
        assertEquals(5L, a.tokensOut)
        assertTrue(a.answered)
        assertTrue(chat.results[2].cutOff && !chat.results[2].answered && chat.results[2].reasoning)
        assertEquals("404 model not found", chat.results[3].error)
        val best = Playground.best(chat.results)
        assertEquals("acme/model-b", best.fastest)
        assertEquals("acme/model-a", best.cheapest)
    }

    @Test
    fun aRefusedRunIsReadAsErrors() = runTest {
        val api = api(MockEngine {
            respond("""{"errors":["Pick at least one model and type a prompt."],"results":[]}""", HttpStatusCode.OK, json)
        })
        val result = assertIs<ApiResult.Success<JsonObject>>(api.post(url, Playground.CHAT_ROUTE, Playground.chatBody(emptyList(), "", "", 400)))
        assertTrue(result.value.decodeMagpie<PlaygroundChatReply>().results.isEmpty())
        assertEquals(listOf("Pick at least one model and type a prompt."), result.value.magpieErrors)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun speaksThroughThePluginAndDecodesTheAudio() = runTest {
        val audio = byteArrayOf(73, 68, 51, 4, 0, 0, 1, 2, 3)
        var sent: JsonObject? = null
        val api = api(MockEngine {
            sent = MagpieApi.parseReply((it.body as TextContent).text)
            respond(
                """{"errors":[],"ok":true,"mime":"audio/mpeg","bytes":${audio.size},"ms":640,"audio":"${Base64.encode(audio)}"}""",
                HttpStatusCode.OK, json,
            )
        })
        val result = assertIs<ApiResult.Success<JsonObject>>(
            api.post(url, Playground.SPEECH_ROUTE, Playground.speechBody("free-tts/voice-a", "nova", "Hello there")),
        )
        assertEquals("nova", sent!!["voice"]!!.jsonPrimitive.content)
        assertEquals(true, sent!!["run"]!!.jsonPrimitive.boolean)
        val spoken = result.value.decodeMagpie<PlaygroundSpeechReply>()
        assertEquals("audio/mpeg", spoken.mime)
        assertContentEquals(audio, spoken.audioBytes())

        val failed = MagpieApi.parseReply("""{"errors":["speech: 402 no credit"],"ok":false}""").decodeMagpie<PlaygroundSpeechReply>()
        assertNull(failed.audioBytes())
        assertNull(PlaygroundSpeechReply(ok = true, audio = "not base64!").audioBytes())
    }

    @Test
    fun aChatModelEncodesBackAsItsRow() {
        val row = MagpieApi.json.encodeToJsonElement(PlaygroundChatModel.serializer(), PlaygroundChatModel("x/y", "Y", 1.0, null, 10))
        assertEquals("""["x/y","Y",1.0,null,10]""", row.toString())
        assertEquals("x/y", MagpieApi.json.decodeFromJsonElement(PlaygroundChatModel.serializer(), row).id)
        // An object works too.
        val obj = MagpieApi.json.parseToJsonElement("""{"id":"x/z","name":"Z","in":"0.5"}""").jsonObject
        assertEquals(0.5, MagpieApi.json.decodeFromJsonElement(PlaygroundChatModel.serializer(), obj).priceIn)
    }
}
