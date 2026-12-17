package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Smartphone
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.core.voice.engines.ON_DEVICE_RECOGNIZER
import dev.hermeskotlin.core.voice.engines.OnDeviceLanguageStatus
import dev.hermeskotlin.core.voice.engines.SpeechRecognizerServices

/**
 * Settings › Voice, Android: which of the phone's speech recognizers (Google's, Samsung's, Android's on-device one)
 * dictation uses, whether it's asked to keep the audio on the phone, and the dictation language's offline pack.
 */
@Composable
internal fun SpeechRecognizerRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, recognizers: SpeechRecognizerServices) {
    val options = remember(recognizers) { runCatching { recognizers.options() }.getOrDefault(emptyList()) }
    if (options.isEmpty()) return
    val title = stringResource(Res.string.speng_recognizer_title)
    val defaultLabel = stringResource(Res.string.speng_recognizer_default)
    val onDeviceLabel = stringResource(Res.string.speng_recognizer_on_device)
    fun label(id: String) = when (id) {
        "" -> defaultLabel
        ON_DEVICE_RECOGNIZER -> onDeviceLabel
        else -> options.firstOrNull { it.id == id }?.label ?: defaultLabel
    }
    val picked = settings.speechRecognizerService.takeIf { id -> id.isEmpty() || options.any { it.id == id } }.orEmpty()
    if (settingShown(title, label(picked))) {
        var open by remember { mutableStateOf(false) }
        DropdownMenu(
            expanded = open,
            onExpandedChange = { open = it },
            maxHeight = 420.dp,
            items = {
                MenuChoice(defaultLabel, Lucide.Smartphone, selected = picked.isEmpty(), onClick = { onUpdate { it.copy(speechRecognizerService = "") } })
                for (option in options) {
                    MenuChoice(label(option.id), Lucide.Mic, selected = option.id == picked, onClick = { onUpdate { it.copy(speechRecognizerService = option.id) } })
                }
            },
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 14.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTile(Lucide.Mic)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(title, style = Theme[typography][body], color = Theme[colors][text])
                    Text(label(picked), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    Text(stringResource(Res.string.speng_recognizer_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                }
                UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.speng_offline_title),
        detail = stringResource(Res.string.speng_offline_detail),
        checked = settings.speechRecognizerOffline,
        onCheckedChange = { on -> onUpdate { it.copy(speechRecognizerOffline = on) } },
    )
    Divider()
    SpeechLanguagePackRow(settings, recognizers)
}

@Composable
private fun SpeechLanguagePackRow(settings: AppSettings, recognizers: SpeechRecognizerServices) {
    val language = dictationLanguageFor(settings.dictationLanguage)
    val name = language?.endonym ?: stringResource(Res.string.settings_language_system)
    var status by remember { mutableStateOf<OnDeviceLanguageStatus?>(null) }
    var asked by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf(0) }
    LaunchedEffect(language?.tag, check) {
        status = runCatching { recognizers.languageStatus(language?.tag) }.getOrDefault(OnDeviceLanguageStatus.Unknown)
    }
    val title = stringResource(Res.string.speng_pack_title)
    val detail = when (status) {
        null -> stringResource(Res.string.common_checking)
        OnDeviceLanguageStatus.Installed -> stringResource(Res.string.speng_pack_installed, name)
        OnDeviceLanguageStatus.Downloadable -> stringResource(Res.string.speng_pack_downloadable, name)
        OnDeviceLanguageStatus.Downloading -> stringResource(Res.string.speng_pack_downloading, name)
        OnDeviceLanguageStatus.Unsupported -> stringResource(Res.string.speng_pack_unsupported, name)
        OnDeviceLanguageStatus.Unknown -> stringResource(Res.string.speng_pack_unknown)
    }
    InfoRow(title, detail, alert = if (asked) stringResource(Res.string.speng_pack_asked) else null)
    if (status == OnDeviceLanguageStatus.Downloadable || status == OnDeviceLanguageStatus.Downloading) {
        Divider()
        ActionRow(stringResource(Res.string.speng_pack_download), Lucide.Languages) {
            asked = recognizers.downloadLanguage(language?.tag)
            check++
        }
    }
}
