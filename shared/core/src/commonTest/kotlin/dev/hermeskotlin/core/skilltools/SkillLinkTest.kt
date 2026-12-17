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
import kotlin.test.assertNull

/** Skill links turned into the hub's own identifiers. */
class SkillLinkTest {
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
    fun skillLinksBecomeHubIdentifiers() {
        assertEquals("owner/repo/skills/pdf", SkillLink.parse("https://github.com/owner/repo/tree/main/skills/pdf")!!.identifier)
        assertEquals("main", SkillLink.parse("https://github.com/owner/repo/tree/main/skills/pdf")!!.ref)
        assertEquals("owner/repo/skills/pdf", SkillLink.parse("https://github.com/owner/repo/blob/main/skills/pdf/SKILL.md")!!.identifier)
        assertEquals("owner/repo/skills/pdf", SkillLink.parse("https://raw.githubusercontent.com/owner/repo/main/skills/pdf/SKILL.md")!!.identifier)
        val repo = SkillLink.parse("github.com/owner/repo.git")!!
        assertEquals("owner/repo/", repo.identifier)
        assertTrue(repo.wholeRepo)
        assertEquals("repo", repo.displayName)
        assertEquals("owner/repo/", SkillLink.parse("git@github.com:owner/repo.git")!!.identifier)
        assertEquals("owner/repo/a/b", SkillLink.parse("owner/repo/a/b")!!.identifier)
        assertEquals("https://example.com/x/SKILL.md", SkillLink.parse("https://example.com/x/SKILL.md")!!.identifier)
        assertEquals("github", SkillLink.parse("owner/repo/a")!!.asHubSkill().source)
        assertNull(SkillLink.parse("https://gitlab.com/owner/repo"))
        assertNull(SkillLink.parse("http://example.com/SKILL.md"))
        assertNull(SkillLink.parse("owner/../etc"))
        assertNull(SkillLink.parse("hello world"))
        assertNull(SkillLink.parse(""))
    }
}
