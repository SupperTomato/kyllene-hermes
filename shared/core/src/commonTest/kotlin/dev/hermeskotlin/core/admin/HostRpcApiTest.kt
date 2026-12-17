package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The Hermes command line (`cli.exec`) and the agent's browser over CDP (`browser.manage`): what's sent and read. */
class HostRpcApiTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Seen(val method: HttpMethod, val path: String, val query: String, val body: String)

    private fun fake(seen: MutableList<Seen>, answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        createHttpClient(MockEngine { request ->
            seen += Seen(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            answer(request)
        })

    private fun Seen.json(): JsonObject = Json.parseToJsonElement(body).jsonObject

    @Test
    fun aTypedCommandLineBecomesWords() {
        assertEquals(listOf("status"), CliExecApi.argv("hermes status"))
        assertEquals(listOf("cron", "list"), CliExecApi.argv("  cron   list "))
        assertEquals(listOf("chat", "-q", "hello there"), CliExecApi.argv("chat -q \"hello there\""))
        assertEquals(listOf("config", "set", "a", ""), CliExecApi.argv("config set a ''"))
        assertEquals(emptyList(), CliExecApi.argv("   "))
        val params = CliExecApi.params(listOf("status"), "work", 120)
        assertEquals(120, params["timeout"]!!.jsonPrimitive.int)
        assertEquals("work", params["profile"]!!.jsonPrimitive.content)
        assertEquals("status", params["argv"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun cliExecAnswersAreRead() {
        val ok = CliExecApi.parse(Json.parseToJsonElement("""{"blocked":false,"code":0,"output":"fine"}"""))
        val refused = CliExecApi.parse(Json.parseToJsonElement("""{"blocked":true,"code":-1,"output":"","hint":"interactive"}"""))

        assertEquals(CliExecResult(false, 0, "fine", null), ok)
        assertTrue(refused.blocked)
        assertEquals("interactive", refused.hint)
    }

    @Test
    fun browserManageParamsAndAnswers() {
        assertEquals("http://127.0.0.1:9222", BrowserCdpApi.params("connect", "http://127.0.0.1:9222", null)["url"]!!.jsonPrimitive.content)
        assertEquals("null", BrowserCdpApi.params("disconnect", "x", "p")["url"].toString())
        val state = BrowserCdpApi.parse(Json.parseToJsonElement("""{"connected":true,"url":"ws://h:9222/devtools","messages":["attached"]}"""))
        assertTrue(state.connected)
        assertEquals(listOf("attached"), state.messages)
        assertTrue(BrowserCdpApi.plausibleEndpoint("http://127.0.0.1:9222"))
        assertTrue(BrowserCdpApi.plausibleEndpoint("ws://host:9222/devtools/browser/abc"))
        assertTrue(BrowserCdpApi.plausibleEndpoint("localhost:9222"))
        assertFalse(BrowserCdpApi.plausibleEndpoint("http:///x"))
        assertFalse(BrowserCdpApi.plausibleEndpoint("not a url"))
    }
}
