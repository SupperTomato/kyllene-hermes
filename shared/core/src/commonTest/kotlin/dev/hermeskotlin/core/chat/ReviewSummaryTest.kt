package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.GatewayEvent
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Hermes's `review.summary` (agent/background_review.py): shown as a row saying what memory or skills changed. */
class ReviewSummaryTest {

    private fun event(text: String) = GatewayEvent("review.summary", Json.parseToJsonElement("""{"text":"$text"}""").jsonObject, "rt1", null)

    @Test
    fun theEventAddsTheReviewLineOnceAndAnEmptyOneNothing() {
        val line = "💾 Self-improvement review: Memory updated"
        val once = ChatState().reduce(event(line))
        val twice = once.reduce(event(line))

        assertEquals(listOf(line), once.messages.map { (it as ChatMessage.Notice).text })
        assertEquals(1, twice.messages.size)
        assertEquals(0, ChatState().reduce(event(" ")).messages.size)
    }

    @Test
    fun theDefaultWordingIsReadIntoItsChanges() {
        val review = ReviewSummary.parse(
            "💾 Self-improvement review: Memory updated · User profile updated · Skill 'deploy-notes' patched (references/steps.md)",
        )!!

        assertEquals(
            listOf(ReviewChange.Kind.Memory, ReviewChange.Kind.UserProfile, ReviewChange.Kind.Skill),
            review.changes.map { it.kind },
        )
        val skill = review.changes.last()
        assertEquals("deploy-notes", skill.skill)
        assertEquals("references/steps.md", skill.path)
    }

    @Test
    fun verboseAndToolWordingStillFindTheSkill() {
        val review = ReviewSummary.parse("💾 Self-improvement review: 📝 Skill 'git-flow' created: Branching notes · Skill 'x' created successfully.")!!

        assertEquals(listOf("git-flow", "x"), review.changes.map { it.skill })
        assertEquals(setOf(ReviewChange.Kind.Skill), review.kinds)
    }

    @Test
    fun otherNoticesAreNotReviews() {
        assertNull(ReviewSummary.parse("Model changed to gpt-5"))
        assertNull(ReviewSummary.parse("💾 Self-improvement review:"))
    }

    @Test
    fun memoryFilesAreInTheProfilesHome() {
        assertEquals("~/.hermes/memories/MEMORY.md", ReviewFiles.memoryPath(ReviewChange.Kind.Memory, null))
        assertEquals("~/.hermes/memories/USER.md", ReviewFiles.memoryPath(ReviewChange.Kind.UserProfile, "default"))
        assertEquals("~/.hermes/profiles/work/memories/MEMORY.md", ReviewFiles.memoryPath(ReviewChange.Kind.Memory, "work"))
        assertNull(ReviewFiles.memoryPath(ReviewChange.Kind.Skill, null))
    }

    @Test
    fun aSkillsFileIsFoundThroughTheSkillsContentRoute() = runTest {
        var asked: String? = null
        val files = ReviewFiles(createHttpClient(MockEngine { request ->
            asked = request.url.encodedPath + "?" + request.url.encodedQuery
            respond(
                """{"name":"deploy","content":"# Deploy","path":"/home/u/.hermes/skills/ops/deploy/SKILL.md"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }))

        val path = files.skillPath(GatewayUrl.parse("https://hermes.example.ts.net"), "work", "deploy")

        assertEquals("/home/u/.hermes/skills/ops/deploy/SKILL.md", path)
        assertEquals("/api/skills/content?name=deploy&profile=work", asked)
    }
}
