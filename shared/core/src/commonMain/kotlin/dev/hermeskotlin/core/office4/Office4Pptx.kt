package dev.hermeskotlin.core.office4

/** One slide: its title and its bullet points (each with an indent level). */
data class Office4Slide(val title: String, val bullets: List<Pair<Int, String>>)

/**
 * A PowerPoint deck (.pptx) of a reply as a slide outline: each heading starts a slide; the lists and paragraphs under
 * it are its bullets (long runs go on to a continued slide). A reply without headings gets one title slide and its
 * points after. Widescreen 16:9, one master and one Title-and-Content layout, the theme PowerPoint requires.
 */
object Office4Pptx {
    const val MIME = "application/vnd.openxmlformats-officedocument.presentationml.presentation"

    /** Bullets per slide before it continues on the next one. */
    const val BULLETS_PER_SLIDE = 7

    fun fromMarkdown(title: String, markdown: String): ByteArray = write(title, outline(title, office4Blocks(markdown)))

    /** The slides [blocks] make, under the deck's [title]. */
    fun outline(title: String, blocks: List<Office4Block>): List<Office4Slide> {
        val slides = mutableListOf<Office4Slide>()
        var heading = title
        var bullets = mutableListOf<Pair<Int, String>>()
        var sawHeading = false
        fun close() {
            bullets.chunked(BULLETS_PER_SLIDE).ifEmpty { listOf(emptyList()) }.forEachIndexed { i, chunk ->
                slides += Office4Slide(if (i == 0) heading else "$heading (${i + 1})", chunk)
            }
            bullets = mutableListOf()
        }
        fun text(runs: List<Office4Run>) = runs.joinToString("") { it.text }.replace('\n', ' ').trim()
        for (block in blocks) {
            when (block) {
                is Office4Block.Heading -> {
                    // What came before the first heading goes on a slide under the deck's title.
                    if (bullets.isNotEmpty() || sawHeading) close()
                    heading = text(block.runs).ifBlank { title }
                    sawHeading = true
                }
                is Office4Block.Item -> bullets += block.depth.coerceAtMost(3) to text(block.runs)
                is Office4Block.Paragraph -> text(block.runs).takeIf { it.isNotEmpty() }?.let { bullets += 0 to it.take(300) }
                is Office4Block.Quote -> bullets += 0 to "\u201C${text(block.runs)}\u201D"
                is Office4Block.Table -> block.table.rows.forEach { row -> bullets += 0 to row.filter { it.isNotBlank() }.joinToString(" \u00B7 ") }
                is Office4Block.Code -> block.text.lines().firstOrNull { it.isNotBlank() }?.let { bullets += 0 to it.trim() }
                Office4Block.Rule -> {}
            }
        }
        if (bullets.isNotEmpty() || sawHeading) close()
        // A deck whose first slide is a section of its own opens with the reply's title.
        if (slides.isEmpty() || slides.first().title != title) slides.add(0, Office4Slide(title, emptyList()))
        return slides
    }

