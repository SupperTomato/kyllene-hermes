package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.WandSparkles
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.replyformats.ReplyFormats
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import org.jetbrains.compose.resources.stringResource

/**
 * "Design a format…" in a settled reply's menu, in an open chat (Settings › Chat › Reply formats): a sheet to describe
 * how replies like this one should look, which asks Hermes for a ```luna-format-draft (a paid turn, only on the tap of
 * Ask Hermes) or puts that request in the composer to look over first. The draft comes back as a preview with Approve.
 */
@Composable
internal fun replyFormatItems(message: ChatMessage.Assistant, text: String): List<RowMenuItem> {
    if (!LocalAppSettings.current.replies4.replyFormats || message.streaming || text.isBlank()) return emptyList()
    val host = LocalReplyCardsHost.current ?: return emptyList()
    var open by remember { mutableStateOf(false) }
    // Composed only once opened: every reply's menu offers it.
    if (open) ReplyFormatStudioSheet(text, host, onClose = { open = false })
    return listOf(RowMenuItem(stringResource(Res.string.replies4_format_design), Lucide.WandSparkles) { open = true })
}

@Composable
internal fun ReplyFormatStudioSheet(reply: String, host: ReplyCardsHost?, onClose: () -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val wish = rememberTextFieldState()
    BottomSheet(visible = visible, onDismiss = { visible = false; onClose() }) {
        SheetHeader(stringResource(Res.string.replies4_format_studio_title), stringResource(Res.string.replies4_format_studio_detail))
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(
                wish,
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(Res.string.replies4_format_studio_hint),
                singleLine = false,
                maxLines = 5,
            )
            Text(stringResource(Res.string.replies4_format_send_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                if (host != null) {
                    Button(stringResource(Res.string.replies4_format_compose), onClick = {
                        host.compose(ReplyFormats.draftPrompt(reply, wish.text.toString()))
                        visible = false
                    }, variant = ButtonVariant.Ghost)
                }
                val send = host?.send
                Button(
                    stringResource(Res.string.replies4_format_send),
                    onClick = {
                        send?.invoke(ReplyFormats.draftPrompt(reply, wish.text.toString()))
                        visible = false
                    },
                    enabled = send != null,
                    leadingIcon = Lucide.Send,
                )
            }
        }
    }
}
