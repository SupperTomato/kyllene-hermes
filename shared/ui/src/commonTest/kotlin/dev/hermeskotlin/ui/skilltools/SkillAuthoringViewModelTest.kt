package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.skilltools.SkillAnswers
import dev.hermeskotlin.core.skilltools.SkillDraft
import dev.hermeskotlin.core.skilltools.SkillsExtrasApi
import dev.hermeskotlin.ui.resources.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A taught skill is saved only as drafted, and read back. */
@OptIn(ExperimentalCoroutinesApi::class)
class SkillAuthoringViewModelTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aTaughtSkillIsSavedOnlyAsDraftedAndReadBack() = runTest {
        val answers = SkillAnswers("weekly-report", "When I ask for the weekly report", listOf("Open the tracker", "Write a summary"), "", "")
        val drafted = SkillDraft.build(answers)
        val bodies = mutableListOf<String>()
        var stored = drafted
        val api = SkillsExtrasApi(createHttpClient(MockEngine { req ->
            if (req.method == HttpMethod.Post) {
                bodies += req.body.toByteArray().decodeToString()
                respond("""{"success":true}""", HttpStatusCode.OK, json)
            } else respond(Json.encodeToString(mapOf("name" to "weekly-report", "content" to stored, "path" to "/s")), HttpStatusCode.OK, json)
        }))
        val model = SkillAuthoringViewModel(api, DiagnosticsLog())
        model.bind(url, "work")
        assertFalse(model.review(answers.copy(steps = listOf("Enter the password"))))
        assertNull(model.state.value.draft)
        assertTrue(model.review(answers))
        assertEquals(drafted, model.state.value.draft)
        model.save()
        assertEquals("weekly-report", model.state.first { it.savedName != null }.savedName)
        val sent = Json.parseToJsonElement(bodies.single()).jsonObject
        assertEquals(drafted, sent["content"]!!.jsonPrimitive.content)
        assertEquals("work", sent["profile"]!!.jsonPrimitive.content)

        // Read back different from the draft: said, not reported as saved.
        stored = drafted + "\nextra"
        val again = SkillAuthoringViewModel(api, DiagnosticsLog())
        again.bind(url, null)
        again.review(answers)
        again.save()
        assertEquals(Res.string.st3_teach_mismatch, again.notice.first { it != null }!!.res)
        assertNull(again.state.value.savedName)
    }
}
