package dev.hermeskotlin.ui.entry3

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowUp
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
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
 * closes the small window. Luna's look: sheet glass, the moon beside the title (its arc turning while Hermes works), your
 * words in the user bubble and Hermes's as plain text.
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
    val shape = RoundedCornerShape(if (compact) 0.dp else 22.dp)
    Column(
        modifier
            .then(if (compact) Modifier.background(Theme[colors][surfaceElevated]) else Modifier.glass(shape, Theme[colors][surfaceElevated], floating = true))
            .padding(if (compact) 6.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
            MoonOrb(if (compact) 18.dp else 28.dp, if (mini.running) MoonOrbState.Thinking else MoonOrbState.Idle)
            Text(
                mini.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.ea3_mini_untitled),
                style = if (compact) Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold) else Theme[typography][heading].copy(fontSize = 16.sp, lineHeight = 20.sp),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            onOpen?.let { IconButton(Lucide.Maximize2, stringResource(Res.string.ea3_mini_open), onClick = it) }
            onClose?.let { IconButton(Lucide.X, stringResource(Res.string.ea3_mini_close), onClick = it) }
        }
        val scroll = rememberScrollState()
        LaunchedEffect(mini.lines.lastOrNull()?.text?.length, mini.lines.size) { scroll.scrollTo(scroll.maxValue) }
        Box(Modifier.weight(1f, fill = true).fillMaxWidth().padding(top = if (compact) 4.dp else 8.dp)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp)) {
                if (mini.hasMore && !compact) {
                    Text(stringResource(Res.string.ea3_mini_more), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
                if (mini.lines.isEmpty()) {
                    Text(stringResource(Res.string.ea3_mini_empty), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
                mini.lines.forEach { line ->
                    if (line.mine) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            Text(
                                line.text,
                                style = Theme[typography][if (compact) caption else bodySmall],
                                color = Theme[colors][onUserBubble],
                                modifier = Modifier
                                    .fillMaxWidth(0.86f)
                                    .wrapContentWidth(Alignment.End)
                                    .clip(RoundedCornerShape(if (compact) 10.dp else 16.dp))
                                    .background(Theme[colors][userBubble])
                                    .border(1.dp, Theme[colors][userBubbleStroke], RoundedCornerShape(if (compact) 10.dp else 16.dp))
                                    .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 4.dp else 7.dp),
                            )
                        }
                    } else {
                        Text(
                            line.text.ifEmpty { "…" },
                            style = Theme[typography][if (compact) caption else bodySmall],
                            color = Theme[colors][text],
                        )
                    }
                }
            }
        }
        if (composer != null) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextField(composer, Modifier.weight(1f), placeholder = stringResource(Res.string.ea3_mini_placeholder))
                IconButton(
                    Lucide.ArrowUp,
                    stringResource(Res.string.ea3_mini_send),
                    onClick = onSend,
                    containerColor = Theme[colors][accent],
                    tint = Theme[colors][onAccent],
                )
            }
        }
    }
}
