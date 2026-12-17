package dev.hermeskotlin.core.roomsbots

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BrowserHandoffApiTest {

    private val url = GatewayUrl.parseOrNull("https://hermes.example.test")!!

    @Test
    fun openHandoffsAreReadForTheChatsIdsAndFinishSaysDoneOrCancelled() = runTest {
        val seen = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        val engine = MockEngine { request ->
            seen += "${request.method.value} ${request.url.encodedPath}?${request.url.encodedQuery}"
            if (request.method == HttpMethod.Post) bodies += when (val body = request.body) {
                is io.ktor.http.content.TextContent -> body.text
                is OutgoingContent.ByteArrayContent -> body.bytes().decodeToString()
                else -> ""
            }
            respond(
                if (request.method == HttpMethod.Get) """{"handoffs":[{"id":"h1","task_id":"t","reason":"Log in to the shop","created_at":1},{"reason":"no id"}],"browsers":[]}"""
                else """{"ok":true,"changed":true}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val api = BrowserHandoffApi(createHttpClient(engine, PersistentCookiesStorage(InMemoryKeyValueStore())))
        val open = api.open(url, listOf("stored", "", "live"))
        assertEquals(listOf(BrowserHandoff("h1", "Log in to the shop", "t")), (open as ApiResult.Success).value)
        assertTrue(seen.single().startsWith("GET /api/plugins/hermes-mobile/browser?"), seen.single())
        assertTrue("session=stored&session=live" in seen.single() && "hold=1" in seen.single(), seen.single())
        assertTrue(api.finish(url, "h1", done = true) is ApiResult.Success)
        api.finish(url, "h1", done = false)
        assertEquals("POST /api/plugins/hermes-mobile/handoffs/h1?", seen[1])
        assertEquals(listOf("""{"status":"done"}""", """{"status":"cancelled"}"""), bodies)
    }

    @Test
    fun anUnreadableAnswerIsNoHandoffs() {
        assertEquals(emptyList(), parseBrowserHandoffs("not json"))
        assertEquals(emptyList(), parseBrowserHandoffs("""{"handoffs":"x"}"""))
    }
}