    fun write(title: String, slides: List<Office4Slide>): ByteArray {
        val deck = slides.ifEmpty { listOf(Office4Slide(title, emptyList())) }
        val zip = Office4Zip()
        zip.add("[Content_Types].xml", contentTypes(deck.size))
        zip.add("_rels/.rels", office4PackageRels("ppt/presentation.xml"))
        zip.add("docProps/core.xml", office4CoreProps(title))
        zip.add("ppt/presentation.xml", presentation(deck.size))
        zip.add("ppt/_rels/presentation.xml.rels", presentationRels(deck.size))
        zip.add("ppt/slideMasters/slideMaster1.xml", MASTER)
        zip.add("ppt/slideMasters/_rels/slideMaster1.xml.rels", rels("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml"))
        zip.add("ppt/slideLayouts/slideLayout1.xml", LAYOUT)
        zip.add("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels("slideMaster" to "../slideMasters/slideMaster1.xml"))
        zip.add("ppt/theme/theme1.xml", THEME)
        // Optional for the format, but PowerPoint itself always writes them.
        zip.add("ppt/presProps.xml", XML_HEAD + "<p:presentationPr xmlns:a=\"$A\" xmlns:r=\"$OFFICE_RELS\" xmlns:p=\"$P\"/>")
        zip.add("ppt/viewProps.xml", XML_HEAD + "<p:viewPr xmlns:a=\"$A\" xmlns:r=\"$OFFICE_RELS\" xmlns:p=\"$P\"/>")
        zip.add("ppt/tableStyles.xml", XML_HEAD + "<a:tblStyleLst xmlns:a=\"$A\" def=\"{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}\"/>")
        deck.forEachIndexed { i, s ->
            zip.add("ppt/slides/slide${i + 1}.xml", slide(s))
            zip.add("ppt/slides/_rels/slide${i + 1}.xml.rels", rels("slideLayout" to "../slideLayouts/slideLayout1.xml"))
        }
        return zip.bytes()
    }

    private fun rels(vararg targets: Pair<String, String>) = XML_HEAD + "<Relationships xmlns=\"$PACKAGE_RELS\">" +
        targets.mapIndexed { i, (type, target) -> "<Relationship Id=\"rId${i + 1}\" Type=\"$OFFICE_RELS/$type\" Target=\"$target\"/>" }.joinToString("") +
        "</Relationships>"

    private fun presentation(count: Int) = XML_HEAD +
        "<p:presentation xmlns:a=\"$A\" xmlns:r=\"$OFFICE_RELS\" xmlns:p=\"$P\" saveSubsetFonts=\"1\">" +
        "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst>" +
        "<p:sldIdLst>" + (1..count).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId${it + 1}\"/>" } + "</p:sldIdLst>" +
        "<p:sldSz cx=\"$WIDTH\" cy=\"$HEIGHT\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/>" +
        "<p:defaultTextStyle><a:defPPr><a:defRPr lang=\"en-US\"/></a:defPPr></p:defaultTextStyle>" +
        "</p:presentation>"

