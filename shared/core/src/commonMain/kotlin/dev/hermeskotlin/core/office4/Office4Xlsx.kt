package dev.hermeskotlin.core.office4

/**
 * An Excel workbook (.xlsx) of a reply's tables, one sheet per table: the header row bold and frozen, numbers as
 * numbers (so they sum), everything else as text written inline in the cell (no shared-strings part needed).
 */
object Office4Xlsx {
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /** Excel's own limit on a sheet's name. */
    private const val SHEET_NAME_MAX = 31

    fun write(title: String, tables: List<Office4Table>): ByteArray {
        require(tables.isNotEmpty()) { "no tables" }
        val names = sheetNames(title, tables.size)
        val zip = Office4Zip()
        zip.add("[Content_Types].xml", contentTypes(tables.size))
        zip.add("_rels/.rels", office4PackageRels("xl/workbook.xml"))
        zip.add("docProps/core.xml", office4CoreProps(title))
        zip.add("xl/workbook.xml", workbook(names))
        zip.add("xl/_rels/workbook.xml.rels", workbookRels(tables.size))
        zip.add("xl/styles.xml", STYLES)
        tables.forEachIndexed { i, t -> zip.add("xl/worksheets/sheet${i + 1}.xml", sheet(t)) }
        return zip.bytes()
    }

    /** Sheet names from [title]: legal characters only, at most 31 long, each one different. */
    fun sheetNames(title: String, count: Int): List<String> {
        val base = title.filterNot { it in "[]:*?/\\" }.trim().trim('\'').ifBlank { "Table" }
        return List(count) { i ->
            val suffix = if (count == 1) "" else " ${i + 1}"
            base.take(SHEET_NAME_MAX - suffix.length).trimEnd() + suffix
        }
    }

    /** A column's letters for its 0-based [index]: A…Z, AA… */
    fun column(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val r = (n - 1) % 26
            sb.insert(0, 'A' + r)
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    /** [text] as a number Excel can store, or null: plain decimals only, so ids with leading zeros stay text. */
    fun number(text: String): String? {
        val t = text.trim().replace(",", "")
        if (t.isEmpty() || t.length > 15) return null
        if (!NUMBER.matches(t)) return null
        if (t.length > 1 && t.startsWith("0") && !t.startsWith("0.")) return null
        return t.toDoubleOrNull()?.let { t }
    }

    private fun sheet(t: Office4Table): String {
        val width = t.width.coerceAtLeast(1)
        val sb = StringBuilder(XML_HEAD)
        sb.append("<worksheet xmlns=\"$MAIN\" xmlns:r=\"$OFFICE_RELS\">")
        sb.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        sb.append("<sheetFormatPr defaultRowHeight=\"15\"/><cols>")
        for (c in 0 until width) {
            val longest = (listOf(t.header) + t.rows).maxOf { it.getOrNull(c)?.length ?: 0 }
            sb.append("<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"${(longest + 2).coerceIn(8, 60)}\" customWidth=\"1\"/>")
        }
        sb.append("</cols><sheetData>")
        (listOf(t.header) + t.rows).forEachIndexed { r, row ->
            sb.append("<row r=\"${r + 1}\">")
            for (c in 0 until width) {
                val value = row.getOrNull(c).orEmpty()
                val ref = column(c) + (r + 1)
                val style = if (r == 0) " s=\"1\"" else ""
                val num = if (r == 0) null else number(value)
                when {
                    value.isEmpty() -> if (r == 0) sb.append("<c r=\"$ref\"$style/>")
                    num != null -> sb.append("<c r=\"$ref\"$style><v>$num</v></c>")
                    else -> sb.append("<c r=\"$ref\"$style t=\"inlineStr\"><is><t xml:space=\"preserve\">${office4Xml(value)}</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun workbook(names: List<String>) = XML_HEAD +
        "<workbook xmlns=\"$MAIN\" xmlns:r=\"$OFFICE_RELS\"><sheets>" +
        names.mapIndexed { i, n -> "<sheet name=\"${office4Xml(n)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") +
        "</sheets></workbook>"

    private fun workbookRels(count: Int) = XML_HEAD + "<Relationships xmlns=\"$PACKAGE_RELS\">" +
        (1..count).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"$OFFICE_RELS/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } +
        "<Relationship Id=\"rId${count + 1}\" Type=\"$OFFICE_RELS/styles\" Target=\"styles.xml\"/>" +
        "</Relationships>"

    private fun contentTypes(count: Int) = XML_HEAD +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
        (1..count).joinToString("") { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } +
        "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
        "</Types>"

    private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val NUMBER = Regex("""-?\d+(\.\d+)?""")

    // Two cell formats: 0 plain, 1 bold (the header row).
    private val STYLES = XML_HEAD + "<styleSheet xmlns=\"$MAIN\">" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs>" +
        "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
        "</styleSheet>"
}
