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

class MediaApiFilesTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun readTextAsksForThePathInTheProfile() = runTest {
        var asked: String? = null
        val api = MediaApi(createHttpClient(MockEngine { request ->
            asked = "${request.url.encodedPath}?${request.url.encodedQuery}"
            respond(
                """{"binary":false,"byteSize":900000,"language":"markdown","mimeType":"text/markdown","path":"/opt/a b.md","text":"# Hi","truncated":true}""",
                HttpStatusCode.OK, json,
            )
        }))

        val text = assertIs<ApiResult.Success<FileText>>(api.readText(url, "/opt/a b.md", "rin")).value

        assertEquals("/api/fs/read-text?path=%2Fopt%2Fa+b.md&profile=rin", asked)
        assertEquals(FileText("# Hi", 900_000, truncated = true, binary = false, language = "markdown"), text)
    }

    @Test
    fun aNewFolderIsAskedForByPath() = runTest {
        var asked: String? = null
        val api = MediaApi(createHttpClient(MockEngine { request ->
            asked = "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}"
            respond("""{"ok":true,"path":"/home/me/projects/site"}""", HttpStatusCode.OK, json)
        }))

        assertIs<ApiResult.Success<Unit>>(api.makeFolder(url, "~/projects/site"))
        assertEquals("""POST /api/files/mkdir {"path":"~/projects/site"}""", asked)
    }

    @Test
    fun aFolderTheGatewayRefusesSaysWhy() = runTest {
        val api = MediaApi(createHttpClient(MockEngine {
            respond("""{"detail":"A file already exists at that path"}""", HttpStatusCode.Conflict, json)
        }))

        assertEquals("A file already exists at that path", assertIs<ApiResult.Failed>(api.makeFolder(url, "/srv/a")).message)
    }

    @Test
    fun aFolderTheGatewayCantMakeSaysWhatItSaid() = runTest {
        val api = MediaApi(createHttpClient(MockEngine {
            respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
        }))

        val result = assertIs<ApiResult.Failed>(api.makeFolder(url, "/srv/a"))

        assertEquals(404, result.status)
        assertEquals("Not Found", result.message)
    }

    @Test
    fun plainTextHasNoLanguage() = runTest {
        val api = MediaApi(createHttpClient(MockEngine {
            respond("""{"binary":false,"byteSize":2,"language":"text","text":"hi","truncated":false}""", HttpStatusCode.OK, json)
        }))
        assertEquals(null, assertIs<ApiResult.Success<FileText>>(api.readText(url, "/a.txt")).value.language)
    }

    @Test
    fun aMissingFileIsReportedNotRetriedElsewhere() = runTest {
        val paths = mutableListOf<String>()
        val api = MediaApi(createHttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            respond("""{"detail":"File not found"}""", HttpStatusCode.NotFound, json)
        }))

        val result = assertIs<ApiResult.Failed>(api.download(url, "/gone.txt"))

        assertEquals(404, result.status)
        assertEquals(listOf("/api/fs/download"), paths)
    }

    @Test
    fun aProfilesFileIsOnlyAskedForThroughItsBackend() = runTest {
        val paths = mutableListOf<String>()
        val api = MediaApi(createHttpClient(MockEngine { request ->
            paths += "${request.url.encodedPath}?${request.url.encodedQuery}"
            respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
        }))

        val result = assertIs<ApiResult.Failed>(api.download(url, "/a.txt", "rin"))

        assertEquals("Not Found", result.message)
        assertEquals(listOf("/api/fs/download?path=%2Fa.txt&profile=rin"), paths)
    }

    @Test
    fun aFileOverTheCapIsRefusedWhileItStreams() = runTest {
        val api = MediaApi(createHttpClient(MockEngine { respond("x".repeat(2_000), HttpStatusCode.OK) }), maxDownloadBytes = 1_000)

        val result = assertIs<ApiResult.Failed>(api.download(url, "/big.bin"))

        assertEquals(413, result.status)
        assertEquals(MediaApi.TOO_LARGE, result.message)
    }

    @Test
    fun aFileAtTheCapComesWhole() = runTest {
        val api = MediaApi(createHttpClient(MockEngine { respond("x".repeat(1_000), HttpStatusCode.OK) }), maxDownloadBytes = 1_000)
        assertEquals(1_000, assertIs<ApiResult.Success<ByteArray>>(api.download(url, "/ok.bin")).value.size)
    }

    // `file()` backs an inline `MEDIA:`/`@image:` preview that loads with no user-facing "too large"
    // prompt first; unbounded, it was the path that reliably OOMed the app on a big attachment.

    @Test
    fun aManagedFileOverTheCapIsRefusedWhileItStreams() = runTest {
        val api = MediaApi(createHttpClient(MockEngine { respond("x".repeat(2_000), HttpStatusCode.OK) }), maxDownloadBytes = 1_000)

        val result = assertIs<ApiResult.Failed>(api.file(url, "/big.bin"))

        assertEquals(413, result.status)
        assertEquals(MediaApi.TOO_LARGE, result.message)
    }

    @Test
    fun aManagedFileAtTheCapComesWhole() = runTest {
        val api = MediaApi(createHttpClient(MockEngine { respond("x".repeat(1_000), HttpStatusCode.OK) }), maxDownloadBytes = 1_000)
        assertEquals(1_000, assertIs<ApiResult.Success<ByteArray>>(api.file(url, "/ok.bin")).value.size)
    }

    @Test
    fun aLockedDownManagedPictureFallsBackToTheMediaRoute() = runTest {
        val paths = mutableListOf<String>()
        val api = MediaApi(createHttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            when (request.url.encodedPath) {
                "/api/files/download" -> respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
                else -> respond("""{"data_url":"data:image/png;base64,aGk="}""", HttpStatusCode.OK, json)
            }
        }))

        val result = assertIs<ApiResult.Success<ByteArray>>(api.file(url, "/a.png"))

        assertEquals(listOf("/api/files/download", "/api/media"), paths)
        assertEquals("hi", result.value.decodeToString())
    }

    // `image()` decoded whatever `data_url` JSON the gateway sent with no size check at all; now it
    // reads through the same cap as `download()`/`file()` before touching the base64 payload.

    @Test
    fun anImageOverTheCapIsRefusedWhileItStreams() = runTest {
        val api = MediaApi(
            createHttpClient(MockEngine { respond("""{"data_url":"data:image/png;base64,${"x".repeat(2_000)}"}""", HttpStatusCode.OK, json) }),
            maxDownloadBytes = 1_000,
        )

        val result = assertIs<ApiResult.Failed>(api.image(url, "/big.png"))

        assertEquals(413, result.status)
        assertEquals(MediaApi.TOO_LARGE, result.message)
    }

    @Test
    fun anImageUnderTheCapDecodes() = runTest {
        val api = MediaApi(createHttpClient(MockEngine { respond("""{"data_url":"data:image/png;base64,aGk="}""", HttpStatusCode.OK, json) }), maxDownloadBytes = 1_000)

        val result = assertIs<ApiResult.Success<ByteArray>>(api.image(url, "/ok.png"))

        assertEquals("hi", result.value.decodeToString())
    }
}
