package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.files.FilesManagerApi
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesManagerControllerTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun TestScope.controller(asked: MutableList<String>, answer: (String, String) -> Pair<HttpStatusCode, String>): Pair<FilesManagerController, IntArray> {
        val reloads = IntArray(1)
        val api = FilesManagerApi(createHttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            val line = "${request.method.value} ${request.url.encodedPath}"
            asked += line
            val (status, text) = answer(line, body)
            respond(text, status, json)
        }))
        return FilesManagerController(api, url, null, this, dir = { "/srv/app" }, reload = { reloads[0]++ }) to reloads
    }

    /** The mock engine answers on its own threads: let it, until the change has ended. */
    private suspend fun TestScope.settle(c: FilesManagerController) {
        repeat(400) {
            advanceUntilIdle()
            if (c.idle) return
            withContext(Dispatchers.Default) { delay(5) }
        }
        advanceUntilIdle()
    }

    @Test
    fun nothingIsDeletedUntilItIsConfirmed() = runTest {
        val asked = mutableListOf<String>()
        val (c, reloads) = controller(asked) { _, _ -> HttpStatusCode.OK to """{"ok":true}""" }
        val entry = FolderEntry("old.log", "/srv/app/old.log", dir = false)
        c.askDelete(entry)
        settle(c)
        assertTrue(asked.isEmpty())
        assertEquals(FilesConfirm.Delete(entry), c.confirm)

        c.confirmDelete()
        settle(c)
        assertEquals(listOf("DELETE /api/files"), asked)
        assertEquals(FilesNotice.Deleted("old.log"), c.notice)
        assertNull(c.confirm)
        assertEquals(1, reloads[0])
    }

    @Test
    fun aFolderWithThingsInItIsAskedAboutAgainBeforeEverythingGoes() = runTest {
        val asked = mutableListOf<String>()
        val (c, _) = controller(asked) { _, body ->
            if ("\"recursive\":false" in body) HttpStatusCode.Conflict to """{"detail":"not empty"}""" else HttpStatusCode.OK to "{}"
        }
        val folder = FolderEntry("build", "/srv/app/build", dir = true)
        c.askDelete(folder)
        c.confirmDelete()
        settle(c)
        assertEquals(FilesConfirm.DeleteAll(folder), c.confirm)
        c.confirmDelete()
        settle(c)
        assertEquals(FilesNotice.Deleted("build"), c.notice)
        assertEquals(2, asked.size)
    }

    @Test
    fun aFileAlreadyThereIsReplacedOnlyWhenTheUserSaysSo() = runTest {
        val asked = mutableListOf<String>()
        val (c, _) = controller(asked) { _, body ->
            if ("a.txt" in body && "name=\"overwrite\"\r\n\r\nfalse" in body) HttpStatusCode.Conflict to """{"detail":"File already exists"}"""
            else HttpStatusCode.OK to "{}"
        }
        val a = OutgoingAttachment("1", "a.txt", "text/plain", "a".encodeToByteArray())
        val b = OutgoingAttachment("2", "b.txt", "text/plain", "b".encodeToByteArray())
        c.upload(listOf(a, b))
        settle(c)
        val ask = c.confirm as FilesConfirm.Replace
        assertEquals("a.txt", ask.file.name)
        assertEquals(listOf("b.txt"), ask.rest.map { it.name })
        assertEquals(1, asked.size)

        // Keep it: the rest still go.
        c.answerReplace(false)
        settle(c)
        assertEquals(FilesNotice.Uploaded(1, "b.txt"), c.notice)
        assertEquals(2, asked.size)

        c.upload(listOf(a))
        settle(c)
        c.answerReplace(true)
        settle(c)
        assertEquals(FilesNotice.Uploaded(1, "a.txt"), c.notice)
    }

    @Test
    fun aBadNameNeverReachesTheGateway() = runTest {
        val asked = mutableListOf<String>()
        val (c, _) = controller(asked) { _, _ -> HttpStatusCode.OK to "{}" }
        c.newFolder("a/b")
        c.rename(FolderEntry("x", "/srv/app/x", false), "..")
        settle(c)
        assertTrue(asked.isEmpty())
        assertEquals(FilesNotice.BadName, c.notice)
    }

    @Test
    fun moveIsTakenOffTheMenuWhenTheGatewayCantMove() = runTest {
        val (c, _) = controller(mutableListOf()) { _, _ -> HttpStatusCode.NotFound to """{"detail":"Not Found"}""" }
        c.move(FolderEntry("x", "/srv/app/x", false), "/srv/other")
        settle(c)
        assertEquals(FilesNotice.MoveUnsupported, c.notice)
        assertEquals(false, c.canMove)
    }
}
