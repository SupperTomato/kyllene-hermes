package dev.hermeskotlin.core.skilltools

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
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** README snippets read into MCP servers, and per-tool filters. */
class McpImportTest {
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
    fun readmeSnippetsBecomeServers() {
        val json = McpImport.parse(
            """
            ```json
            {"mcpServers": {"files": {"command": "npx", "args": ["-y", "@modelcontextprotocol/server-filesystem", "/tmp"], "env": {"A": "1"}},
                            "remote": {"url": "https://mcp.example.com/mcp", "type": "http", "headers": {"Authorization": "Bearer T", "X-Team": "t"}}}}
            ```
            """.trimIndent(),
        )
        assertEquals(listOf("files", "remote"), json.map { it.name })
        assertEquals(listOf("-y", "@modelcontextprotocol/server-filesystem", "/tmp"), json[0].args)
        assertEquals(mapOf("A" to "1"), json[0].env)
        assertEquals("T", json[1].bearerToken)
        assertEquals(listOf("header X-Team"), json[1].dropped)
        val draft = json[1].toDraft()
        assertEquals("header", draft.auth)
        assertNull(draft.command)

        val one = McpImport.parse("""{"command": "uvx", "args": ["mcp-server-git", "--repository", "."]}""").single()
        assertEquals("git", one.name)

        val lines = McpImport.parse("npx -y @scope/server-github\nclaude mcp add notes -e TOKEN=x -- node ./notes-mcp.js --stdio\nhttps://api.linear.app/mcp\ndocker run -i --rm -e K=v ghcr.io/acme/weather-mcp:latest\npip install nothing")
        assertEquals(listOf("github", "notes", "linear", "weather"), lines.map { it.name })
        assertEquals("node", lines[1].command)
        assertEquals(mapOf("TOKEN" to "x"), lines[1].env)
        assertEquals("https://api.linear.app/mcp", lines[2].url)
        assertEquals(listOf("run", "-i", "--rm", "-e", "K=v", "ghcr.io/acme/weather-mcp:latest"), lines[3].args)

        val claudeUrl = McpImport.parse("claude mcp add --transport http sentry https://mcp.sentry.dev/mcp -H \"Authorization: Bearer abc\"")
        assertEquals("sentry", claudeUrl.single().name)

        val folded = McpImport.parse("npx -y \\\n  @scope/server-slack").single()
        assertEquals(listOf("-y", "@scope/server-slack"), folded.args)
        assertTrue(McpImport.parse("just words").isEmpty())
        assertNull(McpImport.tokenize("echo \"open"))
    }

    @Test
    fun toolFiltersFollowIncludeThenExclude() {
        val f = McpToolFilter.of(Json.parseToJsonElement("""{"include": ["a"], "exclude": ["b"]}"""))
        assertTrue(f.includeMode)
        assertTrue(f.enabled("a"))
        assertFalse(f.enabled("c"))
        val ex = McpToolFilter.of(Json.parseToJsonElement("""{"exclude": ["b"]}"""))
        assertTrue(ex.enabled("c"))
        assertFalse(ex.enabled("b"))
        assertTrue(McpToolFilter.of(null).enabled("x"))
        assertEquals(McpToolFilter(include = setOf("a")), McpToolFilter.choosing(listOf("a", "b"), setOf("a"), asInclude = true))
        assertEquals(McpToolFilter(exclude = setOf("b")), McpToolFilter.choosing(listOf("a", "b"), setOf("a"), asInclude = false))
    }
}
