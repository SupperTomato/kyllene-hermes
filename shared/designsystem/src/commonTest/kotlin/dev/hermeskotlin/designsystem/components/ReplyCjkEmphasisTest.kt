package dev.hermeskotlin.designsystem.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

class ReplyCjkEmphasisTest {
    private val z = ReplyCjkEmphasis.ZERO_WIDTH_SPACE

    /** The emphasis the reply renderer's own parser finds in [markdown]: (type, text inside, zero-width spaces dropped). */
    private fun emphasis(markdown: String): List<Pair<String, String>> {
        val found = ArrayList<Pair<String, String>>()
        fun walk(node: ASTNode) {
            if (node.type == MarkdownElementTypes.STRONG || node.type == MarkdownElementTypes.EMPH) {
                val text = node.getTextInNode(markdown).toString().replace(z.toString(), "").trim('*')
                found += (if (node.type == MarkdownElementTypes.STRONG) "strong" else "emph") to text
            }
            node.children.forEach(::walk)
        }
        walk(MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(markdown))
        return found
    }

    private fun prepared(markdown: String) = ReplyMarkdown.prepare(markdown)

    @Test
    fun aBoldQuoteAfterAHanCharacterTurnsBold() {
        val input = "这是**“重点”**。"
        assertTrue(emphasis(input).isEmpty(), "the parser alone leaves the asterisks")
        val out = prepared(input)
        assertEquals("这是**$z“重点”**。", out)
        assertEquals(listOf("strong" to "“重点”"), emphasis(out))
    }

    @Test
    fun asciiQuotesInChineseToo() {
        val out = prepared("是**\"重点\"**。")
        assertEquals("是**$z\"重点\"**。", out)
        assertEquals(listOf("strong" to "\"重点\""), emphasis(out))
    }

    @Test
    fun aCloserAfterAFullWidthColonBeforeHanTurnsBold() {
        val input = "**重点：**下一步"
        assertTrue(emphasis(input).isEmpty())
        val out = prepared(input)
        assertEquals("**重点：$z**下一步", out)
        assertEquals(listOf("strong" to "重点："), emphasis(out))
    }

    @Test
    fun bracketsOnBothSidesGetASpaceEach() {
        val out = prepared("这是**（注意）**说明")
        assertEquals("这是**$z（注意）$z**说明", out)
        assertEquals(listOf("strong" to "（注意）"), emphasis(out))
    }

    @Test
    fun italicsWithCornerBrackets() {
        val out = prepared("是*「斜体」*的")
        assertEquals("是*$z「斜体」$z*的", out)
        assertEquals(listOf("emph" to "「斜体」"), emphasis(out))
    }

    @Test
    fun boldAroundCodeOrALinkInChinese() {
        val code = prepared("中文**`code`**中文")
        assertEquals("中文**$z`code`$z**中文", code)
        assertEquals("strong", emphasis(code).single().first)
        val link = prepared("请看**[文档](https://example.com/docs)**。")
        assertTrue(emphasis(link).any { it.first == "strong" }, link)
        assertTrue("(https://example.com/docs)" in link, "the link is left whole")
    }

    @Test
    fun whatAlreadyWorksIsLeftAlone() {
        for (input in listOf("是**重点**是", "中文**English**中文", "他说“**重点**”", "注意：**重点**", "**重点**是")) {
            assertEquals(input, prepared(input))
        }
    }

    @Test
    fun latinTextKeepsCommonMarksReading() {
        val input = "a**\"b\"**c and word*(x)*word"
        assertEquals(input, prepared(input))
    }

    @Test
    fun codeIsNeverTouched() {
        val fenced = "```\n是**“重点”**。\n```"
        assertEquals(fenced, prepared(fenced))
        val span = "看 `是**“重点”**。` 这里"
        assertEquals(span, prepared(span))
    }

    @Test
    fun listBulletsAndRulesAreNotRuns() {
        val out = prepared("* 是**重点：**下一步\n\n***\n")
        assertEquals("* 是**重点：$z**下一步\n\n***\n", out)
    }

    @Test
    fun runningItTwiceChangesNothingMore() {
        val once = prepared("这是**“重点”**，然后**（注意）**说明。")
        assertEquals(once, ReplyCjkEmphasis.fix(once))
    }

    @Test
    fun emphasisDoesNotPairAcrossParagraphs() {
        val input = "是**重点\n\n“引号”**是"
        assertEquals(input, prepared(input))
    }

    @Test
    fun escapedAsterisksStay() {
        val input = "是\\**“重点”\\**。"
        assertEquals(input, prepared(input))
    }

    @Test
    fun aLongLineIsCheap() {
        val long = "是**“重点”**。".repeat(5_000)
        val out = prepared(long)
        // Only the openers need one: each closer sits between a quote and a full stop, which CommonMark accepts.
        assertEquals(5_000, out.count { it == z })
        assertFalse(out.contains("$z$z"))
    }
}
