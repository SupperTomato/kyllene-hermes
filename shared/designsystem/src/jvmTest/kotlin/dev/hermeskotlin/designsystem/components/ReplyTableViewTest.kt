package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A reply's table sorted by a header's tap and keeping its first column while it scrolls (round 4, replies4). */
@OptIn(ExperimentalTestApi::class)
class ReplyTableViewTest {
    private val on = ReplyTableOptions(sortable = true, pinFirstColumn = true)

    private fun ComposeUiTest.show(markdown: String, options: ReplyTableOptions, width: androidx.compose.ui.unit.Dp = 360.dp) {
        setContent {
            hermesTheme(AccentPalette.Blue)(ColorScheme.Light) {
                CompositionLocalProvider(LocalReplyTableOptions provides options) {
                    Box(Modifier.width(width).background(Color.White).testTag(REPLY)) { MarkdownText(markdown) }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.top(text: String) = onNodeWithText(text, substring = true, useUnmergedTree = true).getBoundsInRoot().top.value

    private fun ComposeUiTest.left(text: String) = onNodeWithText(text, substring = true, useUnmergedTree = true).getBoundsInRoot().left.value

    @Test
    fun aHeaderTapSortsAscendingThenDescendingThenBack() = runComposeUiTest {
        show(FRUIT, on)
        val asWritten = listOf("Cherries", "Apples", "Bananas").map { top(it) }
        assertTrue(asWritten[0] < asWritten[1] && asWritten[1] < asWritten[2], "the reply's order first")

        onNodeWithText("Price", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(top("Apples") < top("Cherries") && top("Cherries") < top("Bananas"), "by price, cheapest first: 0.9 < 4 < 12")

        onNodeWithText("Price", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(top("Bananas") < top("Cherries") && top("Cherries") < top("Apples"), "then dearest first")

        onNodeWithText("Price", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(asWritten, listOf("Cherries", "Apples", "Bananas").map { top(it) }, "a third tap gives the reply's order back")
    }

    @Test
    fun withoutTheOptionAHeaderTapDoesNothing() = runComposeUiTest {
        show(FRUIT, ReplyTableOptions())
        val before = top("Apples")
        onNodeWithText("Price", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(before, top("Apples"))
    }

    @Test
    fun aWideTablesFirstColumnStaysWhileTheRestScrolls() = runComposeUiTest {
        show(WIDE, on, width = 320.dp)
        val label = left("Gateway")
        val other = left("implementations")
        onNodeWithTag(REPLY).performTouchInput { swipeLeft() }
        waitForIdle()
        assertEquals(label, left("Gateway"), 1f, "the pinned column didn't move")
        assertTrue(left("implementations") < other - 20f, "the other columns scrolled")
    }

    @Test
    fun aPinnedTableStillDrawsItsScrollbarInTheBottomBand() = runComposeUiTest {
        show(WIDE, on, width = 320.dp)
        val image = onNodeWithTag(REPLY).captureToImage().toPixelMap()
        // The table's bottom edge and background fill the band; the thumb is darker than both.
        val lumas = ArrayList<Float>()
        for (y in image.height - 8 until image.height) for (x in 0 until image.width) {
            val p = image[x, y]
            lumas += 0.299f * p.red + 0.587f * p.green + 0.114f * p.blue
        }
        val median = lumas.sorted()[lumas.size / 2]
        assertTrue(lumas.any { median - it > 0.01f }, "the scrollbar's thumb is still drawn along the table's bottom")
    }

    private companion object {
        const val REPLY = "table-reply"
        const val FRUIT = "| Fruit | Price |\n| --- | ---: |\n| Cherries | €4 |\n| Apples | €0.90 |\n| Bananas | €12 |\n"
        const val WIDE = "| Name | configuration | description | quantity | amount | status |\n" +
            "| --- | --- | --- | --- | --- | --- |\n" +
            "| Gateway | implementations | descriptions | quantities | amounts | statuses |\n" +
            "| Phone | settings | notes | counts | totals | states |\n"
    }
}
