package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.RecentAudioHeard
import dev.hermeskotlin.core.voice.RecentAudioItem
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.recentAudio
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.FolderPageFrame
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import androidx.compose.ui.window.Dialog as WindowDialog

/** Whether the Recent audio page is open; the chat menu opens it. */
@Stable
internal class RecentAudioPanel {
    var open by mutableStateOf(false)
}

@Composable
internal fun rememberRecentAudioPanel(): RecentAudioPanel = remember { RecentAudioPanel() }

/** The chat menu's row: Recent audio. [dismiss] closes the menu first. */
@Composable
internal fun RecentAudioMenuAction(panel: RecentAudioPanel, dismiss: () -> Unit) {
    SheetAction(stringResource(Res.string.vo3_recent_audio), Lucide.AudioLines, {
        dismiss()
        panel.open = true
    })
}

/**
 * Recent audio (R3-14-9): the clips Hermes sent in the chats last active on [gateway] for [profile], newest first, the
 * ones not yet played marked new, from this device's saved copies (so it shows at once and offline). Each plays here,
 * or opens its chat ([onOpenChat]) to reply.
 */
@Composable
internal fun RecentAudioOverlay(panel: RecentAudioPanel, gateway: GatewayUrl, profile: String?, onOpenChat: (sessionId: String, title: String?) -> Unit) {
    if (!panel.open) return
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val cache = remember(koin) { koin?.getOrNull<OfflineCache>() }
    val media = remember(koin) { koin?.getOrNull<MediaApi>() }
    val player = remember(koin) { koin?.getOrNull<SpeechPlayer>() }
    val heard = remember(koin) { koin?.getOrNull<KeyValueStore>()?.let { RecentAudioHeard(it) } }
    var items by remember(gateway, profile) { mutableStateOf<List<RecentAudioItem>?>(null) }
    LaunchedEffect(gateway, profile) {
        heard?.refresh()
        items = cache?.let { runCatching { recentAudio(it, gateway, profile) }.getOrNull() }.orEmpty()
    }
    val played by (heard?.heard ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<String>()) }).collectAsState()
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val couldnt = stringResource(Res.string.vo3_recent_audio_failed)
    fun close() {
        job?.cancel()
        panel.open = false
    }
    fun play(item: RecentAudioItem) {
        job?.cancel()
        if (playing == item.key) {
            playing = null
            return
        }
        val api = media ?: return
        val speaker = player ?: return
        playing = item.key
        problem = null
        job = scope.launch {
            try {
                when (val got = api.download(gateway, item.source.removePrefix("file://"), profile)) {
                    is ApiResult.Success -> {
                        heard?.played(item.key)
                        speaker.play(SpokenAudio(got.value, recentAudioMime(item.name)))
                    }
                    else -> problem = couldnt
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = couldnt
            } finally {
                if (playing == item.key) playing = null
            }
        }
    }
    WindowDialog(onDismissRequest = ::close, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = true, onBack = ::close)
        FolderPageFrame {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.vo3_recent_audio_close), onClick = ::close)
                Text(stringResource(Res.string.vo3_recent_audio), style = Theme[typography][title], color = Theme[colors][text], modifier = Modifier.weight(1f))
            }
            problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 16.dp)) }
            val list = items
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.vo3_recent_audio_empty), style = Theme[typography][body], color = Theme[colors][textTertiary])
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.key }) { item ->
                        RecentAudioRow(
                            item = item,
                            new = item.key !in played,
                            playing = playing == item.key,
                            canPlay = media != null && player != null,
                            onPlay = { play(item) },
                            onOpen = {
                                scope.launch { heard?.played(item.key) }
                                close()
                                onOpenChat(item.sessionId, item.chatTitle)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentAudioRow(item: RecentAudioItem, new: Boolean, playing: Boolean, canPlay: Boolean, onPlay: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (new) Theme[colors][accent] else Theme[colors][background]))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = Theme[typography][body], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            val title = item.chatTitle ?: stringResource(Res.string.vo3_recent_audio_untitled)
            val whenSent = item.at?.let { recentAudioTime(localMoment((it * 1000).toLong())) }
            Text(
                listOfNotNull(title, whenSent, if (new) stringResource(Res.string.vo3_recent_audio_new) else null).joinToString(" · "),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canPlay) {
            IconButton(
                if (playing) Lucide.Square else Lucide.Play,
                contentDescription = stringResource(if (playing) Res.string.vo3_recent_audio_stop else Res.string.vo3_recent_audio_play, item.name),
                onClick = onPlay,
            )
        }
        IconButton(Lucide.MessageSquare, contentDescription = stringResource(Res.string.vo3_recent_audio_open, item.name), onClick = onOpen)
    }
}

/** "2026-12-17 09:05", for a row. */
internal fun recentAudioTime(m: dev.hermeskotlin.ui.components.LocalMoment): String {
    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${m.year}-${two(m.month)}-${two(m.day)} ${two(m.hour)}:${two(m.minute)}"
}

/** The audio type a clip's name says, for the player. */
internal fun recentAudioMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "ogg", "oga", "opus" -> "audio/ogg"
    "wav" -> "audio/wav"
    "m4a", "aac", "mp4" -> "audio/mp4"
    "flac" -> "audio/flac"
    "webm" -> "audio/webm"
    else -> "audio/mpeg"
}
