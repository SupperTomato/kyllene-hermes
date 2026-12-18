package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The "Sorted by" chip beside Copy table while a sorted column is scrolled out of sight (round 4, replies4). */
@OptIn(ExperimentalTestApi::class)
class ReplyTableSortChipTest {
    private fun ComposeUiTest.show() {
        setContent {
            hermesTheme(AccentPalette.Blue)(ColorScheme.Light) {
                CompositionLocalProvider(LocalReplyTableOptions provides ReplyTableOptions(sortable = true, pinFirstColumn = true)) {
                    Box(Modifier.width(320.dp).background(Color.White)) { MarkdownText(WIDE) }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.chips() = onAllNodesWithText("Sorted by", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.scrollFar() {
        onNodeWithText("Gateway", substring = true, useUnmergedTree = true).performTouchInput {
            swipe(start = Offset(right + 260f, centerY), end = Offset(right - 10f, centerY), durationMillis = 600)
        }
        waitForIdle()
    }

    @Test
    fun theChipShowsOnlyWhileTheSortedColumnIsOutOfSightAndATapClearsTheSort() = runComposeUiTest {
        show()
        onNodeWithText("Price", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(0, chips(), "the sorted column is in sight: no chip")
        val sortedTop = onNodeWithText("Apples", substring = true, useUnmergedTree = true).getBoundsInRoot().top
        assertTrue(sortedTop < onNodeWithText("Gateway", substring = true, useUnmergedTree = true).getBoundsInRoot().top, "sorted by price")

        scrollFar()
        assertEquals(1, chips(), "scrolled past it: the chip says what the rows are sorted by")

        onNodeWithText("Sorted by", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(0, chips())
        assertTrue(
            onNodeWithText("Gateway", substring = true, useUnmergedTree = true).getBoundsInRoot().top <
                onNodeWithText("Apples", substring = true, useUnmergedTree = true).getBoundsInRoot().top,
            "back in the reply's order",
        )
    }

    private companion object {
        const val WIDE = "| Name | Price | configuration | description | quantity | status |\n" +
            "| --- | ---: | --- | --- | --- | --- |\n" +
            "| Gateway | €40 | implementations | descriptions | quantities | statuses |\n" +
            "| Phone | €25 | settings | notes | counts | states |\n" +
            "| Apples | €3 | settings | notes | counts | states |\n"
    }
}
