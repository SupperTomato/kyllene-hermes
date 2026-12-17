package dev.hermeskotlin.ui.entry3

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.PictureInPicture2
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.entry3.Entry3MiniChat
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The phone's ways to follow a chat over other apps (R3-10-6, R3-28-3): picture-in-picture for the open chat. Given by
 * the Android app; null elsewhere, and the menu row hides.
 */
interface Entry3OverApps {
    fun openPictureInPicture()
}

/** The chat menu's Picture in picture, while Settings › Triggers and shortcuts › Picture in picture is on. */
@Composable
fun Entry3PipMenuAction(dismiss: () -> Unit) {
    val over = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Entry3OverApps>() }.getOrNull() } ?: return
    val settings = rememberEntry3Settings() ?: return
    if (!settings.entryAutomation3.pipChat) return
    SheetAction(stringResource(Res.string.ea3_pip_menu), Lucide.PictureInPicture2, {
        dismiss()
        over.openPictureInPicture()
    })
}

/**
 * A chat drawn small: its title, its last messages and the reply streaming now ([mini]). With a [composer], a field and
 * Send under it (the floating chat); without, read only (picture-in-picture). [onOpen] opens the chat in the app, [onClose]
 * closes the small window.
 */
@Composable
fun Entry3MiniChatView(
    mini: Entry3MiniChat,
    modifier: Modifier = Modifier,
    composer: TextFieldState? = null,
    onSend: () -> Unit = {},
    onOpen: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 0.dp else 16.dp)
    Column(modifier.background(Theme[colors][background], shape).padding(if (compact) 6.dp else 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                mini.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.ea3_mini_untitled),
                style = Theme[typography][if (compact) caption else body].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (mini.running) Spinner(Modifier.size(if (compact) 10.dp else 14.dp))
            onOpen?.let { IconButton(Lucide.Maximize2, stringResource(Res.string.ea3_mini_open), onClick = it) }
            onClose?.let { IconButton(Lucide.X, stringResource(Res.string.ea3_mini_close), onClick = it) }
        }
        val scroll = rememberScrollState()
        LaunchedEffect(mini.lines.lastOrNull()?.text?.length, mini.lines.size) { scroll.scrollTo(scroll.maxValue) }
        Box(Modifier.weight(1f, fill = true).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp)) {
                if (mini.hasMore && !compact) {
                    Text(stringResource(Res.string.ea3_mini_more), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
                if (mini.lines.isEmpty()) {
                    Text(stringResource(Res.string.ea3_mini_empty), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
                mini.lines.forEach { line ->
                    Text(
                        if (line.mine) "› " + line.text else line.text.ifEmpty { "…" },
                        style = Theme[typography][if (compact) caption else bodySmall],
                        color = if (line.mine) Theme[colors][textSecondary] else Theme[colors][text],
                    )
                }
            }
        }
        if (composer != null) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextField(composer, Modifier.weight(1f), placeholder = stringResource(Res.string.ea3_mini_placeholder))
                Button(stringResource(Res.string.ea3_mini_send), onClick = onSend, size = ButtonSize.Small)
            }
        }
    }
}
