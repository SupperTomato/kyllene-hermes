package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.TranscriptEvent
import dev.hermeskotlin.ui.chat.transcriptText

/** One part of a PDF: an optional [heading] (who said it) and its [body] as plain text. */
data class FilesPdfSection(val heading: String?, val body: String)

/** What goes into a PDF: its [title] at the top, then its sections, laid out on A4 pages. */
data class FilesPdfDoc(val title: String, val sections: List<FilesPdfSection>)

/** Lays out [doc] on A4 pages and gives back the PDF; fails where it can't be written here. */
internal expect suspend fun filesWritePdf(doc: FilesPdfDoc): ByteArray

/** Markdown as text to read on paper: emphasis marks, link targets kept in brackets, heading hashes and fences gone. */
fun filesPlainText(markdown: String): String {
    val out = StringBuilder()
    var inFence = false
    for (raw in markdown.lines()) {
        val trimmed = raw.trim()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            inFence = !inFence
            continue
        }
        if (inFence) {
            out.appendLine(raw)
            continue
        }
        var line = raw
        line = line.replace(Regex("""^\s{0,3}#{1,6}\s+"""), "")
        line = line.replace(Regex("""!\[([^\]]*)]\(([^)]*)\)"""), "$1")
        line = line.replace(Regex("""\[([^\]]+)]\(([^)\s]+)[^)]*\)"""), "$1 ($2)")
        line = line.replace(Regex("""(\*\*|__)(.+?)\1"""), "$2")
        line = line.replace(Regex("""(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?![\w*])"""), "$1")
        line = line.replace(Regex("""`([^`]+)`"""), "$1")
        line = line.replace(Regex("""^\s*[-*+]\s+"""), "• ")
        if (Regex("""^\s*\|?\s*:?-{3,}""").containsMatchIn(line) && line.trim().all { it in "|-: " }) continue
        out.appendLine(line)
    }
    return out.toString().trimEnd()
}

/** The conversation as [FilesPdfDoc]: each prompt and reply under its speaker, like the Markdown export. */
fun filesChatPdf(title: String, messages: List<ChatMessage>, you: String, hermes: String, attached: String): FilesPdfDoc = FilesPdfDoc(
    title,
    messages.mapNotNull { message ->
        when (message) {
            is ChatMessage.User -> if (message.hidden) null else FilesPdfSection(
                you,
                (listOf(filesPlainText(message.text.trim())).filter { it.isNotBlank() } + message.attachments.map { "$attached ${it.name}" }).joinToString("\n"),
            ).takeIf { it.body.isNotBlank() }
            is ChatMessage.Assistant -> message.transcriptText().takeIf { it.isNotBlank() }?.let { FilesPdfSection(hermes, filesPlainText(it.trim())) }
            is ChatMessage.Event -> (message.event as? TranscriptEvent.FromBot)?.let { FilesPdfSection(it.sender, filesPlainText(it.body.trim())) }
            else -> null
        }
    },
)

/** `my-title.pdf`. */
fun filesPdfName(title: String): String =
    title.trim().lowercase().replace(Regex("[^a-z0-9._-]+"), "-").trim('-').take(48).ifEmpty { "chat" } + ".pdf"
