package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.uicards4.OpenUiLang
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlinx.serialization.json.*
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class OpenUiCardsTest {
    @Test fun directivesLeaveExamplesAlone() {
        val directive = "::openui{id=\"trip\"}"
        val example = "```text\n$directive\n```\n\n> $directive\n\n    $directive"
        val opts = ReplyMarkdownOptions(openUiDirectives = true)
        assertEquals(example, ReplyMarkdown.prepareOrKeep(example, opts))
        val parsed = ReplyMarkdown.prepareOrKeep("Itinerary\n$directive", opts)
        assertTrue("```luna-openui-ref\ntrip\n```" in parsed)
        assertNotNull(OpenUiFenceRenderer.claim(ReplyFence("trip", "luna-openui-ref", TextStyle.Default, false)))
        assertNull(OpenUiFenceRenderer.claim(ReplyFence(CARD, "openui", TextStyle.Default, true)))
    }

    @Test fun formValuesBecomeAVisibleMessage() {
        val root = assertNotNull(OpenUiLang.parse("""root = Stack([Form("trip", "Trip details", [Input("place", "Destination"), Choice("activity", "Activities", ["Walk", "Swim"], true), Slider("n", "Duration", 1, 9, 2, "days")])])"""))
        val form = root.children(0).single()
        val values = buildJsonObject { put("place", "  Oslo  "); put("activity", JsonArray(listOf(JsonPrimitive("Walk"), JsonPrimitive("Swim")))) }
        assertEquals("Trip details\n- Destination: Oslo\n- Activities: Walk, Swim\n- Duration: 5 days", openUiFormMessage(form.string(1), openUiFields(form.children(2)), values))
    }

    @Test fun buttonSendsOnceOnlyAfterTheTap() = runDesktopComposeUiTest(width = 360, height = 450) {
        val sent = mutableListOf<String>()
        val host = ReplyCardsHost({ sent.add(it) }, {}, questionOpen = false, running = false, sessionId = "fixture", messages = emptyList())
        setContent {
            hermesTheme(AccentPalette.Gold)(MoonlightNight) {
                CompositionLocalProvider(LocalReplyFenceRenderers provides listOf(OpenUiFenceRenderer), LocalReplyCardsHost provides host) {
                    MarkdownText("```openui\nroot = Stack([Button(\"Compare routes\", \"Compare routes\")])\n```")
                }
            }
        }
        runOnIdle { assertEquals(emptyList(), sent) }
        val button = onNodeWithText("Compare routes")
        button.assertIsEnabled().performClick()
        waitForIdle()
        runOnIdle { assertEquals(listOf("Compare routes"), sent) }
        button.assertIsNotEnabled()
    }

    @Test fun screenshots() {
        val host = ReplyCardsHost({}, {}, questionOpen = false, running = false, sessionId = "fixture", messages = emptyList())
        for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            for ((width, height) in listOf(340 to 350, 360 to 490)) {
                val shot = magpieLunaSnapshot("uicards4-openui-$mode-$width", widthDp = width, heightDp = height, dark = dark) {
                    CompositionLocalProvider(LocalReplyFenceRenderers provides listOf(OpenUiFenceRenderer), LocalReplyCardsHost provides host) {
                        Box(Modifier.padding(12.dp)) {
                            val sample = if (width == 340) COVER_CARD else CARD
                            MarkdownText("```openui\n$sample\n```")
                        }
                    }
                }
                assertTrue(shot.length() > 1000)
            }
        }
    }

    private companion object {
        val COVER_CARD = """
            root = Stack([Heading("Weekend in Oslo"), Card([Stat("Budget remaining", "$120")]), form])
            form = Form("plans", "Choose the length", [Choice("nights", "Nights", ["2 nights", "3 nights"])], "Update estimate")
        """.trimIndent()

        val CARD = """
            root = Stack([Heading("Weekend in Oslo", "Two nights · rail and hotel"), summary, tasks, form])
            summary = Grid([Card([Stat("Budget remaining", "$120", "+8%")], "success"), Card([Text("Departure", "muted"), Text("Friday 17:30", "strong"), Badge("Direct rail", "info")])], 2)
            tasks = Checklist([{label: "Compare hotels", done: true}, {label: "Reserve the train", note: "Friday"}])
            form = Form("plans", "Choose the length", [Choice("nights", "Nights", ["2 nights", "3 nights"])], "Update estimate")
        """.trimIndent()
    }
}
