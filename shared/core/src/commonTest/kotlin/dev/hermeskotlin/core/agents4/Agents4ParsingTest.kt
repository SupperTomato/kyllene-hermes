package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.skilltools.SkillsExtrasApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Agents4ParsingTest {

    private val url = GatewayUrl.parse("https://gw.fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun obj(text: String) = HermesJson.parseToJsonElement(text) as JsonObject

    // ---- session changes ----

    @Test
    fun sessionDiffParsesAndKnowsWhenItWasCut() {
        val changes = SessionChanges.parse(obj("""{"enabled":true,"success":true,"stat":" a.py | 2 +-\n 1 file changed","diff":"--- a/a.py\n+++ b/a.py\n@@ -1 +1 @@\n-x\n+y","diff_lines":40,"empty":false}"""))
        assertTrue(changes.enabled)
        assertFalse(changes.empty)
        assertTrue(changes.cut)
        assertTrue(changes.diff.diff.contains("+y"))
    }

    @Test
    fun sessionDiffOffEmptyAndFailed() {
        assertFalse(SessionChanges.parse(obj("""{"enabled":false}""")).enabled)
        assertTrue(SessionChanges.parse(obj("""{"enabled":true,"success":true,"stat":"","diff":"","diff_lines":0,"empty":true}""")).empty)
        assertEquals("no checkpoints", SessionChanges.parse(obj("""{"enabled":true,"success":false,"error":"no checkpoints"}""")).diff.error)
    }

    @Test
    fun verificationReadsTheEvidenceAndKnowsWhatsWorthShowing() {
        val v = SessionVerification.parse(obj("""{"verification":{"status":"passed","root":"/w","changed_paths":["a.py"],
            "evidence":{"command":"pytest -q","kind":"test","scope":"targeted","exit_code":0,"output_summary":"3 passed","created_at":"2026-12-01T10:00:00Z"}}}"""))!!
        assertTrue(v.passed && v.worthShowing)
        assertEquals("pytest -q", v.command)
        assertEquals(listOf("a.py"), v.changedPaths)
        assertFalse(SessionVerification.parse(obj("""{"verification":{"status":"not_applicable","evidence":null}}"""))!!.worthShowing)
        assertTrue(SessionVerification.parse(obj("""{"verification":{"status":"unverified"}}"""))!!.worthShowing)
        assertNull(SessionVerification.parse(obj("""{}""")))
    }

    // ---- forget a topic ----

    private val graph = """{"nodes":[
        {"id":"web-scraper","label":"web-scraper","kind":"skill"},
        {"id":"memory:memory:0:aaaaaaaaaaaa","label":"Dentist","kind":"memory","memorySource":"memory"},
        {"id":"memory:profile:1:bbbbbbbbbbbb","label":"Prefers short replies","kind":"memory","memorySource":"profile"}],
        "memory":[
        {"source":"memory","title":"Dentist","body":"Dentist appointment moved to Friday at the fixture clinic","fingerprint":"aaaaaaaaaaaa"},
        {"source":"profile","title":"Prefers short replies","body":"Prefers short replies; no dentist talk","fingerprint":"bbbbbbbbbbbb"}]}"""

    @Test
    fun graphEntriesCarryTheirTextAndIds() {
        val entries = ForgetTopic.parseGraphForTest(graph, ForgetTopicBot("ops", "Ops"))
        assertEquals(listOf("memory:memory:0:aaaaaaaaaaaa", "memory:profile:1:bbbbbbbbbbbb"), entries.map { it.id })
        assertEquals("profile", entries[1].source)
        assertTrue(entries[0].body.contains("Friday"))
        assertEquals("ops", entries[0].profile)
    }

    @Test
    fun everyTermMustMatchAndQuotedPhrasesStayWhole() {
        val entries = ForgetTopic.parseGraphForTest(graph, ForgetTopicBot(null, "Hermes"))
        assertEquals(listOf("dentist", "appointment"), forgetTopicTerms("Dentist appointment"))
        assertEquals(listOf("short replies"), forgetTopicTerms("\"short replies\""))
        assertTrue(forgetTopicScore(entries[0], forgetTopicTerms("dentist appointment")) > 0)
        assertEquals(0, forgetTopicScore(entries[1], forgetTopicTerms("dentist appointment")))
        assertTrue(forgetTopicScore(entries[1], forgetTopicTerms("dentist")) > 0)
        assertTrue(forgetTopicTerms(" a ").isEmpty())
    }

    @Test
    fun searchAcrossBotsThenForgetOnlyThePicked() = runTest {
        val deleted = mutableListOf<String>()
        val client = createHttpClient(MockEngine { request ->
            when {
                request.method == HttpMethod.Get && request.url.encodedPath.endsWith("api/learning/graph") -> {
                    if (request.url.parameters["profile"] == "broken") respond("nope", HttpStatusCode.InternalServerError) else respond(graph, HttpStatusCode.OK, json)
                }
                request.method == HttpMethod.Delete -> {
                    deleted += request.url.parameters["profile"].orEmpty()
                    respond("""{"ok":true,"message":"removed"}""", HttpStatusCode.OK, json)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        val forget = ForgetTopic(client, dev.hermeskotlin.core.journey.JourneyApi(client))
        val result = forget.search(url, listOf(ForgetTopicBot(null, "Hermes"), ForgetTopicBot("ops", "Ops"), ForgetTopicBot("broken", "Broken")), "dentist")

        assertEquals(4, result.matches.size)
        assertEquals(listOf("Broken"), result.unreadable)
        // The title match ranks first.
        assertEquals("Dentist", result.matches.first().title)

        val picked = result.matches.filter { it.profile == "ops" && it.source == "memory" }
        val report = forget.forget(url, picked)
        assertEquals(1, report.removed)
        assertEquals(listOf("ops"), deleted)
    }

    // ---- learned this week ----

    @Test
    fun learnedFromThePluginSplitsNewFromImproved() = runTest {
        val api = LearnedSkillsApi(createHttpClient(MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("luna-skill-learning/health") -> respond("""{"status":"ok","version":1,"ledger":true}""", HttpStatusCode.OK, json)
                request.url.encodedPath.endsWith("luna-skill-learning/recent") -> respond(
                    """{"since":"2026-12-11T00:00:00+00:00","ledger":true,
                    "skills":[{"name":"csv-tidy","created_by":"agent","created_at":"2026-12-17T09:00:00+00:00","patch_count":0,"use_count":2,"new":true},
                              {"name":"git-flow","created_by":null,"patch_count":3,"last_patched_at":"2026-12-16T09:00:00+00:00","use_count":9,"new":false}],
                    "changes":[{"id":"e1","ts":"2026-12-16T09:00:00+00:00","actor":"agent","action":"patch","skill":"git-flow","diff":"-a\n+b","truncated":false}]}""",
                    HttpStatusCode.OK, json,
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }))
        val week = assertIs<ApiResult.Success<LearnedSkills>>(api.week(url, null, nowEpochSeconds = 1_797_000_000)).value
        assertTrue(week.fromPlugin)
        assertEquals(listOf("csv-tidy"), week.created.map { it.name })
        assertEquals(listOf("git-flow"), week.improved.map { it.name })
        assertEquals(2, week.count)
        assertEquals("+b", week.changesOf("git-flow").single().diff.lines().last())
    }

    @Test
    fun withoutThePluginTheGraphsOwnSkillsActiveThisWeekStandIn() = runTest {
        val now = 1_797_000_000L
        val api = LearnedSkillsApi(createHttpClient(MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("api/learning/graph") -> respond(
                    """{"nodes":[
                    {"id":"mine","label":"mine","kind":"skill","timestamp":${now - 3600},"createdBy":"agent","useCount":1,"state":"active"},
                    {"id":"taught","label":"taught","kind":"skill","timestamp":${now - 7200},"createdBy":"learn","useCount":0,"state":"active"},
                    {"id":"hub","label":"hub","kind":"skill","timestamp":${now - 60},"createdBy":null,"useCount":4,"state":"active"},
                    {"id":"old","label":"old","kind":"skill","timestamp":${now - 30 * 86400},"createdBy":"agent","useCount":1,"state":"active"},
                    {"id":"memory:memory:0:x","label":"m","kind":"memory","timestamp":${now},"createdBy":"memory"}]}""",
                    HttpStatusCode.OK, json,
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }))
        val week = assertIs<ApiResult.Success<LearnedSkills>>(api.week(url, null, nowEpochSeconds = now)).value
        assertFalse(week.fromPlugin)
        assertEquals(listOf("mine", "taught"), week.improved.map { it.name })
        assertTrue(week.changes.isEmpty())
    }

    @Test
    fun ledgerTimesParseWithOrWithoutAZone() {
        assertEquals(learnedEpochSeconds("2026-12-16T09:00:00+00:00"), learnedEpochSeconds("2026-12-16T09:00:00"))
        assertNull(learnedEpochSeconds("soon"))
    }

    // ---- the Luna skill ----

    @Test
    fun theSkillTextIsValidAndHoldsNothingPersonal() {
        val text = LunaSkill.TEXT
        assertTrue(text.startsWith("---\nname: luna-app\ndescription: "))
        assertTrue(text.contains(LunaSkill.VERSION_MARK))
        assertTrue(text.substringAfter("---\n").substringAfter("---\n").isNotBlank())
        // No address, host, mail or key: the skill is the same for everyone.
        assertFalse(Regex("""https?://|@[a-z0-9-]+\.|\b\d{1,3}(\.\d{1,3}){3}\b|\.ts\.net|sk-[A-Za-z0-9]""").containsMatchIn(text))
        assertTrue(text.length < 20_000)
    }

    @Test
    fun skillStateInstallAndTheOneTimeOffer() = runTest {
        var created: String? = null
        var installed = false
        val api = SkillsExtrasApi(createHttpClient(MockEngine { request ->
            when {
                request.method == HttpMethod.Get && request.url.encodedPath.endsWith("api/skills/content") ->
                    if (installed) respond("""{"name":"luna-app","content":${kotlinx.serialization.json.JsonPrimitive(LunaSkill.TEXT)}}""", HttpStatusCode.OK, json)
                    else respond("""{"detail":"Skill 'luna-app' not found."}""", HttpStatusCode.NotFound, json)
                request.method == HttpMethod.Post && request.url.encodedPath.endsWith("api/skills") -> {
                    created = (request.body as? io.ktor.http.content.TextContent)?.text.orEmpty()
                    installed = true
                    respond("""{"success":true,"message":"Skill 'luna-app' created."}""", HttpStatusCode.OK, json)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }))
        val skill = LunaSkill(api, InMemoryKeyValueStore())

        assertEquals(LunaSkillState.Missing, skill.state(url))
        assertFalse(skill.offered(url))
        assertIs<ApiResult.Success<Unit>>(skill.install(url))
        assertTrue(created!!.contains("\"name\":\"luna-app\"") && created!!.contains("\"category\":\"apps\""))
        assertEquals(LunaSkillState.Installed, skill.state(url))
        skill.markOffered(url, accepted = true)
        assertTrue(skill.offered(url))
        assertFalse(skill.offered(GatewayUrl.parse("https://other.fixture.example")))
    }
}
