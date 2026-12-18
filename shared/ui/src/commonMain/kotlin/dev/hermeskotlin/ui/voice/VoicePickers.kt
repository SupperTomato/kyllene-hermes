package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Smartphone
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.voiceOutput3BotKey
import dev.hermeskotlin.core.voice.DeviceVoiceInfo
import dev.hermeskotlin.core.voice.DeviceVoiceList
import dev.hermeskotlin.core.voice.GatewayVoiceCatalog
import dev.hermeskotlin.core.voice.GatewayVoiceChoice
import dev.hermeskotlin.core.voice.GatewayVoiceSetup
import dev.hermeskotlin.core.voice.GatewayVoicesApi
import dev.hermeskotlin.core.voice.PhrasedDeviceSpeech
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.gatewayVoiceChoices
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** What the voice pickers need of the app; null in previews and screen tests, which then show nothing. */
internal class VoicePickerObjects(
    val voices: GatewayVoicesApi,
    val player: SpeechPlayer?,
    val connection: GatewayConnection?,
    val settings: SettingsStore?,
)

@Composable
internal fun rememberVoicePickerObjects(): VoicePickerObjects? = remember {
    runCatching {
        val koin = KoinPlatform.getKoinOrNull() ?: return@runCatching null
        val voices = VoiceOutput3Services.gatewayVoices() ?: return@runCatching null
        VoicePickerObjects(voices, koin.getOrNull<SpeechPlayer>(), koin.getOrNull<GatewayConnection>(), koin.getOrNull<SettingsStore>())
    }.getOrNull()
}

/** The gateway this app is connected to now, from the picker's objects. */
@Composable
internal fun connectedGateway(objects: VoicePickerObjects): GatewayUrl? {
    val connection = objects.connection ?: return null
    val state by connection.state.collectAsState()
    return (state as? ConnectionState.Connected)?.gateway
}

/**
 * The voice Hermes speaks with for [profile] (null: the launch profile) and a list to pick another: the provider's own
 * voices, or the ElevenLabs voices the gateway's key has, each with a sample to hear first ("Hi, I'm [botName]"). The
 * pick is written to the profile's config at once (`tts.<provider>.voice` or `voice_id`). A voice that can't speak one
 * of the phone's languages says so, and that the phone's voice reads those parts. Hidden without a connected gateway.
 */
@Composable
internal fun GatewayVoicePicker(profile: String?, botName: String?, divider: @Composable () -> Unit) {
    val objects = rememberVoicePickerObjects() ?: return
    val gateway = connectedGateway(objects) ?: return
    val phoneLanguages = remember(objects) { (objects.player as? PhrasedDeviceSpeech)?.spokenLanguages().orEmpty() }
    val prefs = objects.settings?.settings?.collectAsState()?.value
    val languageFallback = prefs?.voiceOutput3?.gatewayLanguageFallback == true && objects.player is PhrasedDeviceSpeech
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var setup by remember(gateway, profile) { mutableStateOf<GatewayVoiceSetup?>(null) }
    var choices by remember(gateway, profile) { mutableStateOf<List<GatewayVoiceChoice>>(emptyList()) }
    var problem by remember(gateway, profile) { mutableStateOf<String?>(null) }
    var note by remember(gateway, profile) { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(gateway, profile, reload) {
        when (val read = objects.voices.setup(gateway, profile)) {
            is ApiResult.Success -> {
                val now = read.value
                setup = now
                problem = null
                choices = when {
                    now == null -> emptyList()
                    now.provider.equals("elevenlabs", ignoreCase = true) -> {
                        val list = objects.voices.elevenLabsVoices(gateway, profile)
                        (list as? ApiResult.Success)?.value?.takeIf { it.available }?.voices.orEmpty()
                            .map { GatewayVoiceChoice(it.voiceId, it.label.ifBlank { it.name.ifBlank { it.voiceId } }) }
                    }
                    else -> GatewayVoiceCatalog.builtIn(now.provider)
                }.let { gatewayVoiceChoices(it, now?.voice.orEmpty()) }
            }
            else -> problem = read.errorMessage
        }
    }
    val current = setup ?: return
    current.voiceKey ?: return
    val title = stringResource(Res.string.vo3_gw_voice)
    val voiceLabel = choices.firstOrNull { it.id == current.voice }?.label ?: current.voice.ifBlank { stringResource(Res.string.vo3_gw_voice_default) }
    divider()
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        UnstyledIcon(Lucide.AudioLines, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            // With its Gateway tag in Settings.
            dev.hermeskotlin.ui.settings.LunaRowTitle(title, Theme[colors][text])
            Text("${current.provider} · $voiceLabel", style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        if (choices.isNotEmpty()) UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    // R3-5-2: a voice that can't speak the phone's languages says so.
    val unspoken = phoneLanguages.filter { !current.speaks(it) }
    if (unspoken.isNotEmpty()) {
        val names = unspoken.joinToString(", ") { voiceOutput3LanguageName(it) }
        Text(
            stringResource(if (languageFallback) Res.string.vo3_gw_voice_cant_fallback else Res.string.vo3_gw_voice_cant, names),
            style = Theme[typography][bodySmall],
            color = Theme[colors][warning],
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
    }
    problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) }
    note?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) }
    if (!open) return
    var hearing by remember { mutableStateOf<Job?>(null) }
    choices.forEach { choice ->
        PickerChoiceRow(
            label = choice.label,
            selected = choice.id == current.voice,
            onClick = {
                scope.launch {
                    when (val saved = objects.voices.choose(gateway, profile, current.provider, choice.id)) {
                        is ApiResult.Success -> reload++
                        else -> problem = saved.errorMessage
                    }
                }
            },
            hearLabel = stringResource(Res.string.vo3_voice_preview, choice.label),
            onHear = {
                hearing?.cancel()
                hearing = scope.launch {
                    val line = choice.language?.takeIf { it != "en" || botName == null }?.let(::voiceOutput3SampleText)
                        ?: getString(Res.string.vo3_gw_sample, botName ?: "Hermes")
                    when (val sample = objects.voices.sample(gateway, profile, line, current.provider, choice.id)) {
                        is ApiResult.Success -> {
                            note = if (sample.value.inVoice || choice.id == current.voice) null else getString(Res.string.vo3_gw_sample_current)
                            runCatching { objects.player?.play(sample.value.audio) }
                        }
                        else -> problem = sample.errorMessage
                    }
                }
            },
        )
    }
}

