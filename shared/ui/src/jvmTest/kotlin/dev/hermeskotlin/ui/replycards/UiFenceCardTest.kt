package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class UiFenceCardTest {
    @Test fun fenceClaimRequiresSupportedCompleteCode() {
        assertNotNull(UiFenceCardRenderer.claim(ReplyFence(CARD, "ui", TextStyle.Default, false)))
        assertNull(UiFenceCardRenderer.claim(ReplyFence(CARD, "json", TextStyle.Default, false)))
        assertNull(UiFenceCardRenderer.claim(ReplyFence(CARD, "ui", TextStyle.Default, true)))
        assertNull(UiFenceCardRenderer.claim(ReplyFence("{", "ui", TextStyle.Default, false)))
    }

    @Test fun buttonSendsOnceOnlyAfterTheTap() = runDesktopComposeUiTest(width = 360, height = 450) {
        val sent = mutableListOf<String>()
        val host = ReplyCardsHost({ sent.add(it) }, {}, questionOpen = false, running = false, sessionId = "fixture", messages = emptyList())
        setContent {
            hermesTheme(AccentPalette.Gold)(MoonlightNight) {
                CompositionLocalProvider(LocalReplyFenceRenderers provides listOf(UiFenceCardRenderer), LocalReplyCardsHost provides host) {
                    MarkdownText("```ui\n$CARD\n```")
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
            for ((width, height) in listOf(340 to 350, 360 to 400)) {
                val shot = magpieLunaSnapshot("uicards4-fence-$mode-$width", widthDp = width, heightDp = height, dark = dark) {
                    CompositionLocalProvider(LocalReplyFenceRenderers provides listOf(UiFenceCardRenderer), LocalReplyCardsHost provides host) {
                        Box(Modifier.padding(12.dp)) { MarkdownText("```ui\n$CARD\n```") }
                    }
                }
                assertTrue(shot.length() > 1000)
            }
        }
    }

    private companion object {
        val CARD = """{"type":"card","title":"Trip estimate","children":[
            {"type":"metric","label":"Total for two","value":"$480"},
            {"type":"table","columns":["Item","Cost"],"rows":[["Rail","$140"],["Hotel","$340"]]},
            {"type":"progress","label":"Budget used","value":80},
            {"type":"button","text":"Compare routes","tone":"info","action":{"kind":"send","event":"Compare routes"}}
        ]}"""
    }
}
