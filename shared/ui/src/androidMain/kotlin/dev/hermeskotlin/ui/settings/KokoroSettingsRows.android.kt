package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.engines.KokoroPack
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.engines.KokoroVoice
import dev.hermeskotlin.core.voice.engines.SpeechModelProblem
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.voiceOutput3SampleText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The Kokoro offline voice pack (R3-12-12): what it is and its size, a download asked for first (with the room it takes
 * and a word when the network is metered), its progress and Stop, then on/off, an English and a Mandarin voice to hear
 * and pick, a speed, and Delete. Only where the app has one (the `full` flavour).
 */
@Composable
internal fun ColumnScope.KokoroRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, kokoro: KokoroVoice, player: SpeechPlayer?) {
    val title = stringResource(Res.string.vo3_kokoro_title)
    val size = formatBytes(KokoroPack.totalBytes)
    val detail = stringResource(Res.string.vo3_kokoro_detail, size)
    if (!settingShown(title, detail)) return
    val state by kokoro.state.collectAsState()
    val unsupported = remember(kokoro) { kokoro.unsupported() }
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val phone = settings.voiceOutput3Phone
    Divider()
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        val status = if (unsupported != null) stringResource(Res.string.vo3_kokoro_unsupported) else when (val s = state) {
            KokoroState.NotInstalled -> null
            KokoroState.Installed -> stringResource(Res.string.speng_model_installed, size)
            is KokoroState.Downloading -> stringResource(Res.string.speng_model_downloading, formatBytes(s.done), formatBytes(s.total))
            is KokoroState.Failed -> stringResource(
                when (s.problem) {
                    SpeechModelProblem.NoSpace -> Res.string.speng_model_failed_space
                    SpeechModelProblem.Network -> Res.string.speng_model_failed_network
                    SpeechModelProblem.Checksum -> Res.string.speng_model_failed_checksum
                    SpeechModelProblem.Unsupported, SpeechModelProblem.Other -> Res.string.speng_model_failed_other
                },
            )
        }
        status?.let { Text(it, style = Theme[typography][bodySmall], color = if (state is KokoroState.Failed || unsupported != null) Theme[colors][warning] else Theme[colors][textSecondary]) }
        if (unsupported == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (state) {
                    KokoroState.Installed -> Button(stringResource(Res.string.speng_model_delete), onClick = { deleting = true }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                    is KokoroState.Downloading -> {
                        Spinner(Modifier.size(18.dp))
                        Button(stringResource(Res.string.speng_model_stop), onClick = kokoro::cancel, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                    }
                    else -> Button(stringResource(Res.string.speng_model_download), onClick = { asking = true }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                }
            }
        }
    }
    if (state == KokoroState.Installed && unsupported == null) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.vo3_kokoro_use),
            detail = stringResource(Res.string.vo3_kokoro_use_detail),
            checked = phone.kokoro,
            onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3Phone { it.copy(kokoro = on) } } },
        )
        if (phone.kokoro) {
            var hearing by remember { mutableStateOf<Job?>(null) }
            for (language in listOf("en", "zh")) {
                Divider()
                val picked = if (language == "en") phone.kokoroEnglishVoice else phone.kokoroChineseVoice
                Text(
                    dev.hermeskotlin.ui.voice.voiceOutput3LanguageName(language),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
                KokoroPack.speakers.filter { it.language == language }.forEach { speaker ->
                    VoiceChoiceRow(
                        label = speaker.name,
                        selected = KokoroPack.speaker(picked, language).id == speaker.id,
                        onClick = {
                            onUpdate { s ->
                                s.withVoiceOutput3Phone { if (language == "en") it.copy(kokoroEnglishVoice = speaker.id) else it.copy(kokoroChineseVoice = speaker.id) }
                            }
                        },
                        onHear = player?.let { speaker2 ->
                            {
                                hearing?.cancel()
                                hearing = scope.launch {
                                    runCatching { kokoro.speak(listOf(voiceOutput3SampleText(language) to language), speaker2, 1f) { speaker.id } }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
    Dialog(
        visible = asking,
        onDismissRequest = { asking = false },
        title = stringResource(Res.string.speng_download_title, title),
        message = stringResource(Res.string.speng_download_message, size, formatBytes(kokoro.freeBytes())) +
            if (kokoro.metered()) " " + stringResource(Res.string.speng_download_metered) else "",
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { asking = false }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.speng_model_download), onClick = {
                kokoro.download()
                onUpdate { s -> s.withVoiceOutput3Phone { it.copy(kokoro = true) } }
                asking = false
            })
        },
    )
    Dialog(
        visible = deleting,
        onDismissRequest = { deleting = false },
        title = stringResource(Res.string.speng_delete_title, title),
        message = stringResource(Res.string.speng_delete_message, size),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { deleting = false }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.speng_model_delete), variant = ButtonVariant.Danger, onClick = {
                scope.launch { kokoro.delete() }
                onUpdate { s -> s.withVoiceOutput3Phone { it.copy(kokoro = false) } }
                deleting = false
            })
        },
    )
}
