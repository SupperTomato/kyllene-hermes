package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.hermesTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Replies drawn with the real [MarkdownText] on the desktop target: alerts, details, chips, fences, tables. */
@OptIn(ExperimentalTestApi::class)
class ReplyMarkdownRenderTest {

    private fun ComposeUiTest.show(markdown: String, content: @Composable () -> Unit = { MarkdownText(markdown) }) {
        setContent {
            hermesTheme(AccentPalette.Blue)(ColorScheme.Light) {
                Box(Modifier.width(420.dp)) { content() }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.count(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    @Test
    fun anAlertIsACalloutWithoutItsMarker() = runComposeUiTest {
        show("> [!WARNING]\n> Back it up first.")
        onNodeWithText("Warning").assertExists()
        onNodeWithText("Back it up first.", substring = true).assertExists()
        assertEquals(0, count("[!WARNING]"))
    }

    @Test
    fun detailsStartFoldedAndOpenOnATap() = runComposeUiTest {
        show("Before\n\n<details>\n<summary>Full log</summary>\n\nsecret line\n</details>")
        onNodeWithText("Full log", substring = true).assertExists()
        assertEquals(0, count("secret line"))
        assertEquals(0, count("<details>"))
        onNodeWithText("Full log", substring = true).performClick()
        waitForIdle()
        onNodeWithText("secret line", substring = true).assertExists()
    }

    @Test
    fun footnotesShowAsAChipAndTheirListIsHidden() = runComposeUiTest {
        show("It rose.[^1][^2]\n\n[^1]: [Prices](https://example.com/p) — Example Docs\n[^2]: https://news.example.org/s")
        onNodeWithText("Example\u00A0Docs\u00A0+1", substring = true).assertExists()
        assertEquals(0, count("[^1]"))
        assertEquals(0, count("news.example.org/s"))
    }

    @Test
    fun citationMarkersDontShow() = runComposeUiTest {
        show("Up 4%\uE200cite\uE202turn0search3\uE201.")
        onNodeWithText("Up 4%.", substring = true).assertExists()
        assertEquals(0, count("\uE200"))
    }

    @Test
    fun aTableHasACopyButton() = runComposeUiTest {
        show("| A | B |\n|---|---|\n| 1 | 2 |")
        onNodeWithText("Copy table").assertExists()
    }

    @Test
    fun anAppRendererTakesItsFencesAndLeavesTheRest() = runComposeUiTest {
        val demo = ReplyFenceRenderer { fence ->
            if (fence.language != "demo") null else { { BasicText("drawn: ${fence.code.trim()}") } }
        }
        show("```demo\nhello\n```\n\n```kotlin\nval x = 1\n```") {
            CompositionLocalProvider(LocalReplyFenceRenderers provides listOf(demo) + DefaultReplyFenceRenderers) {
                MarkdownText("```demo\nhello\n```\n\n```kotlin\nval x = 1\n```")
            }
        }
        onNodeWithText("drawn: hello").assertExists()
        onNodeWithText("val x = 1", substring = true).assertExists()
    }

    @Test
    fun aNestedMarkdownFenceHoldsTogether() = runComposeUiTest {
        show("```markdown\n# Tool\n```bash\nmake\n```\nTail line\n```\nAfter it")
        // The inner close no longer ends the block: one block, labelled markdown. Unrepaired, its last fence would open
        // a second, unlabelled ("code") block holding "After it".
        onNodeWithText("Tail line", substring = true).assertExists()
        onNodeWithText("After it", substring = true).assertExists()
        assertEquals(1, onAllNodesWithText("markdown", substring = false).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("code", substring = false).fetchSemanticsNodes().size)
    }
}

class ReplyLinksTest {
    @Test
    fun theReplysOwnLinksStayInTheReply() {
        val links = ReplyLinks()
        val routed = mutableListOf<String>()
        assertNull(links.route("${ReplyMarkdown.CITE}1,2", routed::add))
        assertEquals(listOf("1", "2"), links.citing)
        assertEquals("https://example.com/a", links.route("${ReplyMarkdown.PILL}https://example.com/a", routed::add))
        assertNull(links.route("${ReplyMarkdown.CONFIRM}ssh%3A%2F%2Fhost", routed::add))
        assertEquals("ssh://host", links.confirming)
        assertNull(links.route("obsidian://open?file=A", routed::add))
        assertNull(links.route("${ReplyMarkdown.SESSION}work%2Fabc", routed::add))
        assertEquals(listOf("obsidian://open?file=A", "${ReplyMarkdown.SESSION}work%2Fabc"), routed)
        assertEquals("https://example.com", links.route("https://example.com", routed::add))
    }
}
