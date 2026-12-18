package dev.hermeskotlin.core.office4

/** The three Office files a reply can be saved as. */
enum class Office4Format(val extension: String, val mime: String) {
    Word("docx", Office4Docx.MIME),
    Excel("xlsx", Office4Xlsx.MIME),
    PowerPoint("pptx", Office4Pptx.MIME),
}

/**
 * A reply saved as an Office file, written on the device with nothing sent anywhere: [Office4Format.Word] is the
 * whole reply, [Office4Format.Excel] its tables (null when it has none), [Office4Format.PowerPoint] a slide outline.
 */
object Office4Export {

    /** Which formats [markdown] can be saved as: Excel only when it holds a table. */
    fun formatsFor(markdown: String): List<Office4Format> {
        if (markdown.isBlank()) return emptyList()
        val hasTable = runCatching { office4Tables(markdown).isNotEmpty() }.getOrDefault(false)
        return Office4Format.entries.filter { it != Office4Format.Excel || hasTable }
    }

    /** The file's bytes, or null when [format] has nothing to hold (Excel without a table). */
    fun write(format: Office4Format, title: String, markdown: String): ByteArray? = when (format) {
        Office4Format.Word -> Office4Docx.fromMarkdown(title, markdown)
        Office4Format.Excel -> office4Tables(markdown).takeIf { it.isNotEmpty() }?.let { Office4Xlsx.write(title, it) }
        Office4Format.PowerPoint -> Office4Pptx.fromMarkdown(title, markdown)
    }

    /** A file name from [title]: no characters a file system refuses, at most 60 long, with the format's extension. */
    fun fileName(title: String, format: Office4Format): String {
        val base = title.map { if (it in "\\/:*?\"<>|" || it.code < 0x20) ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim().trim('.').take(60).trim()
        return (base.ifEmpty { "Hermes reply" }) + "." + format.extension
    }
}
