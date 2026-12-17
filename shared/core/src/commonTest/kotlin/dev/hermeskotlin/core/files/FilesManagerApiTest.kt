package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.gateway.GatewayUrl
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilesManagerApiTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Asked(val method: String, val path: String, val body: String)

    private fun api(asked: MutableList<Asked>, answer: (Asked) -> Pair<HttpStatusCode, String>) =
        FilesManagerApi(createHttpClient(MockEngine { request ->
            val seen = Asked(request.method.value, "${request.url.encodedPath}${request.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" } ?: ""}", request.body.toByteArray().decodeToString())
            asked += seen
            val (status, body) = answer(seen)
            respond(body, status, json)
        }))

    @Test
    fun aNewFolderIsMadeWhereItIsAsked() = runTest {
        val asked = mutableListOf<Asked>()
        val result = api(asked) { HttpStatusCode.OK to """{"ok":true}""" }.makeFolder(url, "/srv/app/notes")
        assertEquals(FilesOpResult.Done, result)
        assertEquals("POST /api/files/mkdir", asked.single().let { "${it.method} ${it.path}" })
        assertTrue("\"path\":\"/srv/app/notes\"" in asked.single().body)
    }

    @Test
    fun renameGoesThroughTheProfileAndAnOldGatewaySaysItCant() = runTest {
        val asked = mutableListOf<Asked>()
        val done = api(asked) { HttpStatusCode.OK to """{"ok":true,"path":"/srv/b.txt"}""" }.rename(url, "work", "/srv/a.txt", "b.txt")
        assertEquals(FilesOpResult.Done, done)
        assertEquals("/api/fs/rename?profile=work", asked.single().path)
        assertTrue("\"name\":\"b.txt\"" in asked.single().body)

        val old = api(mutableListOf()) { HttpStatusCode.NotFound to """{"detail":"Not Found"}""" }.rename(url, null, "/srv/a.txt", "b.txt")
        assertTrue(old is FilesOpResult.NotSupported)
        val ssh = api(mutableListOf()) { HttpStatusCode.NotImplemented to """{"code":"rename_backend_unsupported","detail":"Not for docker"}""" }
            .rename(url, null, "/srv/a.txt", "b.txt")
        assertEquals(FilesOpResult.NotSupported("Not for docker"), ssh)
        val missing = api(mutableListOf()) { HttpStatusCode.NotFound to """{"detail":"Path not found"}""" }.rename(url, null, "/srv/a.txt", "b.txt")
        assertEquals(FilesOpResult.Failed("Path not found"), missing)
    }

    @Test
    fun deleteOfAFolderWithThingsInItIsAskedAgain() = runTest {
        val asked = mutableListOf<Asked>()
        val api = api(asked) { seen ->
            if ("\"recursive\":false" in seen.body) HttpStatusCode.Conflict to """{"detail":"Could not delete path: not empty"}"""
            else HttpStatusCode.OK to """{"ok":true}"""
        }
        assertEquals(FilesOpResult.NotEmpty, api.delete(url, "/srv/old", recursive = false))
        assertEquals(FilesOpResult.Done, api.delete(url, "/srv/old", recursive = true))
        assertEquals(listOf("DELETE", "DELETE"), asked.map { it.method })
        assertEquals("/api/files", asked[1].path)
    }

    @Test
    fun anUploadDoesNotReplaceWithoutBeingTold() = runTest {
        val asked = mutableListOf<Asked>()
        val api = api(asked) { seen ->
            if ("name=\"overwrite\"\r\n\r\nfalse" in seen.body) HttpStatusCode.Conflict to """{"detail":"File already exists"}"""
            else HttpStatusCode.OK to """{"ok":true}"""
        }
        val file = OutgoingAttachment("a", "photo.png", "image/png", byteArrayOf(1, 2, 3))
        var sent = 0L
        assertEquals(FilesOpResult.Exists, api.upload(url, "/srv/pics", file, overwrite = false))
        assertEquals(FilesOpResult.Done, api.upload(url, "/srv/pics", file, overwrite = true) { sent = it })
        assertEquals(3L, sent)
        assertEquals("/api/files/upload-stream", asked.last().path)
        assertTrue("/srv/pics/photo.png" in asked.last().body)
    }

    @Test
    fun moveIsLeftOffOnAGatewayWithoutThePatch() = runTest {
        val result = api(mutableListOf()) { HttpStatusCode.MethodNotAllowed to """{"detail":"Method Not Allowed"}""" }.move(url, "/srv/a.txt", "/srv/b")
        assertTrue(result is FilesOpResult.NotSupported)
        val asked = mutableListOf<Asked>()
        assertEquals(FilesOpResult.Done, api(asked) { HttpStatusCode.OK to """{"ok":true}""" }.move(url, "/srv/a.txt", "/srv/b"))
        assertTrue("\"to_dir\":\"/srv/b\"" in asked.single().body)
    }

    @Test
    fun namesWithFoldersInThemAreRefused() {
        assertTrue(FilesManagerApi.validName("notes 2.md"))
        assertFalse(FilesManagerApi.validName("a/b"))
        assertFalse(FilesManagerApi.validName(".."))
        assertFalse(FilesManagerApi.validName("  "))
    }
}
