package dev.hermeskotlin.designsystem.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyMarkdownPassesTest {

    // ── Citation markers ──

    private val cite = "\uE200cite\uE202turn0search3\uE201"

    @Test
    fun citationMarkersLeaveTheProse() {
        assertEquals("Prices rose 4%.", ReplyMarkdown.stripCitations("Prices rose 4%$cite."))
        assertEquals("Prices rose and fell.", ReplyMarkdown.stripCitations("Prices rose $cite and fell."))
        assertEquals("one two", ReplyMarkdown.stripCitations("one $cite\uE200cite\uE202turn1news2\uE202turn1news4\uE201two").replace("  ", " "))
    }

    @Test
    fun citationMarkersKeepEmphasisWhole() {
        assertEquals("**bold claim** next", ReplyMarkdown.stripCitations("**bold claim$cite** next"))
    }

    @Test
    fun citationMarkersInCodeAreExamples() {
        val fenced = "```\nraw $cite here\n```"
        assertEquals(fenced, ReplyMarkdown.stripCitations(fenced))
        val span = "Write `$cite` to cite."
        assertEquals(span, ReplyMarkdown.stripCitations(span))
    }

    @Test
    fun aStrayMarkerCharacterGoes() {
        assertEquals("cut off", ReplyMarkdown.stripCitations("cut off\uE200cite\uE202turn0"))
    }

    // ── Nested fences ──

    @Test
    fun aMarkdownBlockHoldingFencesIsLengthened() {
        val reply = listOf(
            "Here is the README:",
            "```markdown",
            "# Tool",
            "```bash",
            "make install",
            "```",
            "Done.",
            "```",
            "After the block.",
        ).joinToString("\n")
        val repaired = ReplyMarkdown.repairNestedFences(reply).lines()
        assertEquals("````markdown", repaired[1])
        assertEquals("```bash", repaired[3])
        assertEquals("```", repaired[5])
        assertEquals("````", repaired[7])
        assertEquals("After the block.", repaired[8])
    }

    @Test
    fun aBlockWithoutInnerFencesIsLeftAlone() {
        val reply = "```md\n# Title\ntext\n```\n```kotlin\nval x = 1\n```"
        assertEquals(reply, ReplyMarkdown.repairNestedFences(reply))
    }

    @Test
    fun aStreamingMarkdownBlockIsRepairedAtItsOpening() {
        val reply = "```md\n```sh\nls\n```\nmore"
        assertEquals("````md", ReplyMarkdown.repairNestedFences(reply).lines().first())
    }

    @Test
    fun anOtherLanguagesFenceIsSkippedWhole() {
        val reply = "```text\n```md\n```\n"
        assertEquals(reply, ReplyMarkdown.repairNestedFences(reply))
    }

    // ── <details> ──

    @Test
    fun detailsBecomeAFoldedFence() {
        val reply = "Intro\n\n<details>\n<summary>Full log</summary>\n\nline one\nline two\n</details>\n\nAfter"
        val folded = ReplyMarkdown.foldDetails(reply)
        val lines = folded.lines()
        val open = lines.indexOfFirst { it.startsWith("~~~") }
        val (summary, startsOpen) = ReplyMarkdown.detailsOf(lines[open].removePrefix("~~~"))!!
        assertEquals("Full log", summary)
        assertFalse(startsOpen)
        assertTrue("line one" in lines && "line two" in lines)
        assertTrue(lines.drop(open + 1).any { it == "~~~" }, folded)
        assertTrue(folded.endsWith("After"))
        assertFalse("<details" in folded || "</details>" in folded, folded)
    }

    @Test
    fun anOpenDetailsOnOneLine() {
        val folded = ReplyMarkdown.foldDetails("<details open><summary>Why</summary>Because.</details>")
        val first = folded.lines().first().removePrefix("~~~")
        assertEquals("Why" to true, ReplyMarkdown.detailsOf(first))
        assertTrue("Because." in folded.lines())
    }

    @Test
    fun detailsHoldingATildeFenceGetALongerOne() {
        val folded = ReplyMarkdown.foldDetails("<details><summary>x</summary>\n~~~\ncode\n~~~\n</details>")
        assertTrue(folded.lines().first().startsWith("~~~~" + ReplyMarkdown.DETAILS_LANGUAGE), folded)
        assertEquals("~~~~", folded.lines().last())
    }

    @Test
    fun detailsStillStreamingRunToTheEnd() {
        val folded = ReplyMarkdown.foldDetails("<details><summary>s</summary>\npartial")
        assertEquals(2, folded.lines().size)
        assertEquals("partial", folded.lines()[1])
    }

    @Test
    fun detailsWrittenInCodeStay() {
        val reply = "```html\n<details><summary>x</summary>y</details>\n```"
        assertEquals(reply, ReplyMarkdown.foldDetails(reply))
    }

    // ── Footnotes ──

    private val footnoted = """
        Pricing went up twice.[^1][^2] Usage is flat.[^3]

        [^1]: [Pricing changes](https://example.com/pricing) — Example Docs
        [^2]: https://news.example.org/story
    """.trimIndent()

    @Test
    fun footnoteDefinitionsAreRead() {
        val sources = ReplyMarkdown.scanFootnotes(footnoted)
        assertEquals(setOf("1", "2"), sources.keys)
        assertEquals("Pricing changes", sources["1"]!!.title)
        assertEquals("https://example.com/pricing", sources["1"]!!.url)
        assertEquals("Example Docs", sources["1"]!!.chipLabel)
        assertEquals("news.example.org", sources["2"]!!.chipLabel)
    }

    @Test
    fun footnoteRunsBecomeOneChipAndDefinitionsAreHidden() {
        val shown = ReplyMarkdown.footnoteChips(footnoted)
        assertTrue("[Example Docs +1](${ReplyMarkdown.CITE}1,2)" in shown, shown)
        // Its definition hasn't arrived yet.
        assertTrue("[${ReplyMarkdown.SOURCE_PLACEHOLDER}](${ReplyMarkdown.CITE}3)" in shown, shown)
        assertFalse("[^1]:" in shown || "[^2]:" in shown, shown)
    }

    @Test
    fun aSourcesLineBecomesPills() {
        val shown = ReplyMarkdown.footnoteChips("Sources: [A guide](https://www.example.com/a), https://docs.example.net/b.")
        assertTrue("[example.com](${ReplyMarkdown.PILL}https://www.example.com/a)" in shown, shown)
        assertTrue("[docs.example.net](${ReplyMarkdown.PILL}https://docs.example.net/b)." in shown, shown)
    }

    @Test
    fun footnotesInCodeStay() {
        val reply = "`a[^1]`\n\n```\n[^1]: not a note\n```"
        assertEquals(reply, ReplyMarkdown.footnoteChips(reply))
    }

    // ── URLs in code ──

    @Test
    fun aCodeSpanHoldingOnlyAWebAddressBecomesALink() {
        assertEquals(
            "Get it from [`https://example.com/a.zip`](https://example.com/a.zip).",
            ReplyMarkdown.linkCodeUrls("Get it from `https://example.com/a.zip`."),
        )
    }

    @Test
    fun anUnusualSchemeAsksFirstAndARiskyOneStaysCode() {
        val ssh = ReplyMarkdown.linkCodeUrls("Run `ssh://host.example/repo`")
        assertTrue(ReplyMarkdown.CONFIRM in ssh, ssh)
        assertEquals("`javascript://x`", ReplyMarkdown.linkCodeUrls("`javascript://x`"))
        assertEquals("`intent://scan/#Intent;end`", ReplyMarkdown.linkCodeUrls("`intent://scan/#Intent;end`"))
        assertEquals("`file:///etc/passwd`", ReplyMarkdown.linkCodeUrls("`file:///etc/passwd`"))
    }

    @Test
    fun codeWithMoreThanAnAddressStaysCode() {
        val reply = "`curl https://example.com`"
        assertEquals(reply, ReplyMarkdown.linkCodeUrls(reply))
    }

    @Test
    fun aFenceOfOneWrappedAddressReadsAsIt() {
        assertEquals("https://example.com/very/long/path?x=1", urlOnlyFence("https://example.com/very/long/\npath?x=1\n"))
        assertNull(urlOnlyFence("https://a.example\nhttps://b.example"))
        assertNull(urlOnlyFence("val x = 1"))
    }

    @Test
    fun cjkPunctuationIsTrimmedFromAnAddress() {
        assertEquals("https://example.com/a", ReplyMarkdown.trimUrl("https://example.com/a。"))
        assertEquals("https://en.example.org/wiki/A_(b)", ReplyMarkdown.trimUrl("https://en.example.org/wiki/A_(b)"))
    }

    // ── @session ──

    @Test
    fun sessionReferencesBecomeChips() {
        assertEquals(
            "see [20260101…](${ReplyMarkdown.SESSION}work%2F20260101_abc123) next",
            ReplyMarkdown.linkSessionRefs("see @session:work/20260101_abc123 next"),
        )
        assertEquals("see [abc123](${ReplyMarkdown.SESSION}default%2Fabc123).", ReplyMarkdown.linkSessionRefs("see @session:default/abc123."))
    }

    @Test
    fun sessionReferencesInCodeOrMailStay() {
        assertEquals("me@session:abc", ReplyMarkdown.linkSessionRefs("me@session:abc"))
        assertEquals("Type `@session:work/x1` to link", ReplyMarkdown.linkSessionRefs("Type `@session:work/x1` to link"))
        assertEquals("[that chat](@session:work/abc)", ReplyMarkdown.linkSessionRefs("[that chat](@session:work/abc)"))
    }

    @Test
    fun aSessionReferenceIsReadAsProfileAndId() {
        assertEquals("work" to "abc", ReplyMarkdown.parseSessionRef("work/abc"))
        assertEquals(null to "abc", ReplyMarkdown.parseSessionRef("abc"))
    }

    // ── Obsidian ──

    @Test
    fun wikilinksOpenInObsidian() {
        assertEquals(
            "See [Weekly Review](obsidian://open?vault=My%20Vault&file=Weekly%20Review).",
            ReplyMarkdown.linkObsidian("See [[Weekly Review]].", "My Vault"),
        )
        assertEquals(
            "[the plan](obsidian://open?file=Projects%2FPlan%23Goals)",
            ReplyMarkdown.linkObsidian("[[Projects/Plan#Goals|the plan]]", ""),
        )
        assertEquals("[Plan › Goals](obsidian://open?file=Projects%2FPlan%23Goals)", ReplyMarkdown.linkObsidian("[[Projects/Plan#Goals]]", ""))
    }

    @Test
    fun aBareObsidianAddressShowsItsNote() {
        val shown = ReplyMarkdown.linkObsidian("Saved to obsidian://open?vault=V&file=Inbox%2FIdeas.md", "")
        assertEquals("Saved to [Ideas](obsidian://open?vault=V&file=Inbox%2FIdeas.md)", shown)
        assertEquals("Ideas", ReplyMarkdown.obsidianLabel("obsidian://open?vault=V&file=Inbox%2FIdeas.md"))
        assertEquals("V", ReplyMarkdown.obsidianLabel("obsidian://open?vault=V"))
    }

    @Test
    fun wikilinksInCodeStay() {
        val reply = "`[[Note]]`\n```\n[[Note]]\n```"
        assertEquals(reply, ReplyMarkdown.linkObsidian(reply, "V"))
    }

    // ── Auto-link rules ──

    private val github = ReplyAutoLinkRule("""([A-Za-z0-9-]+/[A-Za-z0-9._-]+)#(\d+)""", "https://github.com/$1/issues/$2")

    @Test
    fun aRuleLinksWhatItMatches() {
        assertEquals(
            "Fixed in [acme/app#42](https://github.com/acme/app/issues/42) today.",
            ReplyMarkdown.applyLinkRules("Fixed in acme/app#42 today.", listOf(github)),
        )
    }

    @Test
    fun rulesSkipCodeLinksAndAddresses() {
        val reply = "`acme/app#42` [x](https://e.example/acme/app#42) https://e.example/acme/app#42"
        assertEquals(reply, ReplyMarkdown.applyLinkRules(reply, listOf(github)))
    }

    @Test
    fun aRuleThatIsntHttpsOrDoesntCompileDoesNothing() {
        val reply = "ENG-42"
        assertEquals(reply, ReplyMarkdown.applyLinkRules(reply, listOf(ReplyAutoLinkRule("ENG-\\d+", "http://tracker.example/$0"))))
        assertEquals(reply, ReplyMarkdown.applyLinkRules(reply, listOf(ReplyAutoLinkRule("ENG-(", "https://tracker.example/$0"))))
        assertEquals(reply, ReplyMarkdown.applyLinkRules(reply, listOf(ReplyAutoLinkRule("ENG-\\d+", "javascript:alert($0)"))))
    }

    // ── All together ──

    @Test
    fun phoneActionMarkersPassThroughUntouched() {
        val marker = "⟦kyllene:do|alarm|{\"time\":\"07:00\"}⟧"
        assertEquals("Set it. $marker", ReplyMarkdown.prepare("Set it. $marker"))
    }

    @Test
    fun aPlainReplyIsTheSameObject() {
        val reply = "Just words, a list:\n\n- one\n- two"
        assertTrue(ReplyMarkdown.prepare(reply) === reply || ReplyMarkdown.prepare(reply) == reply)
    }

    @Test
    fun optionsTurnPassesOff() {
        val reply = "[[Note]] and a note.[^1]\n\n[^1]: https://example.com"
        assertEquals(reply, ReplyMarkdown.prepare(reply, ReplyMarkdownOptions(footnoteChips = false, obsidianLinks = false)))
    }

    // ── Table copy ──

    @Test
    fun aTableCopiesAsMarkdownAndTsv() {
        val rows = listOf(listOf("Name", "Price"), listOf("**Tea**", "3 \\| 4"), listOf("[Cake](https://e.example)", "5"))
        assertEquals(
            "| Name | Price |\n| :--- | ---: |\n| **Tea** | 3 \\| 4 |\n| [Cake](https://e.example) | 5 |",
            ReplyTableText.markdown(rows, ReplyTableText.alignments("|:---|---:|")),
        )
        assertEquals("Name\tPrice\nTea\t3 | 4\nCake\t5", ReplyTableText.tsv(rows))
    }

    @Test
    fun aTableCellLosesTheRenderersOwnMarks() {
        assertEquals("see Example", ReplyTableText.cellSource("see \u2066[Example](${ReplyMarkdown.CITE}1)\u2069"))
    }
}
