package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.DeviceVoiceInfo
import dev.hermeskotlin.core.voice.DeviceVoiceList
import dev.hermeskotlin.core.voice.PhrasedDeviceSpeech
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.wearlink.SpokenLanguageMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import java.util.Locale

@Composable
internal actual fun ColumnScope.VoiceOutput3PlatformRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gateway: GatewayUrl?) {
    // Settings' screen tests and previews run without Koin: no phone voice, no rows that need one.
    val player = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SpeechPlayer>() }.getOrNull() }
    ReplyLanguageRows(settings, onUpdate, player)
    // Notifications read aloud kept private (NoticePrivacyRows.android.kt).
    NoticePrivacyRows(settings, onUpdate)
    // Kokoro's offline voices, where the app has them (KokoroSettingsRows.android.kt).
    remember { dev.hermeskotlin.core.voice.VoiceOutput3Services.kokoro() }?.let { KokoroRows(settings, onUpdate, it, player) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.vo3_cushion_title),
        detail = stringResource(Res.string.vo3_cushion_detail),
        checked = settings.voiceOutput3Phone.streamCushion,
        onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3Phone { it.copy(streamCushion = on) } } },
    )
    if (settings.voiceOutput3.languageMode != SpokenLanguageMode.Off) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.vo3_fallback_title),
            detail = stringResource(Res.string.vo3_fallback_detail),
            checked = settings.voiceOutput3.gatewayLanguageFallback,
            onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3 { it.copy(gatewayLanguageFallback = on) } } },
        )
    }
}

/** How a reply's language picks the phone's voice, and the voice for each language. */
@Composable
private fun ColumnScope.ReplyLanguageRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, player: SpeechPlayer?) {
    val title = stringResource(Res.string.vo3_lang_title)
    val detail = stringResource(Res.string.vo3_lang_detail)
    if (settingShown(title, detail)) {
        Divider()
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            val labels = mapOf(
                SpokenLanguageMode.Off to stringResource(Res.string.vo3_lang_off),
                SpokenLanguageMode.Reply to stringResource(Res.string.vo3_lang_reply),
                SpokenLanguageMode.Sentence to stringResource(Res.string.vo3_lang_sentence),
            )
            SegmentedControl(
                options = SpokenLanguageMode.entries,
                selected = settings.voiceOutput3.languageMode,
                onSelect = { mode -> onUpdate { s -> s.withVoiceOutput3 { it.copy(languageMode = mode) } } },
                optionLabel = { labels.getValue(it) },
            )
        }
    }
    val list = player as? DeviceVoiceList ?: return
    if (settings.voiceOutput3.languageMode == SpokenLanguageMode.Off) return
    LanguageVoiceRows(settings, onUpdate, list, (player as? PhrasedDeviceSpeech)?.spokenLanguages().orEmpty())
}

/** One row per language the phone uses (and English and Chinese), each with the voice that reads it. */
@Composable
private fun LanguageVoiceRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, list: DeviceVoiceList, phoneLanguages: List<String>) {
    val title = stringResource(Res.string.vo3_lang_voices)
    val detail = stringResource(Res.string.vo3_lang_voices_detail)
    if (!settingShown(title, detail)) return
    var open by remember { mutableStateOf(false) }
    Divider()
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(Lucide.Languages)
        Column(Modifier.weight(1f)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    if (!open) return
    val engine = settings.deviceSpeechEngine.takeIf { it.isNotBlank() }
    val voices by produceState(emptyList<DeviceVoiceInfo>(), engine) { value = runCatching { list.voices(engine) }.getOrDefault(emptyList()) }
    val chosen = settings.voiceOutput3Phone.languageVoices
    val languages = (phoneLanguages + "en" + "zh" + chosen.keys).distinct()
    languages.forEach { language ->
        LanguageVoicePicker(
            language = language,
            voices = voices.filter { it.language == language },
            picked = chosen[language],
            list = list,
            engine = engine,
            onPick = { name ->
                onUpdate { s -> s.withVoiceOutput3Phone { p -> p.copy(languageVoices = if (name == null) p.languageVoices - language else p.languageVoices + (language to name)) } }
            },
        )
    }
}

/** The voices for one language: Automatic, then each installed one with a button to hear it. */
@Composable
private fun LanguageVoicePicker(
    language: String,
    voices: List<DeviceVoiceInfo>,
    picked: String?,
    list: DeviceVoiceList,
    engine: String?,
    onPick: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val name = remember(language) { Locale.forLanguageTag(language).let { it.getDisplayLanguage(it).replaceFirstChar { c -> c.titlecase(it) } }.ifBlank { language } }
    val auto = stringResource(Res.string.vo3_voice_auto)
    val current = picked?.takeIf { p -> voices.any { it.name == p } } ?: auto
    Divider()
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = Theme[typography][body], color = Theme[colors][text])
            Text(
                if (voices.isEmpty()) stringResource(Res.string.vo3_voice_none) else current,
                style = Theme[typography][bodySmall],
                color = if (voices.isEmpty()) Theme[colors][warning] else Theme[colors][textTertiary],
            )
        }
        UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    if (!open || voices.isEmpty()) return
    val scope = rememberCoroutineScope()
    var hearing by remember { mutableStateOf<Job?>(null) }
    VoiceChoiceRow(auto, selected = picked == null || voices.none { it.name == picked }, onClick = { onPick(null) }, onHear = null)
    voices.forEach { voice ->
        val label = if (voice.network) stringResource(Res.string.vo3_voice_network, voice.name) else voice.name
        VoiceChoiceRow(label, selected = picked == voice.name, onClick = { onPick(voice.name) }) {
            hearing?.cancel()
            hearing = scope.launch { runCatching { list.preview(dev.hermeskotlin.ui.voice.voiceOutput3SampleText(language), voice.name, engine) } }
        }
    }
}

@Composable
internal fun VoiceChoiceRow(label: String, selected: Boolean, onClick: () -> Unit, onHear: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onClick).padding(start = 28.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
        if (selected) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(18.dp))
        if (onHear != null) IconButton(Lucide.Play, contentDescription = stringResource(Res.string.vo3_voice_preview, label), onClick = onHear)
    }
}