    private fun presentationRels(count: Int) = XML_HEAD + "<Relationships xmlns=\"$PACKAGE_RELS\">" +
        "<Relationship Id=\"rId1\" Type=\"$OFFICE_RELS/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>" +
        (1..count).joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$OFFICE_RELS/slide\" Target=\"slides/slide$it.xml\"/>" } +
        "<Relationship Id=\"rId${count + 2}\" Type=\"$OFFICE_RELS/theme\" Target=\"theme/theme1.xml\"/>" +
        "<Relationship Id=\"rId${count + 3}\" Type=\"$OFFICE_RELS/presProps\" Target=\"presProps.xml\"/>" +
        "<Relationship Id=\"rId${count + 4}\" Type=\"$OFFICE_RELS/viewProps\" Target=\"viewProps.xml\"/>" +
        "<Relationship Id=\"rId${count + 5}\" Type=\"$OFFICE_RELS/tableStyles\" Target=\"tableStyles.xml\"/>" +
        "</Relationships>"

    private fun contentTypes(count: Int) = XML_HEAD +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>" +
        "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>" +
        "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>" +
        "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
        "<Override PartName=\"/ppt/presProps.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presProps+xml\"/>" +
        "<Override PartName=\"/ppt/viewProps.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.viewProps+xml\"/>" +
        "<Override PartName=\"/ppt/tableStyles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.tableStyles+xml\"/>" +
        (1..count).joinToString("") { "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" } +
        "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
        "</Types>"

    private fun slide(s: Office4Slide): String {
        val body = if (s.bullets.isEmpty()) {
            "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>"
        } else {
            s.bullets.joinToString("") { (level, text) ->
                "<a:p><a:pPr lvl=\"$level\"/><a:r><a:rPr lang=\"en-US\" dirty=\"0\"/><a:t>${office4Xml(text)}</a:t></a:r></a:p>"
            }
        }
        return XML_HEAD + "<p:sld xmlns:a=\"$A\" xmlns:r=\"$OFFICE_RELS\" xmlns:p=\"$P\"><p:cSld><p:spTree>" + GROUP +
            shape(2, "Title 1", "<p:ph type=\"title\"/>", null, "<a:p><a:r><a:rPr lang=\"en-US\" dirty=\"0\"/><a:t>${office4Xml(s.title)}</a:t></a:r></a:p>") +
            shape(3, "Content 2", "<p:ph idx=\"1\"/>", null, body) +
            "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"
    }

    /** A placeholder shape; [frame] places it (the master's own), null inherits from the layout. */
    private fun shape(id: Int, name: String, placeholder: String, frame: String?, paragraphs: String): String =
        "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"$name\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr>$placeholder</p:nvPr></p:nvSpPr>" +
            "<p:spPr>${frame.orEmpty()}</p:spPr><p:txBody><a:bodyPr/><a:lstStyle/>$paragraphs</p:txBody></p:sp>"

    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val P = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val WIDTH = 12192000
    private const val HEIGHT = 6858000

    private const val GROUP = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"

    private fun frame(x: Long, y: Long, cx: Long, cy: Long) = "<a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>"

    private val TITLE_FRAME = frame(838200, 365125, 10515600, 1325563)
    private val BODY_FRAME = frame(838200, 1825625, 10515600, 4351338)

    private fun level(n: Int, size: Int) =
        "<a:lvl${n}pPr marL=\"${228600 + 457200 * (n - 1)}\" indent=\"-228600\"><a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/>" +
            "<a:defRPr sz=\"$size\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mn-lt\"/></a:defRPr></a:lvl${n}pPr>"

    private val MASTER = XML_HEAD +
        "<p:sldMaster xmlns:a=\"$A\" xmlns:r=\"$OFFICE_RELS\" xmlns:p=\"$P\"><p:cSld>" +
        "<p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg><p:spTree>" + GROUP +
        shape(2, "Title Placeholder 1", "<p:ph type=\"title\"/>", TITLE_FRAME, "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>") +
        shape(3, "Text Placeholder 2", "<p:ph type=\"body\" idx=\"1\"/>", BODY_FRAME, "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>") +
        "</p:spTree></p:cSld>" +
        "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>" +
        "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>" +
        "<p:txStyles>" +
        "<p:titleStyle><a:lvl1pPr algn=\"l\"><a:defRPr sz=\"4000\" b=\"1\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mj-lt\"/></a:defRPr></a:lvl1pPr></p:titleStyle>" +
        "<p:bodyStyle>" + level(1, 2400) + level(2, 2000) + level(3, 1800) + level(4, 1600) + "</p:bodyStyle>" +
        "<p:otherStyle><a:defPPr><a:defRPr lang=\"en-US\"/></a:defPPr></p:otherStyle>" +
        "</p:txStyles></p:sldMaster>"

    private val LAYOUT = XML_HEAD +
        "<p:sldLayout xmlns:a=\"$A\" xmlns:r=\"$OFFICE_RELS\" xmlns:p=\"$P\" type=\"obj\" preserve=\"1\"><p:cSld name=\"Title and Content\"><p:spTree>" + GROUP +
        shape(2, "Title 1", "<p:ph type=\"title\"/>", null, "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>") +
        shape(3, "Content Placeholder 2", "<p:ph idx=\"1\"/>", null, "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>") +
        "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"

    private fun srgb(hex: String) = "<a:srgbClr val=\"$hex\"/>"
    private fun solid(clr: String) = "<a:solidFill>$clr</a:solidFill>"
    private const val PH = "<a:schemeClr val=\"phClr\"/>"

    private val THEME = XML_HEAD +
        "<a:theme xmlns:a=\"$A\" name=\"Luna\"><a:themeElements>" +
        "<a:clrScheme name=\"Luna\">" +
        "<a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/></a:dk1><a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1>" +
        "<a:dk2>${srgb("1F2A44")}</a:dk2><a:lt2>${srgb("EEF0F5")}</a:lt2>" +
        "<a:accent1>${srgb("C9A227")}</a:accent1><a:accent2>${srgb("6C7BD9")}</a:accent2><a:accent3>${srgb("7FE0C9")}</a:accent3>" +
        "<a:accent4>${srgb("F2A7C3")}</a:accent4><a:accent5>${srgb("9DB4FF")}</a:accent5><a:accent6>${srgb("C9D1E0")}</a:accent6>" +
        "<a:hlink>${srgb("2F5BD3")}</a:hlink><a:folHlink>${srgb("7A4BC2")}</a:folHlink>" +
        "</a:clrScheme>" +
        "<a:fontScheme name=\"Luna\"><a:majorFont><a:latin typeface=\"Calibri Light\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>" +
        "<a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"Luna\">" +
        "<a:fillStyleLst>${solid(PH)}${solid(PH)}${solid(PH)}</a:fillStyleLst>" +
        "<a:lnStyleLst>" + listOf(6350, 12700, 19050).joinToString("") { "<a:ln w=\"$it\" cap=\"flat\" cmpd=\"sng\" algn=\"ctr\">${solid(PH)}<a:prstDash val=\"solid\"/></a:ln>" } + "</a:lnStyleLst>" +
        "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>" +
        "<a:bgFillStyleLst>${solid(PH)}${solid(PH)}${solid(PH)}</a:bgFillStyleLst>" +
        "</a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"
}
