package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Skill bundles: names, the CLI's output, REST and the CLI fallback. */
class SkillBundlesTest {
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
    fun bundleNamesAreChecked() {
        val existing = listOf(SkillBundle(name = "Research", slug = "research"))
        assertEquals("weekly-report", SkillBundlesApi.slugOf(" Weekly Report "))
        assertEquals(emptyList(), SkillBundlesApi.problems("Deep dive", listOf("a"), existing))
        assertEquals(listOf(BundleProblem.ReservedName), SkillBundlesApi.problems("goal", listOf("a"), existing))
        assertEquals(listOf(BundleProblem.Taken), SkillBundlesApi.problems("research", listOf("a"), existing))
        assertEquals(listOf(BundleProblem.Taken), SkillBundlesApi.problems("pdf", listOf("a"), existing, skillNames = setOf("pdf")))
        assertEquals(listOf(BundleProblem.NoName, BundleProblem.NoSkills), SkillBundlesApi.problems(" ", emptyList(), existing))
        assertEquals(
            listOf("-p", "work", "bundles", "create", "Deep dive", "--skill", "a", "--skill", "b", "--description", "d"),
            SkillBundlesApi.withProfile("work", SkillBundlesApi.createArgv("Deep dive", listOf("a", " ", "b"), "d", "")),
        )
    }

    @Test
    fun theBundlesTableIsReadBackFromRichOutput() {
        val list = """
            Skill Bundles (2)
            ┏━━━━━━━━━━━━━━━━━━━━━━┳━━━━━━━━━━━━━━━━━━━━━━┳━━━━━━━━┳━━━━━━━━━━━━━━━━━━━━━━━┓
            ┃ Command              ┃ Name                 ┃ Skills ┃ Description           ┃
            ┡━━━━━━━━━━━━━━━━━━━━━━╇━━━━━━━━━━━━━━━━━━━━━━╇━━━━━━━━╇━━━━━━━━━━━━━━━━━━━━━━━┩
            │ /research            │ Research             │      3 │ Load the research kit │
            │                      │                      │        │ with care             │
            │ /weekly-report-and-… │ weekly report and    │     12 │ Load 12 skills as a   │
            │                      │ more stuff           │        │ bundle                │
            └──────────────────────┴──────────────────────┴────────┴───────────────────────┘

            Bundles directory: /x/skill-bundles
        """.trimIndent()
        val rows = SkillBundlesApi.parseList(list)
        assertEquals(listOf("research", "weekly-report-and-more-stuff"), rows.map { it.slug })
        assertEquals("weekly report and more stuff", rows[1].name)
        assertEquals("Load the research kit with care", rows[0].description)

        val shown = SkillBundlesApi.parseShow("/research  Research\n  Load it\n  File: /x/research.yaml\n  Skills (2):\n    - arxiv\n    - pdf\n  Instruction:\n    Be brief")!!
        assertEquals(SkillBundle(name = "Research", slug = "research", skills = listOf("arxiv", "pdf"), instruction = "Be brief"), shown)
        assertNull(SkillBundlesApi.parseShow("Bundle 'x' not found."))
        assertFalse(CliExecResult(false, 0, "", null).blocked)
    }

    @Test
    fun bundlesFallBackToTheHermesCommandLineOnAStockGateway() = runTest {
        val argvs = mutableListOf<List<String>>()
        val cli = BundleCli { _, argv ->
            argvs += argv
            when (argv.dropWhile { it == "-p" || it == "work" }.getOrNull(1)) {
                "list" -> CliExecResult(false, 0, "│ /research │ Research │ 2 │ Kit │", null)
                "show" -> CliExecResult(false, 0, "/research  Research\n  Skills (2):\n    - a\n    - b", null)
                else -> CliExecResult(false, 0, "Created bundle", null)
            }
        }
        val api = SkillBundlesApi(fake(mutableListOf()) { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) }, cli)
        val list = assertIs<ApiResult.Success<List<SkillBundle>>>(api.list(url, "work")).value
        assertEquals(listOf(SkillBundle(name = "Research", slug = "research", skills = listOf("a", "b"), description = "Kit")), list)
        assertIs<ApiResult.Success<Unit>>(api.create(url, "work", "Deep", listOf("a"), "", ""))
        assertIs<ApiResult.Success<Unit>>(api.delete(url, "work", "Deep"))
        assertEquals(listOf("-p", "work", "bundles", "list"), argvs[0])
        assertEquals(listOf("-p", "work", "bundles", "show", "Research"), argvs[1])
        assertEquals(listOf("-p", "work", "bundles", "create", "Deep", "--skill", "a"), argvs[2])
        assertEquals(listOf("-p", "work", "bundles", "delete", "Deep"), argvs[3])

        val failing = SkillBundlesApi(fake(mutableListOf()) { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) }) { _, _ -> CliExecResult(false, 1, "Bundle already exists", null) }
        assertEquals("Bundle already exists", assertIs<ApiResult.Failed>(failing.create(url, null, "x", listOf("a"), "", "")).message)
    }

    @Test
    fun bundlesUseTheRestRoutesWhereThePatchIsInstalled() = runTest {
        val seen = mutableListOf<Seen>()
        val api = SkillBundlesApi(fake(seen) { respond("""{"bundles":[{"name":"R","slug":"r","skills":["a"]}]}""", HttpStatusCode.OK, json) }) { _, _ -> error("no CLI") }
        assertEquals("r", assertIs<ApiResult.Success<List<SkillBundle>>>(api.list(url, null)).value.single().slug)
        assertIs<ApiResult.Success<Unit>>(api.create(url, null, "R", listOf("a"), "", ""))
        assertEquals("a", seen[1].json()["skills"]!!.jsonArray.single().jsonPrimitive.content)
        // A missing bundle (the route's own 404) is not taken for a stock gateway.
        val gone = SkillBundlesApi(fake(mutableListOf()) { respond("""{"detail":"Bundle 'x' not found"}""", HttpStatusCode.NotFound, json) }) { _, _ -> error("no CLI") }
        assertIs<ApiResult.Failed>(gone.delete(url, null, "x"))
    }
}
