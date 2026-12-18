package dev.hermeskotlin.core.office4

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Opens each written Office file with the JDK's own zip and XML readers: every part parses, every part has a content
 * type, every relationship points at a part that is there, and the main part is the one the format needs. The samples
 * are also written to `build/magpie-snapshots/office4/` for opening in an office app by hand.
 */
class Office4PackageTest {

    private val reply = """
        # Garden plan & costs <draft>

        The beds get **compost** first, then *mulch*. Use `pH 6.5`.

        - Beds
          - North bed
          - South bed
        - Paths

        1. Dig
        2. Plant

        > Water in the evening.

        ```
        total = beds * 12
        ```

        | Item | Qty | Price |
        |------|-----|-------|
        | Compost | 4 | 12.50 |
        | Mulch | 2 | 8 |
        | Code | 007 | n/a |

        ## Second table

        | A | B |
        |---|---|
        | x | 1 |
    """.trimIndent()

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val parts = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = zip.readBytes()
            }
        }
        return parts
    }

    private fun parse(bytes: ByteArray): Element {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
    }

    private fun Element.children(name: String): List<Element> {
        val list = getElementsByTagNameNS("*", name)
        return (0 until list.length).map { list.item(it) as Element }
    }

    /** Checks the package and returns its parts; [main] is the part the package relationship must name. */
    private fun checkPackage(bytes: ByteArray, main: String, mainType: String): Map<String, ByteArray> {
        val parts = unzip(bytes)
        assertEquals("[Content_Types].xml", parts.keys.first(), "content types come first")
        parts.forEach { (name, data) -> runCatching { parse(data) }.onFailure { fail("$name doesn't parse: ${it.message}") } }
        val types = parse(parts.getValue("[Content_Types].xml"))
        val defaults = types.children("Default").associate { it.getAttribute("Extension") to it.getAttribute("ContentType") }
        val overrides = types.children("Override").associate { it.getAttribute("PartName").removePrefix("/") to it.getAttribute("ContentType") }
        overrides.keys.forEach { assertTrue(it in parts, "content type for a missing part $it") }
        parts.keys.filter { it != "[Content_Types].xml" }.forEach { name ->
            assertTrue(name in overrides || name.substringAfterLast('.') in defaults, "no content type for $name")
        }
        assertEquals(mainType, overrides[main], "main part's type")
        // Every relationship target exists, resolved against the folder of the part it belongs to.
        parts.keys.filter { it.endsWith(".rels") }.forEach { rels ->
            val owner = rels.removeSuffix(".rels").replace("_rels/", "")
            val base = owner.substringBeforeLast('/', "")
            val ids = mutableSetOf<String>()
            parse(parts.getValue(rels)).children("Relationship").forEach { r ->
                assertTrue(ids.add(r.getAttribute("Id")), "duplicate id in $rels")
                if (r.getAttribute("TargetMode") == "External") return@forEach
                val target = resolve(base, r.getAttribute("Target"))
                assertTrue(target in parts, "$rels points at missing $target")
            }
        }
        val root = parse(parts.getValue("_rels/.rels")).children("Relationship")
        assertTrue(root.any { it.getAttribute("Type").endsWith("/officeDocument") && it.getAttribute("Target") == main })
        return parts
    }

    private fun resolve(base: String, target: String): String {
        val segments = (if (target.startsWith("/")) emptyList() else base.split('/').filter { it.isNotEmpty() }).toMutableList()
        target.removePrefix("/").split('/').forEach { s ->
            when (s) {
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                ".", "" -> {}
                else -> segments += s
            }
        }
        return segments.joinToString("/")
    }

    private fun sample(name: String, bytes: ByteArray) {
        File("build/magpie-snapshots/office4").apply { mkdirs() }.resolve(name).writeBytes(bytes)
    }

    @Test
    fun wordDocument() {
        val bytes = Office4Docx.fromMarkdown("Garden plan", reply)
        val parts = checkPackage(bytes, "word/document.xml", "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml")
        val doc = parse(parts.getValue("word/document.xml"))
        val text = doc.children("t").joinToString("") { it.textContent }
        assertTrue("Garden plan & costs <draft>" in text)
        assertTrue("total = beds * 12" in text)
        assertEquals(2, doc.children("tbl").size)
        // List items point at numbering instances that numbering.xml defines.
        val numbering = parse(parts.getValue("word/numbering.xml"))
        val defined = numbering.children("num").map { it.getAttribute("w:numId") }.toSet()
        val used = doc.children("numId").map { it.getAttribute("w:val") }.toSet()
        assertTrue(used.isNotEmpty() && defined.containsAll(used), "numbering $used of $defined")
        // Styles the document names exist.
        val styles = parse(parts.getValue("word/styles.xml")).children("style").map { it.getAttribute("w:styleId") }.toSet()
        val named = (doc.children("pStyle") + doc.children("rStyle") + doc.children("tblStyle")).map { it.getAttribute("w:val") }.toSet()
        assertTrue(styles.containsAll(named), "missing styles ${named - styles}")
        sample("reply.docx", bytes)
    }

    @Test
    fun excelWorkbook() {
        val bytes = Office4Xlsx.write("Garden plan", office4Tables(reply))
        val parts = checkPackage(bytes, "xl/workbook.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml")
        val sheets = parse(parts.getValue("xl/workbook.xml")).children("sheet")
        assertEquals(listOf("Garden plan 1", "Garden plan 2"), sheets.map { it.getAttribute("name") })
        val first = parse(parts.getValue("xl/worksheets/sheet1.xml"))
        val cells = first.children("c").associate { c -> c.getAttribute("r") to c }
        assertEquals("inlineStr", cells.getValue("A1").getAttribute("t"))
        assertEquals("1", cells.getValue("A1").getAttribute("s"))
        assertEquals("12.50", cells.getValue("C2").textContent)
        assertEquals("", cells.getValue("C2").getAttribute("t"), "a number is stored as a number")
        assertEquals("007", cells.getValue("B4").textContent, "leading zeros stay text")
        assertEquals("inlineStr", cells.getValue("B4").getAttribute("t"))
        sample("reply.xlsx", bytes)
    }

    @Test
    fun powerPointDeck() {
        val bytes = Office4Pptx.fromMarkdown("Garden plan", reply)
        val parts = checkPackage(bytes, "ppt/presentation.xml", "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml")
        val ids = parse(parts.getValue("ppt/presentation.xml")).children("sldId")
        val slides = parts.keys.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }
        assertEquals(slides.size, ids.size)
        assertEquals(4, slides.size) // the title, the first heading's section (12 points: two slides), the second table's
        val firstSlide = parse(parts.getValue("ppt/slides/slide1.xml")).children("t").joinToString("|") { it.textContent }
        assertTrue(firstSlide.startsWith("Garden plan"), firstSlide)
        // Slide ids are unique and in the range PowerPoint takes.
        assertEquals(ids.size, ids.map { it.getAttribute("id") }.toSet().size)
        assertTrue(ids.all { it.getAttribute("id").toLong() in 256..2147483647 })
        sample("reply.pptx", bytes)
    }

    @Test
    fun theSameReplyMakesTheSameBytes() {
        assertTrue(Office4Docx.fromMarkdown("t", reply).contentEquals(Office4Docx.fromMarkdown("t", reply)))
    }
}
