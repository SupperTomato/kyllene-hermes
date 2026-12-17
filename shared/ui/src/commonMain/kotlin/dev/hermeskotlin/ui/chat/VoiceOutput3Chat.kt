package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.UnplayedReply
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.readAloudText
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.withVoiceOutput3
import dev.hermeskotlin.ui.voice.ReadAloudMiniPlayer
import dev.hermeskotlin.ui.voice.ReadAloudState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * What read aloud shows above the composer (round 3): the player while a reply is read ([ReadAloudMiniPlayer]), its
 * speed kept in Settings as read aloud's speed; and, while nothing is read, a Replay for this chat's reply whose reading
 * broke off (UnplayedReplyStore), even after the app was closed. Called from ChatScreen with one line.
 */
@Composable
internal fun VoiceOutput3ChatStrip(actions: ChatActions, readAloud: ReadAloudState, state: ChatState) {
    val player = actions.readAloudPlayer ?: return
    val progress by player.progress.collectAsState()
    val prefs = LocalAppSettings.current
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull() }
    ReadAloudMiniPlayer(
        progress = progress,
        paused = readAloud.paused,
        followAlong = prefs.voiceOutput3.followAlong,
        onPause = actions::pauseReading,
        onResume = actions::resumeReading,
        onStop = actions::stopReading,
        onSkip = player::skipBy,
        onLines = player::skipLines,
        onSeek = player::seekTo,
        onSpeed = { speed ->
            if (player.setSpeed(speed)) store?.update { s -> s.withVoiceOutput3 { it.copy(readAloudSpeed = speed) } }
        },
    )
    if (readAloud.key == null && prefs.voiceOutput3.keepUnplayed) UnplayedReplay(actions, state)
}

/** "A spoken reply didn't finish" with Replay and Dismiss, for the newest such reply of this chat. */
@Composable
private fun UnplayedReplay(actions: ChatActions, state: ChatState) {
    val unplayed = remember { VoiceOutput3Services.unplayed() } ?: return
    val session = state.storedSessionId ?: return
    LaunchedEffect(unplayed) { unplayed.refresh() }
    val entries by unplayed.entries.collectAsState()
    val entry = entries.lastOrNull { it.session == session } ?: return
    val message = unplayedMessage(entry, state.messages) ?: return
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Theme[colors][surface])
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(Lucide.Volume2, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        Text(
            stringResource(Res.string.vo3_unplayed),
            style = Theme[typography][bodySmall],
            color = Theme[colors][text],
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
        )
        IconButton(Lucide.RotateCcw, contentDescription = stringResource(Res.string.vo3_unplayed_replay), onClick = {
            // Kept under a key the chat no longer uses: the reading keeps it under its own again.
            if (message.key != entry.key) scope.launch { unplayed.heard(entry.key) }
            actions.readAloud(message.key, message.text)
        })
        IconButton(Lucide.X, contentDescription = stringResource(Res.string.vo3_unplayed_dismiss), onClick = { scope.launch { unplayed.heard(entry.key) } })
    }
}

/**
 * The reply [entry] was kept for, in [messages]: by its key, or, after the app was opened again (when keys may be new),
 * the newest reply that reads the same. Null when it's no longer in the chat.
 */
internal fun unplayedMessage(entry: UnplayedReply, messages: List<ChatMessage>): ChatMessage.Assistant? {
    val replies = messages.filterIsInstance<ChatMessage.Assistant>()
    replies.firstOrNull { it.key == entry.key }?.let { return it }
    val said = readAloudText(entry.text)
    if (said.isEmpty()) return null
    return replies.lastOrNull { readAloudText(it.text) == said }
}
