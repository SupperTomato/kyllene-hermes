package dev.hermeskotlin.core.office4

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Office4MarkdownTest {

    private val sample = """
        # Plan for the week

        Some **bold** and *italic* words with `code` and a [link](https://fixture.example/a).

        - first
          - nested
        - second

        1. one
        2. two

        > a quote

        ```kotlin
        val x = 1
        ```

        | Name | Count |
        |------|------:|
        | apples | 3 |
        | pears \| plums | 1,200 |

        ---
    """.trimIndent()

    @Test
    fun readsEveryKindOfBlock() {
        val blocks = office4Blocks(sample)
        assertEquals(Office4Block.Heading(1, listOf(Office4Run("Plan for the week"))), blocks[0])
        val para = blocks[1] as Office4Block.Paragraph
        assertTrue(Office4Run("bold", bold = true) in para.runs)
        assertTrue(Office4Run("italic", italic = true) in para.runs)
        assertTrue(Office4Run("code", code = true) in para.runs)
        assertTrue(para.runs.joinToString("") { it.text }.contains("link."))
        val items = blocks.filterIsInstance<Office4Block.Item>()
        assertEquals(listOf(0, 1, 0, 0, 0), items.map { it.depth })
        assertEquals(listOf(false, false, false, true, true), items.map { it.ordered })
        assertEquals(2, items.last().number)
        assertTrue(blocks.any { it is Office4Block.Quote })
        assertEquals(Office4Block.Code("kotlin", "val x = 1"), blocks.first { it is Office4Block.Code })
        val table = office4Tables(sample).single()
        assertEquals(listOf("Name", "Count"), table.header)
        assertEquals(listOf(listOf("apples", "3"), listOf("pears | plums", "1,200")), table.rows)
        assertEquals(Office4Block.Rule, blocks.last())
    }

    @Test
    fun oddInputStaysText() {
        assertEquals(listOf(Office4Run("a * b ` c [d")), office4Inline("a * b ` c [d"))
        assertEquals(emptyList(), office4Blocks(""))
        // An unclosed fence keeps the rest as code rather than failing.
        assertEquals(Office4Block.Code(null, "x\ny"), office4Blocks("```\nx\ny").single())
        // A very long line is scanned without a regex's recursion.
        val long = "**a** ".repeat(20_000)
        assertTrue(office4Inline(long).size > 1000)
    }

    @Test
    fun excelNumbersColumnsAndSheetNames() {
        assertEquals("A", Office4Xlsx.column(0))
        assertEquals("Z", Office4Xlsx.column(25))
        assertEquals("AA", Office4Xlsx.column(26))
        assertEquals("BA", Office4Xlsx.column(52))
        assertEquals("1200", Office4Xlsx.number("1,200"))
        assertEquals("-3.5", Office4Xlsx.number("-3.5"))
        assertNull(Office4Xlsx.number("007"))
        assertNull(Office4Xlsx.number("12 apples"))
        assertNull(Office4Xlsx.number(""))
        assertEquals(listOf("Sales Q1"), Office4Xlsx.sheetNames("Sales: Q1?", 1))
        val many = Office4Xlsx.sheetNames("A very long reply title that goes on and on", 3)
        assertEquals(3, many.toSet().size)
        assertTrue(many.all { it.length <= 31 })
    }

    @Test
    fun slidesFollowTheHeadings() {
        val slides = Office4Pptx.outline("Deck", office4Blocks("Intro text\n\n## One\n- a\n- b\n\n## Two\n" + (1..9).joinToString("\n") { "- p$it" }))
        assertEquals(listOf("Deck", "One", "Two", "Two (2)"), slides.map { it.title })
        assertEquals(listOf(0 to "Intro text"), slides[0].bullets)
        assertEquals(7, slides[2].bullets.size)
        assertEquals(2, slides[3].bullets.size)
        // No headings: one title slide with the points.
        assertEquals(listOf("Only"), Office4Pptx.outline("Only", office4Blocks("- x")).map { it.title })
        // Starts with a heading: a title slide comes first.
        assertEquals(listOf("T", "H"), Office4Pptx.outline("T", office4Blocks("# H\n- x")).map { it.title })
    }

    @Test
    fun formatsAndNames() {
        assertEquals(listOf(Office4Format.Word, Office4Format.PowerPoint), Office4Export.formatsFor("just text"))
        assertEquals(Office4Format.entries, Office4Export.formatsFor(sample))
        assertEquals(emptyList(), Office4Export.formatsFor("  "))
        assertNull(Office4Export.write(Office4Format.Excel, "t", "no table"))
        assertEquals("a b c.docx", Office4Export.fileName("a/b:c", Office4Format.Word))
        assertEquals("Hermes reply.pptx", Office4Export.fileName(" .. ", Office4Format.PowerPoint))
    }

    @Test
    fun xmlEscapesAndCrc() {
        assertEquals("&lt;a href=&quot;x&quot;&gt;&amp;&apos;", office4Xml("<a href=\"x\">&'"))
        assertEquals("ab", office4Xml("a\u0001b"))
        // The standard check value of CRC-32.
        assertEquals(0xCBF43926.toInt(), office4Crc32("123456789".encodeToByteArray()))
    }
}
