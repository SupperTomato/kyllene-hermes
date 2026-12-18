package dev.hermeskotlin.core.plugins

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Research note [173]: a board still shows where the gateway's GenUI serves no drawn page, and says what's missing. */
class GenUiBoardTextTest {
    private val url = GatewayUrl.parse("https://fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val html = headersOf(HttpHeaders.ContentType to listOf("text/html"), "X-Hermes-GenUI-Page" to listOf("1"))
    private val hermesNotFound = """{"detail":"Not Found"}"""
    private val genUiNotFound = """{"error":"not found"}"""

    @Test
    fun aReleaseWithoutThePageRouteShowsTheBoardAsItsMarkdown() = runTest {
        val seen = mutableListOf<String>()
        createHttpClient(MockEngine { request ->
            seen += request.url.encodedPath.substringAfter("/blocks/") + "?" + request.url.encodedQuery
            if (request.url.encodedPath.endsWith("/page")) respond(hermesNotFound, HttpStatusCode.NotFound, json)
            else respond("""{"markdown":"**Kyoto**\n\nDays: 3"}""", headers = json)
        }).use { client ->
            assertEquals(GenUiPage.Text("**Kyoto**\n\nDays: 3"), GenUiApi(client).board(url, "work", "7f3a09bc"))
            assertEquals(listOf("7f3a09bc/page?profile=work", "7f3a09bc/markdown?profile=work"), seen)
        }
    }

    @Test
    fun aDrawnPageNeedsNoText() = runTest {
        var calls = 0
        createHttpClient(MockEngine { calls++; respond("<p>Board</p>", headers = html) }).use { client ->
            assertIs<GenUiPage.Ready>(GenUiApi(client).board(url, null, "7f3a09bc"))
            assertEquals(1, calls)
        }
    }

    @Test
    fun aGoneBoardAndAMissingPluginSayWhichItIs() = runTest {
        createHttpClient(MockEngine { request ->
            when (request.url.encodedPath.substringAfter("/blocks/")) {
                "0badc0de/page" -> respond(genUiNotFound, HttpStatusCode.NotFound, json)
                else -> respond(hermesNotFound, HttpStatusCode.NotFound, json)
            }
        }).use { client ->
            val api = GenUiApi(client)
            // GenUI itself says the board is gone: no text to fall back on.
            assertEquals(GenUiPage.Missing, api.board(url, null, "0badc0de"))
            // Nothing at either route: GenUI isn't on the gateway.
            assertEquals(GenUiPage.PluginMissing, api.board(url, null, "7f3a09bc"))
        }
    }

    @Test
    fun aRendererThatIsDownFallsBackAndAnOddAnswerStaysAFailure() = runTest {
        createHttpClient(MockEngine { request ->
            val path = request.url.encodedPath.substringAfter("/blocks/")
            when {
                path.endsWith("/page") -> respond("""{"error":"board page unavailable"}""", HttpStatusCode.ServiceUnavailable, json)
                path.startsWith("11111111") -> respond(genUiNotFound, HttpStatusCode.NotFound, json)
                path.startsWith("22222222") -> respond("<html>sign in</html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
                path.startsWith("33333333") -> respond("""{"markdown":42}""", headers = json)
                else -> respond("""{"markdown":"# Board"}""", headers = json)
            }
        }).use { client ->
            val api = GenUiApi(client)
            assertEquals(GenUiPage.Text("# Board"), api.board(url, null, "7f3a09bc"))
            assertEquals(GenUiPage.Missing, api.board(url, null, "11111111"))
            assertEquals(GenUiPage.NotServed, api.board(url, null, "22222222"))
            assertEquals(GenUiPage.NotServed, api.board(url, null, "33333333"))
        }
    }

    @Test
    fun aVeryLongBoardIsShortenedAtALineAndSaysSo() = runTest {
        val long = (1..5_000).joinToString("\n") { "| row $it | value |" }
        createHttpClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/page")) respond(hermesNotFound, HttpStatusCode.NotFound, json)
            else respond(kotlinx.serialization.json.buildJsonObject { put("markdown", kotlinx.serialization.json.JsonPrimitive(long)) }.toString(), headers = json)
        }).use { client ->
            val text = assertIs<GenUiPage.Text>(GenUiApi(client).board(url, null, "7f3a09bc"))
            assertTrue(text.cut)
            assertTrue(text.markdown.length <= 40_000)
            assertTrue(text.markdown.endsWith("value |"))
        }
    }

    @Test
    fun anExpiredSignInIsSaidAsSuch() = runTest {
        createHttpClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/page")) respond(hermesNotFound, HttpStatusCode.NotFound, json)
            else respond("", HttpStatusCode.Unauthorized)
        }).use { client ->
            assertEquals(GenUiPage.SignInRequired, GenUiApi(client).board(url, null, "7f3a09bc"))
        }
    }
}
