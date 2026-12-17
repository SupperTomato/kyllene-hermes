package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GatewayFoldersTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun aFolderIsListedFoldersFirstThroughTheProfile() = runTest {
        var asked: String? = null
        val folders = GatewayFolders(createHttpClient(MockEngine { request ->
            asked = "${request.url.encodedPath}?${request.url.encodedQuery}"
            respond(
                """{"entries":[
                  {"name":"README.md","path":"/srv/app/README.md","isDirectory":false},
                  {"name":"src","path":"/srv/app/src","isDirectory":true},
                  {"name":".github","path":"/srv/app/.github","isDirectory":true},
                  {"name":"build.gradle.kts","path":"/srv/app/build.gradle.kts","isDirectory":false}
                ]}""",
                HttpStatusCode.OK, json,
            )
        }))

        val contents = folders.list(url, "work", "/srv/app/")

        assertEquals("/api/fs/list?path=%2Fsrv%2Fapp&profile=work", asked)
        assertEquals(listOf(".github", "src", "build.gradle.kts", "README.md"), contents.entries.map { it.name })
        assertEquals(listOf(true, true, false, false), contents.entries.map { it.dir })
        assertEquals("/srv/app/src", contents.entries[1].path)
        assertNull(contents.problem)
    }

    @Test
    fun theGatewaysErrnoBecomesAProblem() = runTest {
        val folders = GatewayFolders(createHttpClient(MockEngine {
            respond("""{"entries":[],"error":"EACCES"}""", HttpStatusCode.OK, json)
        }))
        val contents = folders.list(url, null, "/root")
        assertEquals(FolderProblem.Denied, contents.problem)
        assertEquals(emptyList(), contents.entries)
    }

    @Test
    fun aGatewayWithoutTheRouteAndNoFallbackSaysItIsOld() = runTest {
        val folders = GatewayFolders(createHttpClient(MockEngine {
            respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
        }))
        assertEquals(FolderProblem.OldGateway, folders.list(url, null, "~").problem)
    }

    @Test
    fun theDefaultFolderAndGitRootAreReadAndAMissingRouteIsNull() = runTest {
        val folders = GatewayFolders(createHttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/fs/default-cwd" -> respond("""{"cwd":"/home/tester/work","branch":"main"}""", HttpStatusCode.OK, json)
                else -> respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
            }
        }))
        assertEquals("/home/tester/work", folders.defaultFolder(url, null))
        assertNull(folders.gitRoot(url, null, "/home/tester/work"))
    }

    @Test
    fun pathsGoUpAndDown() {
        assertEquals("/srv", GatewayFolders.parentOf("/srv/app/"))
        assertEquals("/", GatewayFolders.parentOf("/srv"))
        assertNull(GatewayFolders.parentOf("/"))
        assertEquals("~/", GatewayFolders.parentOf("~/code"))
        assertNull(GatewayFolders.parentOf("~"))
        assertEquals("~/code", GatewayFolders.join("~", "code"))
        assertEquals("/srv/app", GatewayFolders.join("/srv/", "app"))
        assertEquals("/app", GatewayFolders.join("/", "app"))
    }
}
