package dev.hermeskotlin.core.office4

/**
 * A Word document (.docx) of a reply: its title as the document's Title, then headings, paragraphs, bullet and
 * numbered lists, code in a monospaced shaded style, quotes, rules and tables with a bold header row. The package
 * holds what Word needs and no more: content types, the package and document relationships, the document, its
 * styles, list numbering and the core properties (the title).
 */
object Office4Docx {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    fun write(title: String, blocks: List<Office4Block>): ByteArray {
        val zip = Office4Zip()
        zip.add("[Content_Types].xml", CONTENT_TYPES)
        zip.add("_rels/.rels", office4PackageRels("word/document.xml"))
        zip.add("docProps/core.xml", office4CoreProps(title))
        zip.add("word/_rels/document.xml.rels", DOCUMENT_RELS)
        zip.add("word/styles.xml", STYLES)
        val numbering = NumberingBuilder()
        zip.add("word/document.xml", document(title, blocks, numbering))
        zip.add("word/numbering.xml", numbering.xml())
        return zip.bytes()
    }

    /** The reply's Markdown as a document. */
    fun fromMarkdown(title: String, markdown: String): ByteArray = write(title, office4Blocks(markdown))

    private fun document(title: String, blocks: List<Office4Block>, numbering: NumberingBuilder): String {
        val body = StringBuilder()
        if (title.isNotBlank()) body.append(paragraph("Title", listOf(Office4Run(title))))
        var listNum = 0
        var previousWasItem = false
        var previousOrdered = false
        for (block in blocks) {
            if (block is Office4Block.Item) {
                // A new list (or a switch between bullets and numbers) starts its own numbering.
                if (!previousWasItem || (block.depth == 0 && previousOrdered != block.ordered)) listNum = numbering.next(block.ordered)
                previousWasItem = true
                previousOrdered = block.ordered
            } else {
                previousWasItem = false
            }
            body.append(
                when (block) {
                    is Office4Block.Heading -> paragraph("Heading${block.level.coerceIn(1, 4)}", block.runs)
                    is Office4Block.Paragraph -> paragraph(null, block.runs)
                    is Office4Block.Quote -> paragraph("Quote", block.runs)
                    is Office4Block.Item -> paragraph(
                        "ListParagraph", block.runs,
                        extra = "<w:numPr><w:ilvl w:val=\"${block.depth}\"/><w:numId w:val=\"$listNum\"/></w:numPr>",
                    )
                    is Office4Block.Code -> code(block.text)
                    is Office4Block.Table -> table(block.table) + "<w:p/>"
                    Office4Block.Rule -> "<w:p><w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"1\" w:color=\"999999\"/></w:pBdr></w:pPr></w:p>"
                },
            )
        }
        return XML_HEAD + "<w:document xmlns:w=\"$W\" xmlns:r=\"$R\"><w:body>" + body +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>" +
            "</w:body></w:document>"
    }

