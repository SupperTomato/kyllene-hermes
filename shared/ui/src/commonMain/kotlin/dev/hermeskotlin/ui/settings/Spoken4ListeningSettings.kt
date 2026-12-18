package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.Spoken4QueueEntry
import dev.hermeskotlin.ui.voice.spoken4Listening
import dev.hermeskotlin.ui.voice.spoken4SpeedKey
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Spoken4ListeningSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, address: String) {
    val listening = remember { spoken4Listening() }
    val gateway = remember(address) { GatewayUrl.parseOrNull(address) } ?: return
    listening ?: return
    val scope = rememberCoroutineScope()
    val queued by listening.queue.entries.collectAsState()
    val current by listening.playing.collectAsState()
    val reading by listening.reading.collectAsState()
    val connection by listening.connectionState.collectAsState()
    LaunchedEffect(listening) { listening.queue.load() }
    val entries = queued.filter { it.gateway == gateway.value }
    Spoken4ListeningRows(settings, onUpdate, entries, current, reading, (connection as? ConnectionState.Connected)?.gateway == gateway,
        { listening.play(gateway) }, listening::pause, listening::resume, listening::stop, { entry -> scope.launch { listening.remove(entry) } })
}

@Composable
internal fun Spoken4ListeningRows(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    entries: List<Spoken4QueueEntry>,
    current: Spoken4QueueEntry?,
    reading: dev.hermeskotlin.ui.voice.ReadAloudState,
    connected: Boolean,
    play: () -> Unit,
    pause: () -> Unit,
    resume: () -> Unit,
    stop: () -> Unit,
    remove: (Spoken4QueueEntry) -> Unit,
) {
    Divider()
    SwitchRow(stringResource(Res.string.spoken4_queue_switch), stringResource(Res.string.spoken4_queue_detail),
        settings.spoken4.queueInsteadOfReading, { on -> onUpdate { it.copy(spoken4 = it.spoken4.copy(queueInsteadOfReading = on)) } })
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.spoken4_queue_title), style = Theme[typography][heading])
        reading.error?.let { Text(it, style = Theme[typography][bodySmall]) }
        if (entries.isEmpty()) Text(stringResource(Res.string.spoken4_queue_empty), style = Theme[typography][bodySmall])
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val label = when {
                reading.paused -> Res.string.chat_resume_reading
                reading.key != null -> Res.string.chat_pause_reading
                else -> Res.string.spoken4_queue_play
            }
            Button(stringResource(label), enabled = connected, onClick = {
                when {
                    reading.paused -> resume()
                    reading.key != null -> pause()
                    else -> play()
                }
            })
            if (reading.key != null) Button(stringResource(Res.string.chat_stop_reading), stop, variant = ButtonVariant.Secondary)
        }
        entries.forEach { entry ->
            Divider()
            Text(entry.paragraphs.first(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = Theme[typography][body])
            val paragraph = current?.takeIf { it.sameReply(entry) }?.next ?: entry.next
            Text(stringResource(Res.string.spoken4_queue_paragraph, paragraph + 1, entry.paragraphs.size), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            val key = spoken4SpeedKey(entry.gateway, entry.profile)
            val speed = settings.spoken4.listenSpeeds[key] ?: settings.voiceOutput3.readAloudSpeed
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.spoken4_queue_speed, speed.toString()), {
                    val next = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).firstOrNull { it > speed } ?: 0.75f
                    onUpdate { it.copy(spoken4 = it.spoken4.copy(listenSpeeds = it.spoken4.listenSpeeds + (key to next))) }
                }, variant = ButtonVariant.Secondary)
                Button(stringResource(Res.string.spoken4_queue_remove), { remove(entry) }, variant = ButtonVariant.Outline)
            }
        }
    }
}
