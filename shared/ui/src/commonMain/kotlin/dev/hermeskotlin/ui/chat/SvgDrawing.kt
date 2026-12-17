package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ReplyMedia
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.ui.resources.*
import kotlin.io.encoding.Base64
import org.jetbrains.compose.resources.stringResource

/**
 * An SVG a reply delivered (`MEDIA:chart.svg`, `![chart](/out/chart.svg)`, an SVG `data:` URL) that lives on the
 * gateway or came from a tool: Android has no SVG decoder Compose can use, so these were pictures that never
 * showed. One from the open web keeps the picture path, which waits for a tap like any web picture.
 */
internal fun ReplyMedia.isSvgDrawing(): Boolean {
    if (!isImage) return false
    if (source.startsWith("data:image/svg+xml", ignoreCase = true)) return true
    val local = onGateway || generated
    return local && source.substringBefore('?').substringBefore('#').lowercase().endsWith(".svg")
}

/**
 * A page that only draws [svg] as an `<img>` from a `data:` URL, as wide as the page, on white: drawings are made
 * for paper, and dark lines on a dark chat would vanish. As an image, scripts in the drawing don't run and it
 * fetches nothing; the page itself runs in the platform's browser with no scripts or network ([HtmlBody]).
 */
internal fun svgDocument(svg: String): String {
    val data = "data:image/svg+xml;base64," + Base64.encode(svg.encodeToByteArray())
    return "<!doctype html><html><head><meta charset=\"utf-8\">" +
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<style>html,body{margin:0;padding:0;background:#fff}" +
        "img{display:block;width:100%;height:auto;max-width:100%}</style></head>" +
        "<body><img alt=\"\" src=\"$data\"></body></html>"
}

/**
 * The drawing in the feed: a fixed-height card on white under the file's name (with Save and Share), and a tap
 * opens it in the viewer, where it can be zoomed or read as source. Where the platform has no browser to draw
 * it with, only the card shows.
 */
@Composable
internal fun ReplySvg(item: ReplyMedia) {
    val load = LocalMediaLoader.current
    val bytes by produceState<ByteArray?>(null, item.source) {
        value = if (item.source.startsWith("data:", ignoreCase = true)) svgDataBytes(item.source) else load(item.source)
    }
    var preview by remember(item) { mutableStateOf<ChatPreview?>(null) }
    val name = item.name.ifBlank { "drawing.svg" }.let { if (it.lowercase().endsWith(".svg")) it else "$it.svg" }
    InlineFilePreviewFrame(
        item,
        maxWidth = READING_WIDTH,
        download = { bytes?.let { FileDownload.Ready(it) } ?: load(item.source)?.let { FileDownload.Ready(it) } ?: FileDownload.Failed(FileProblem.CouldNotOpen) },
    ) {
        val current = bytes
        val document = remember(current) { current?.let { svgDocument(it.decodeToString()) } }
        Box(
            Modifier.fillMaxWidth().height(SVG_FEED_HEIGHT).background(Color.White)
                .semantics { contentDescription = name }
                .clickable(enabled = current != null) { current?.let { preview = ChatPreview(name, it) } },
            contentAlignment = Alignment.Center,
        ) {
            when {
                document == null -> Spinner()
                !HtmlBody(document, rememberWidgetTheme(), Modifier.fillMaxSize()) -> Text(
                    stringResource(Res.string.portmedia_svg_no_drawing),
                    style = Theme[typography][bodySmall],
                    color = Color.DarkGray,
                    modifier = Modifier.padding(12.dp),
                )
            }
            // Over the drawing, taking its touches: a drag scrolls the chat and a tap opens it.
            Box(Modifier.fillMaxSize().clickable(enabled = current != null) { current?.let { preview = ChatPreview(name, it) } })
        }
    }
    preview?.let { ChatFilePreview(it, onDismiss = { preview = null }) }
}

/** An SVG `data:` URL's bytes, base64 or percent-encoded; null when it isn't one. */
internal fun svgDataBytes(url: String): ByteArray? {
    if (!url.startsWith("data:", ignoreCase = true)) return null
    val header = url.substringAfter(':').substringBefore(',')
    val payload = url.substringAfter(',', "")
    return try {
        if (header.endsWith(";base64", ignoreCase = true)) Base64.decode(payload) else percentDecode(payload).encodeToByteArray()
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun percentDecode(text: String): String {
    val out = StringBuilder()
    val bytes = mutableListOf<Byte>()
    var i = 0
    fun flush() {
        if (bytes.isNotEmpty()) {
            out.append(bytes.toByteArray().decodeToString())
            bytes.clear()
        }
    }
    while (i < text.length) {
        val c = text[i]
        val hex = if (c == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) {
            bytes += hex.toByte()
            i += 3
        } else {
            flush()
            out.append(c)
            i++
        }
    }
    flush()
    return out.toString()
}

private val SVG_FEED_HEIGHT = 240.dp