/**
 * The phone voice that reads [profile]'s replies on [gateway] (R3-23-6): Automatic (the voice for each language), or one
 * of the phone's installed voices, each with a sample. Kept on this phone ([voiceOutput3BotKey]). Hidden where there's
 * no phone voice (the desktop).
 */
@Composable
internal fun BotPhoneVoicePicker(profile: String?, divider: @Composable () -> Unit) {
    val objects = rememberVoicePickerObjects() ?: return
    val list = objects.player as? DeviceVoiceList ?: return
    val store = objects.settings ?: return
    val gateway = connectedGateway(objects) ?: return
    val settings by store.settings.collectAsState()
    val engine = settings?.deviceSpeechEngine?.takeIf { it.isNotBlank() }
    var voices by remember { mutableStateOf<List<DeviceVoiceInfo>>(emptyList()) }
    LaunchedEffect(engine) { voices = runCatching { list.voices(engine) }.getOrDefault(emptyList()) }
    val key = voiceOutput3BotKey(gateway.value, profile)
    val picked = settings?.voiceOutput3Phone?.botVoices?.get(key)
    var open by remember { mutableStateOf(false) }
    val auto = stringResource(Res.string.vo3_voice_auto)
    divider()
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        UnstyledIcon(Lucide.Smartphone, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.vo3_bot_phone_voice), style = Theme[typography][body], color = Theme[colors][text])
            Text(picked?.takeIf { p -> voices.any { it.name == p } } ?: auto, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    if (!open) return
    val scope = rememberCoroutineScope()
    var hearing by remember { mutableStateOf<Job?>(null) }
    fun pick(name: String?) = store.update { s ->
        s.copy(voiceOutput3Phone = s.voiceOutput3Phone.let { p -> p.copy(botVoices = if (name == null) p.botVoices - key else p.botVoices + (key to name)) })
    }
    PickerChoiceRow(auto, selected = picked == null, onClick = { pick(null) }, hearLabel = null, onHear = null)
    // The phone's own languages first, so a long list starts with the voices that matter.
    val own = (objects.player as? PhrasedDeviceSpeech)?.spokenLanguages().orEmpty()
    voices.sortedBy { v -> own.indexOf(v.language).let { if (it < 0) Int.MAX_VALUE else it } }.forEach { voice ->
        val label = "${voiceOutput3LanguageName(voice.language)} · ${voice.name}"
        PickerChoiceRow(
            label = label,
            selected = picked == voice.name,
            onClick = { pick(voice.name) },
            hearLabel = stringResource(Res.string.vo3_voice_preview, voice.name),
            onHear = {
                hearing?.cancel()
                hearing = scope.launch { runCatching { list.preview(voiceOutput3SampleText(voice.language), voice.name, engine) } }
            },
        )
    }
}

@Composable
private fun PickerChoiceRow(label: String, selected: Boolean, onClick: () -> Unit, hearLabel: String?, onHear: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onClick).padding(start = 46.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        if (selected) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(18.dp))
        if (onHear != null && hearLabel != null) IconButton(Lucide.Play, contentDescription = hearLabel, onClick = onHear) else Box(Modifier.size(40.dp))
    }
}
