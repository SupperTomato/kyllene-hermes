package dev.hermeskotlin.core.replycards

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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyCardsPrApiTest {
    private val url = GatewayUrl.parse("https://hermes.example.test")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val notFound = """{"detail":"Not Found"}"""

    @Test
    fun thePluginGivesStateBranchAndChecks() = runTest {
        val paths = ArrayList<String>()
        val api = ReplyCardsPrApi(createHttpClient(MockEngine { request ->
            paths += request.url.encodedPath + "?" + request.url.encodedQuery
            when (request.url.encodedPath) {
                "/api/plugins/kyllene-reply-cards/pr" -> respond(
                    """{"ghReady":true,"branch":"fix","pr":{"number":7,"title":"Fix it","state":"open","draft":false,"url":"https://github.com/o/r/pull/7","headRef":"fix","baseRef":"main","additions":3,"deletions":1,"changedFiles":2,"checks":{"passed":2,"failed":1,"pending":0,"skipped":0,"total":3,"failing":["lint"]}}}""",
                    HttpStatusCode.OK, json,
                )
                "/api/plugins/kyllene-reply-cards/prs" -> respond("""{"prs":[{"number":7,"title":"Fix it","state":"open","url":"https://github.com/o/r/pull/7"},{"number":9,"title":"Other","state":"open","url":"https://github.com/o/r/pull/9"}]}""", HttpStatusCode.OK, json)
                else -> respond(notFound, HttpStatusCode.NotFound, json)
            }
        }))
        val found = assertIs<PullRequestStatus.Found>(api.status(url, "/work/repo"))
        assertEquals("o/r", found.pr.repo)
        assertEquals(listOf("lint"), found.pr.checks?.failing)
        assertEquals(listOf(9), found.others.map { it.number })
        assertTrue(found.withPlugin)
        assertTrue(paths.first().contains("path=%2Fwork%2Frepo"))
    }

    @Test
    fun withoutThePluginTheGatewaysGitRoutesAnswerWithoutChecks() = runTest {
        val api = ReplyCardsPrApi(createHttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/git/review/ship-info" -> respond("""{"ghReady":true,"pr":{"url":"https://github.com/o/r/pull/12","state":"OPEN","number":12}}""", HttpStatusCode.OK, json)
                "/api/git/status" -> respond("""{"branch":"feature","defaultBranch":"main"}""", HttpStatusCode.OK, json)
                "/api/git/github-pr" -> respond("""{"owner":"o","repo":"r","number":12,"title":"Feature","state":"draft","headRef":"feature","baseRef":"main","additions":10,"deletions":2,"changedFiles":3}""", HttpStatusCode.OK, json)
                else -> respond(notFound, HttpStatusCode.NotFound, json)
            }
        }))
        val found = assertIs<PullRequestStatus.Found>(api.status(url, "/w"))
        assertEquals("Feature", found.pr.title)
        assertEquals("draft", found.pr.state)
        assertNull(found.pr.checks)
        assertEquals("feature", found.branch)
    }

    @Test
    fun missingSupportIsSaid() = runTest {
        val none = ReplyCardsPrApi(createHttpClient(MockEngine { respond(notFound, HttpStatusCode.NotFound, json) }))
        assertIs<PullRequestStatus.Unsupported>(none.status(url, "/w"))
        val noGh = ReplyCardsPrApi(createHttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/api/git/review/ship-info") respond("""{"ghReady":false,"pr":null}""", HttpStatusCode.OK, json)
            else respond(notFound, HttpStatusCode.NotFound, json)
        }))
        assertIs<PullRequestStatus.GitHubNotReady>(noGh.status(url, "/w"))
        assertEquals("o" to "r", ReplyCardsPrApi.ownerRepo("https://github.com/o/r/pull/3"))
        assertNull(ReplyCardsPrApi.ownerRepo("https://github.com/o/r/issues/3"))
    }
}
