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

/** Guided authoring: the drafted SKILL.md and the secret and raw-value checks. */
class SkillAuthoringTest {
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
    fun aCleanRoutineDraftsASkill() {
        val answers = SkillAnswers(
            name = "weekly-report",
            whenToUse = "When I ask for my weekly status report",
            steps = listOf("1. Open the project tracker", "- Collect what closed this week", "", "Write a short summary"),
            doneWhen = "The summary is in the team channel",
            askWhen = "",
        )
        assertTrue(SkillDraft.problems(answers).isEmpty())
        val md = SkillDraft.build(answers)
        assertTrue(md.startsWith("---\nname: weekly-report\ndescription: \"Use when I ask for my weekly status report.\""), md)
        assertTrue("1. Open the project tracker\n2. Collect what closed this week\n3. Write a short summary" in md, md)
        assertTrue("## Done When\n\nThe summary is in the team channel" in md)
        assertTrue(SkillDraft.sameContent(md, "\uFEFF" + md.replace("\n", "\r\n") + "\n"))
        assertFalse(SkillDraft.sameContent(md, md + "x"))
        assertEquals("weekly-report", SkillDraft.suggestName("Weekly Report!"))
    }

    @Test
    fun secretsAndRawValuesAreRefused() {
        fun kindOf(step: String) = SkillDraft.problems(SkillAnswers("x", "When asked", listOf(step), "", "")).firstOrNull()?.kind
        assertEquals(SkillProblemKind.Secret, kindOf("Enter the password"))
        assertEquals(SkillProblemKind.Secret, kindOf("Use key sk-abcdefghijklmnopqrstuv"))
        assertEquals(SkillProblemKind.RawValue, kindOf("Type \"hunter2\" in the box"))
        assertEquals(SkillProblemKind.RawValue, kindOf("Set API_URL=https://x"))
        assertEquals(SkillProblemKind.RawValue, kindOf("Call 5551234567"))
        assertEquals(SkillProblemKind.RawValue, kindOf("The code is 4242"))
        assertNull(kindOf("Enter the recipient's address in the To field"))
        assertNull(kindOf("Log in to the dashboard and open Reports"))
        val bad = SkillDraft.problems(SkillAnswers("Bad Name", "", emptyList(), "", ""))
        assertEquals(setOf(SkillProblemKind.BadName, SkillProblemKind.Missing), bad.map { it.kind }.toSet())
        assertEquals(SkillAnswerField.Step(1), bad.last().field)
    }
}
