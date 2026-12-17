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
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Claude Code and Codex chats on the gateway's machine: listed with their source and folder, searched, previewed. */
class ForeignImportTest {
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
    fun foreignChatsReadTheirSourceFolderAndPreview() {
        val page = ForeignSessionsApi.parseForeign(
            Json.parseToJsonElement(
                """{"sessions":[{"id":"x1","source":"codex","label":"Codex","title":"Fix build","cwd":"/src/app","mtime":1700000000.5,"turn_count":4,"excerpt":"make it build"},
                    {"id":"x2","source":"claude","label":"Claude Code","title":"","turn_count":2,"excerpt":"notes"}],"next_offset":25,"host":"h","unreadable":1}""",
            ).jsonObject,
        )
        assertEquals("codex", page.sessions[0].source)
        assertEquals("/src/app", page.sessions[0].cwd)
        assertEquals(1, page.unreadable)
        assertEquals("Claude Code", page.sessions[1].title)
        assertEquals(listOf("x1"), ForeignSessionsApi.search(page.sessions, "SRC/app").map { it.id })
        assertEquals(2, ForeignSessionsApi.search(page.sessions, " ").size)

        val preview = ForeignSessionsApi.parsePreview(
            Json.parseToJsonElement("""{"messages":[{"role":"user","content":"hi"},{"role":"assistant","content":"hello"}],"total":60,"truncated":true,"already_imported":"s9","cwd":"/src"}""").jsonObject,
        )
        assertEquals(2, preview.turns.size)
        assertEquals("s9", preview.alreadyImported)
        assertTrue(preview.truncated)
    }
}