    private fun paragraph(style: String?, runs: List<Office4Run>, extra: String = ""): String {
        val props = if (style == null && extra.isEmpty()) "" else "<w:pPr>${style?.let { "<w:pStyle w:val=\"$it\"/>" }.orEmpty()}$extra</w:pPr>"
        return "<w:p>$props${runs.joinToString("") { run(it) }}</w:p>"
    }

    private fun run(run: Office4Run): String {
        val props = buildString {
            if (run.code) append("<w:rStyle w:val=\"CodeChar\"/>")
            if (run.bold) append("<w:b/>")
            if (run.italic) append("<w:i/>")
        }
        val rPr = if (props.isEmpty()) "" else "<w:rPr>$props</w:rPr>"
        // Line breaks inside a run are <w:br/>, never a raw newline.
        val text = run.text.split('\n').joinToString("<w:br/>") { "<w:t xml:space=\"preserve\">${office4Xml(it)}</w:t>" }
        return "<w:r>$rPr$text</w:r>"
    }

    private fun code(text: String): String {
        val lines = text.split('\n')
        val runs = lines.joinToString("<w:br/>") { "<w:t xml:space=\"preserve\">${office4Xml(it)}</w:t>" }
        return "<w:p><w:pPr><w:pStyle w:val=\"Code\"/></w:pPr><w:r>$runs</w:r></w:p>"
    }

    private fun table(t: Office4Table): String {
        val width = t.width.coerceAtLeast(1)
        val col = 9026 / width
        val sb = StringBuilder("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"0\" w:type=\"auto\"/>")
        sb.append("<w:tblBorders>")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) sb.append("<w:$side w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"999999\"/>")
        sb.append("</w:tblBorders><w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"0\" w:lastColumn=\"0\" w:noHBand=\"0\" w:noVBand=\"1\"/></w:tblPr><w:tblGrid>")
        repeat(width) { sb.append("<w:gridCol w:w=\"$col\"/>") }
        sb.append("</w:tblGrid>")
        fun row(cells: List<String>, header: Boolean) {
            sb.append("<w:tr>")
            if (header) sb.append("<w:trPr><w:tblHeader/></w:trPr>")
            for (c in 0 until width) {
                val value = cells.getOrNull(c).orEmpty()
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"$col\" w:type=\"dxa\"/>")
                if (header) sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EDEDED\"/>")
                sb.append("</w:tcPr>").append(paragraph(null, listOf(Office4Run(value, bold = header)))).append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        row(t.header, header = true)
        t.rows.forEach { row(it, header = false) }
        sb.append("</w:tbl>")
        return sb.toString()
    }

    /** One numbering instance per list, each over the bullet or decimal definition, so numbered lists restart at 1. */
    private class NumberingBuilder {
        private val nums = mutableListOf<Boolean>()

        fun next(ordered: Boolean): Int {
            nums += ordered
            return nums.size
        }

        fun xml(): String {
            val sb = StringBuilder(XML_HEAD).append("<w:numbering xmlns:w=\"$W\">")
            sb.append(abstract(0, ordered = false)).append(abstract(1, ordered = true))
            nums.forEachIndexed { i, ordered ->
                sb.append("<w:num w:numId=\"${i + 1}\"><w:abstractNumId w:val=\"${if (ordered) 1 else 0}\"/>")
                if (ordered) sb.append("<w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride>")
                sb.append("</w:num>")
            }
            return sb.append("</w:numbering>").toString()
        }

        private fun abstract(id: Int, ordered: Boolean): String {
            val sb = StringBuilder("<w:abstractNum w:abstractNumId=\"$id\"><w:multiLevelType w:val=\"hybridMultilevel\"/>")
            for (level in 0..4) {
                val indent = 720 * (level + 1)
                val (format, text) = if (ordered) "decimal" to "%${level + 1}." else "bullet" to (if (level % 2 == 0) "•" else "◦")
                sb.append("<w:lvl w:ilvl=\"$level\"><w:start w:val=\"1\"/><w:numFmt w:val=\"$format\"/><w:lvlText w:val=\"$text\"/><w:lvlJc w:val=\"left\"/>")
                sb.append("<w:pPr><w:ind w:left=\"$indent\" w:hanging=\"360\"/></w:pPr></w:lvl>")
            }
            return sb.append("</w:abstractNum>").toString()
        }
    }

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private val CONTENT_TYPES = XML_HEAD +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
        "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
        "<Override PartName=\"/word/numbering.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>" +
        "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
        "</Types>"

    private val DOCUMENT_RELS = XML_HEAD +
        "<Relationships xmlns=\"$PACKAGE_RELS\">" +
        "<Relationship Id=\"rId1\" Type=\"$OFFICE_RELS/styles\" Target=\"styles.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"$OFFICE_RELS/numbering\" Target=\"numbering.xml\"/>" +
        "</Relationships>"

    private fun style(id: String, name: String, para: String = "", run: String = "", basedOn: String? = "Normal") =
        "<w:style w:type=\"paragraph\" w:styleId=\"$id\"><w:name w:val=\"$name\"/>${basedOn?.let { "<w:basedOn w:val=\"$it\"/>" }.orEmpty()}" +
            "<w:next w:val=\"Normal\"/><w:qFormat/><w:pPr>$para</w:pPr><w:rPr>$run</w:rPr></w:style>"

    private val STYLES = XML_HEAD + "<w:styles xmlns:w=\"$W\">" +
        "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"Calibri\" w:cs=\"Calibri\"/>" +
        "<w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/><w:lang w:val=\"en-US\"/></w:rPr></w:rPrDefault>" +
        "<w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"264\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
        "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
        style("Title", "Title", "<w:spacing w:after=\"240\"/>", "<w:b/><w:sz w:val=\"44\"/><w:szCs w:val=\"44\"/>") +
        style("Heading1", "heading 1", "<w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/><w:outlineLvl w:val=\"0\"/>", "<w:b/><w:sz w:val=\"34\"/><w:szCs w:val=\"34\"/>") +
        style("Heading2", "heading 2", "<w:keepNext/><w:spacing w:before=\"200\" w:after=\"100\"/><w:outlineLvl w:val=\"1\"/>", "<w:b/><w:sz w:val=\"28\"/><w:szCs w:val=\"28\"/>") +
        style("Heading3", "heading 3", "<w:keepNext/><w:spacing w:before=\"160\" w:after=\"80\"/><w:outlineLvl w:val=\"2\"/>", "<w:b/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/>") +
        style("Heading4", "heading 4", "<w:keepNext/><w:spacing w:before=\"120\" w:after=\"60\"/><w:outlineLvl w:val=\"3\"/>", "<w:b/><w:i/>") +
        style("ListParagraph", "List Paragraph", "<w:spacing w:after=\"60\"/><w:contextualSpacing/>") +
        style("Quote", "Quote", "<w:pBdr><w:left w:val=\"single\" w:sz=\"12\" w:space=\"8\" w:color=\"AAAAAA\"/></w:pBdr><w:ind w:left=\"567\"/>", "<w:i/><w:color w:val=\"555555\"/>") +
        style(
            "Code", "Code",
            "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F3F3F3\"/><w:spacing w:after=\"120\" w:line=\"240\" w:lineRule=\"auto\"/>",
            "<w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/><w:sz w:val=\"19\"/><w:szCs w:val=\"19\"/>",
        ) +
        "<w:style w:type=\"character\" w:styleId=\"CodeChar\"><w:name w:val=\"Inline Code\"/><w:rPr><w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>" +
        "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F3F3F3\"/></w:rPr></w:style>" +
        "<w:style w:type=\"table\" w:styleId=\"TableGrid\"><w:name w:val=\"Table Grid\"/><w:tblPr><w:tblCellMar><w:left w:w=\"108\" w:type=\"dxa\"/><w:right w:w=\"108\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr></w:style>" +
        "</w:styles>"
}

internal const val XML_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
internal const val PACKAGE_RELS = "http://schemas.openxmlformats.org/package/2006/relationships"
internal const val OFFICE_RELS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

/** The package's own relationships: the main part at [main], and the core properties. */
internal fun office4PackageRels(main: String) = XML_HEAD +
    "<Relationships xmlns=\"$PACKAGE_RELS\">" +
    "<Relationship Id=\"rId1\" Type=\"$OFFICE_RELS/officeDocument\" Target=\"$main\"/>" +
    "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
    "</Relationships>"

/** The core properties: the title, and Luna as the program that wrote it. */
internal fun office4CoreProps(title: String) = XML_HEAD +
    "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
    "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" " +
    "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
    "<dc:title>${office4Xml(title)}</dc:title><dc:creator>Luna</dc:creator></cp:coreProperties>"
