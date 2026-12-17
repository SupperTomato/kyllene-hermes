package dev.hermeskotlin.core.media

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class MediaApiWriteTextTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun writeTextPostsThePathAndContentInTheProfile() = runTest {
        var asked: String? = null
        val api = MediaApi(createHttpClient(MockEngine { request ->
            asked = "${request.method.value} ${request.url.encodedPath}?${request.url.encodedQuery} ${request.body.toByteArray().decodeToString()}"
            respond("""{"ok":true,"path":"/opt/data/SOUL.md","byteSize":12}""", HttpStatusCode.OK, json)
        }))

        val written = assertIs<ApiResult.Success<Long>>(api.writeText(url, "/opt/data/SOUL.md", "# Be kind\nö", "rin")).value

        assertEquals("""POST /api/fs/write-text?profile=rin {"path":"/opt/data/SOUL.md","content":"# Be kind\nö"}""", asked)
        assertEquals(12, written)
    }

    @Test
    fun aRefusedWriteSaysWhy() = runTest {
        val api = MediaApi(createHttpClient(MockEngine {
            respond("""{"detail":"Access to sensitive files is not allowed"}""", HttpStatusCode.Forbidden, json)
        }))

        val failed = assertIs<ApiResult.Failed>(api.writeText(url, "/root/.ssh/config", "x"))
        assertEquals(403, failed.status)
        assertEquals("Access to sensitive files is not allowed", failed.message)
    }
}
