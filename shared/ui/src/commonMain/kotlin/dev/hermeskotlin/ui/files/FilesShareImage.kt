package dev.hermeskotlin.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.ImageDown
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** The most of a reply a shared picture holds; a longer one ends with an ellipsis. */
const val FILES_CARD_MAX_CHARS = 6_000

/** [text] as it goes on a card: whole, or cut at a line or word near [FILES_CARD_MAX_CHARS] with an ellipsis. */
fun filesCardText(text: String): String {
    val trimmed = text.trim()
    if (trimmed.length <= FILES_CARD_MAX_CHARS) return trimmed
    val cut = trimmed.lastIndexOf('\n', FILES_CARD_MAX_CHARS).takeIf { it > FILES_CARD_MAX_CHARS / 2 }
        ?: trimmed.lastIndexOf(' ', FILES_CARD_MAX_CHARS).takeIf { it > FILES_CARD_MAX_CHARS / 2 }
        ?: FILES_CARD_MAX_CHARS
    return trimmed.substring(0, cut).trimEnd() + " …"
}

/**
 * A reply drawn as a card in the app's theme, shown first, then shared (or saved, on the desktop) as a PNG. The card
 * holds the reply's text and who said it, nothing else: no gateway, no chat title, no other messages.
 */
@Composable
internal fun FilesShareImageDialog(text: String, speaker: String, onDismiss: () -> Unit) {
    val layer = rememberGraphicsLayer()
    val media = rememberMediaActions()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    val card = remember(text) { filesCardText(text) }
    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = true, onBack = onDismiss)
        Column(Modifier.fillMaxSize().background(Theme[colors][background]).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.chat_close), onClick = onDismiss)
                Text(stringResource(Res.string.files3_share_title), style = Theme[typography][label], color = Theme[colors][textColor], modifier = Modifier.weight(1f))
                Button(
                    stringResource(if (isDesktop) Res.string.files3_share_save else Res.string.files3_share_send),
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch {
                            try {
                                val bitmap = layer.toImageBitmap()
                                val png = withContext(Dispatchers.Default) { filesEncodePng(bitmap) }
                                if (isDesktop) said = media.saveOutcome(png, "reply.png")?.text else media.share(png, "reply.png")
                            } catch (e: Exception) {
                                said = e.message
                            } finally {
                                busy = false
                            }
                        }
                    },
                    loading = busy,
                    size = ButtonSize.Small,
                )
            }
            said?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.padding(horizontal = 16.dp)) }
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier.width(420.dp).drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
                ) {
                    FilesReplyCard(card, speaker)
                }
            }
        }
    }
}

/** A reply's Share as picture. */
@Composable
internal fun filesShareImageItems(message: dev.hermeskotlin.core.chat.ChatMessage.Assistant, text: String): List<dev.hermeskotlin.ui.sessions.RowMenuItem> {
    if (message.streaming || text.isBlank()) return emptyList()
    var open by remember { mutableStateOf(false) }
    if (open) FilesShareImageDialog(text, "Hermes", onDismiss = { open = false })
    return listOf(dev.hermeskotlin.ui.sessions.RowMenuItem(stringResource(Res.string.files3_share_item), Lucide.ImageDown) { open = true })
}

/** The card itself: who spoke, then the reply as the chat shows it. */
@Composable
internal fun FilesReplyCard(text: String, speaker: String) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][background]).padding(12.dp)
            .background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(speaker, style = Theme[typography][label], color = Theme[colors][accentText], maxLines = 1, overflow = TextOverflow.Ellipsis)
        MarkdownText(text)
    }
}
