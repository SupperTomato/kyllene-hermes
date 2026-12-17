package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.DictationState
import kotlinx.coroutines.flow.flowOf
import org.jetbrains.compose.resources.stringResource

/**
 * The app's floating dictation pill: drawn over every screen while a chat's dictation goes on (or failed) away from that
 * chat (Dictation3Carry). Tapping it goes back to the chat ([onReturn]); Stop finishes the dictation, whose words go into
 * the chat's draft, ✕ throws it away, and a failure stays on it until Retry or ✕. [open] is the chat the app shows,
 * in front of everything when [inFront].
 */
@Composable
internal fun Dictation3Host(chat: ChatViewModel, open: ChatTarget, inFront: Boolean, onReturn: (ChatTarget) -> Unit) {
    val away by chat.dictation3Carry.away.collectAsStateWithLifecycle()
    val dictation by chat.voice.dictation.collectAsStateWithLifecycle()
    if (!dictation3PillShown(away, dictation, open, inFront)) return
    val going = away ?: return
    val retryable by remember(going) { if (going == away) chat.dictation3Carry.retryable() else flowOf(false) }.collectAsState(false)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
        Dictation3PillView(
            dictation = dictation,
            chatName = going.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.dict3_pill_new_chat),
            retryable = retryable,
            onOpen = { onReturn(going.target) },
            onStop = chat.voice::finishDictation,
            onDiscard = {
                if (dictation.active) {
                    chat.voice.cancelDictation()
                } else {
                    chat.voice.dismissDictationError()
                }
                chat.dictation3Carry.dismiss()
            },
            onRetry = {
                chat.voice.dismissDictationError()
                chat.dictation3Carry.retry()
            },
        )
    }
}

/** The pill itself, drawn from the dictation's state: a pure view, for the host and its snapshot. */
@Composable
internal fun Dictation3PillView(
    dictation: DictationState,
    chatName: String,
    retryable: Boolean,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val failed = !dictation.active && dictation.error != null
    val headline = when {
        failed -> dictation.error.orEmpty()
        dictation.transcribing -> stringResource(Res.string.dict3_pill_writing)
        else -> stringResource(Res.string.dict3_pill_dictating)
    }
    val openLabel = stringResource(Res.string.dict3_pill_open)
    Row(
        modifier
            .widthIn(max = 420.dp)
            .shadow(6.dp, CircleShape)
            .background(Theme[colors][surface2], CircleShape)
            .border(1.dp, Theme[colors][stroke], CircleShape)
            .clickable(onClickLabel = openLabel, onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            when {
                failed -> UnstyledIcon(Lucide.CircleAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(18.dp))
                dictation.transcribing -> Spinner(Modifier.size(16.dp))
                else -> Box(
                    Modifier.size(28.dp)
                        .background(Theme[colors][danger].copy(alpha = 0.12f + 0.4f * dictation.level), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    UnstyledIcon(Lucide.Mic, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(15.dp))
                }
            }
        }
        Column(Modifier.weight(1f, fill = false).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(headline, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(Res.string.dict3_pill_into, chatName),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (dictation.recording) {
            IconButton(Lucide.Square, stringResource(Res.string.dict3_pill_stop), onStop, tint = Theme[colors][danger], iconSize = 16.dp)
        }
        if (failed && retryable) {
            IconButton(Lucide.RotateCcw, stringResource(Res.string.dict3_pill_retry), onRetry, iconSize = 18.dp)
        }
        IconButton(Lucide.X, stringResource(Res.string.dict3_pill_discard), onDiscard, iconSize = 18.dp)
    }
}

/**
 * Back that would leave the app while the chat's dictation goes on waits once: a recording finishes, so its words are
 * written down, and the next Back leaves (Orca's leave hold). Back inside the app (the chat list, a room) goes on as
 * ever, the pill carrying the dictation. Composed before the app's other Back handlers, so any of them comes first.
 */
@Composable
internal fun Dictation3LeaveHold(chat: ChatViewModel, enabled: Boolean) {
    if (isDesktop) return
    val dictation by chat.voice.dictation.collectAsStateWithLifecycle()
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(dictation.active) { if (!dictation.active) held = false }
    PlatformBackHandler(enabled = enabled && dictation.active && !held) {
        held = true
        if (dictation.recording) chat.voice.finishDictation()
    }
}
