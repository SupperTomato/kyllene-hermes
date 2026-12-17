package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.handsfree.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Voice Match and the recorder its enrollment uses; null where this build has none. */
private class WakeListening3VoiceMatchObjects(val matcher: VoiceMatcher?, val recorder: VoiceRecorder?)

@Composable
private fun rememberVoiceMatchObjects(): WakeListening3VoiceMatchObjects = remember {
    val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull()
    WakeListening3VoiceMatchObjects(
        matcher = runCatching { koin?.getOrNull<VoiceMatcher>() }.getOrNull(),
        recorder = runCatching { koin?.getOrNull<VoiceRecorder>() }.getOrNull(),
    )
}

/**
 * Voice Match: on or off (off by default), its speaker model, the voice print (taught, or deleted in one tap), where it
 * checks, how strict, and why the last voice was turned away. Starts with a divider.
 */
@Composable
internal fun WakeListening3VoiceMatchRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, pack: HandsFreeModelPack?) {
    val prefs = settings.wakeListening3
    val objects = rememberVoiceMatchObjects()
    val matcher = objects.matcher
    Divider()
    if (pack == null || matcher == null) {
        InfoRow(stringResource(Res.string.wl3_vm_title), stringResource(Res.string.wl3_vm_detail), alert = stringResource(Res.string.wl3_models_not_in_build_vm))
        return
    }
    val state by pack.state.collectAsState()
    var askDownload by remember { mutableStateOf(false) }
    SwitchRow(
        title = stringResource(Res.string.wl3_vm_title),
        detail = stringResource(Res.string.wl3_vm_detail),
        checked = prefs.voiceMatch,
        onCheckedChange = { on ->
            if (on && state != HandsFreePackState.Installed) askDownload = true
            else wakeListening3Update(onUpdate) { it.copy(voiceMatch = on) }
        },
    )
    val vmTitle = stringResource(Res.string.wl3_vm_title)
    WakeListening3DownloadDialog(pack, vmTitle.takeIf { askDownload }, onDismiss = { askDownload = false }) {
        pack.download()
        wakeListening3Update(onUpdate) { it.copy(voiceMatch = true) }
        askDownload = false
    }
    if (!prefs.voiceMatch) return
    Divider()
    WakeListening3PackRow(
        pack = pack,
        title = stringResource(Res.string.wl3_vm_model),
        about = stringResource(Res.string.wl3_vm_model_detail, formatBytes(pack.spec.totalBytes)),
        onDeleted = { wakeListening3Update(onUpdate) { it.copy(voiceMatch = false) } },
    )
    if (state != HandsFreePackState.Installed) return
    Divider()
    val enrolled by matcher.enrolled.collectAsState()
    var teaching by remember { mutableStateOf(false) }
    val printTitle = stringResource(Res.string.wl3_vm_print)
    val printState = stringResource(if (enrolled) Res.string.wl3_vm_print_set else Res.string.wl3_vm_print_none)
    if (settingShown(printTitle, printState)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(printTitle, style = Theme[typography][body], color = Theme[colors][text])
            Text(printState, style = Theme[typography][bodySmall], color = if (enrolled) Theme[colors][textSecondary] else Theme[colors][warning])
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    stringResource(if (enrolled) Res.string.wl3_vm_teach_again else Res.string.wl3_vm_teach),
                    onClick = { teaching = true },
                    size = ButtonSize.Small,
                    variant = ButtonVariant.Secondary,
                    enabled = objects.recorder != null,
                )
                // One tap: the print is a small file on this phone and nothing else.
                if (enrolled) Button(stringResource(Res.string.wl3_vm_delete), onClick = matcher::delete, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wl3_vm_wake),
        detail = stringResource(Res.string.wl3_vm_wake_detail),
        checked = prefs.voiceMatchWake,
        onCheckedChange = { on -> wakeListening3Update(onUpdate) { it.copy(voiceMatchWake = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wl3_vm_cutin),
        detail = stringResource(Res.string.wl3_vm_cutin_detail),
        checked = prefs.voiceMatchCutIn,
        onCheckedChange = { on -> wakeListening3Update(onUpdate) { it.copy(voiceMatchCutIn = on) } },
    )
    Divider()
    val strictness = listOf(
        VOICE_MATCH_THRESHOLDS[0] to stringResource(Res.string.wl3_vm_lenient),
        VOICE_MATCH_THRESHOLDS[1] to stringResource(Res.string.wl3_vm_normal),
        VOICE_MATCH_THRESHOLDS[2] to stringResource(Res.string.wl3_vm_strict),
    )
    val labels = strictness.toMap()
    val picked = VOICE_MATCH_THRESHOLDS.minByOrNull { kotlin.math.abs(it - prefs.voiceMatchThreshold) } ?: VOICE_MATCH_THRESHOLD_DEFAULT
    Field(stringResource(Res.string.wl3_vm_strictness), detail = stringResource(Res.string.wl3_vm_strictness_detail)) {
        SegmentedControl(
            options = VOICE_MATCH_THRESHOLDS,
            selected = picked,
            onSelect = { value -> wakeListening3Update(onUpdate) { it.copy(voiceMatchThreshold = value) } },
            optionLabel = { labels.getValue(it) },
        )
    }
    val last by matcher.lastDecision.collectAsState()
    last?.takeIf { !it.passes }?.let { decision ->
        Divider()
        InfoRow(
            stringResource(Res.string.wl3_vm_last),
            when (decision.verdict) {
                VoiceMatchVerdict.TooShort -> stringResource(Res.string.wl3_vm_last_short)
                else -> stringResource(Res.string.wl3_vm_last_other, decision.score?.let { ((it * 100).toInt() / 100.0).toString() } ?: "–")
            },
        )
    }
    val recorder = objects.recorder
    if (teaching && recorder != null) WakeListening3EnrollSheet(matcher, recorder) { teaching = false }
}

/** Where an enrollment stands. */
private enum class EnrollStep { Ready, Listening, Saving, Done, Failed }

/**
 * Teaching Voice Match the user's voice: [VoiceMatchMath.ENROLL_SAMPLES] sentences read aloud, each recorded here and
 * kept in memory only until the voice print is made from them.
 */
@Composable
private fun WakeListening3EnrollSheet(matcher: VoiceMatcher, recorder: VoiceRecorder, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val microphone = rememberMicrophonePermission()
    val sentences = listOf(
        stringResource(Res.string.wl3_vm_sentence_1),
        stringResource(Res.string.wl3_vm_sentence_2),
        stringResource(Res.string.wl3_vm_sentence_3),
    )
    val heard = remember { mutableStateListOf<FloatArray>() }
    var step by remember { mutableStateOf(EnrollStep.Ready) }
    var problem by remember { mutableStateOf<String?>(null) }
    val tooShort = stringResource(Res.string.wl3_vm_too_short)
    val micNeeded = stringResource(Res.string.wl3_vm_mic_needed)
    fun record() {
        problem = null
        step = EnrollStep.Listening
        scope.launch {
            try {
                val recording = recorder.record(VoiceActivity(silenceMs = 1_200, idleMs = 6_000, maxMs = 12_000))
                // WAV: the samples after its 44-byte header. Kept in memory only.
                val samples = voiceMatchSamples(recording.bytes.copyOfRange(minOf(44, recording.bytes.size), recording.bytes.size))
                if (voiceMatchSpeechMs(samples) < VoiceMatchMath.ENROLL_MIN_SPEECH_MS) {
                    problem = tooShort
                    step = EnrollStep.Ready
                    return@launch
                }
                heard += samples
                if (heard.size < VoiceMatchMath.ENROLL_SAMPLES) {
                    step = EnrollStep.Ready
                    return@launch
                }
                step = EnrollStep.Saving
                val made = withContext(Dispatchers.Default) { matcher.enroll(heard.toList()) }
                heard.clear()
                step = if (made) EnrollStep.Done else EnrollStep.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message
                step = EnrollStep.Ready
            }
        }
    }
    BottomSheet(visible = true, onDismiss = {
        recorder.finish()
        heard.clear()
        onDismiss()
    }) {
        Column(
            Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.wl3_vm_sheet_title), style = Theme[typography][title], color = Theme[colors][text])
            Text(stringResource(Res.string.wl3_vm_sheet_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            when (step) {
                EnrollStep.Ready, EnrollStep.Listening -> {
                    val index = heard.size.coerceAtMost(sentences.size - 1)
                    Text(stringResource(Res.string.wl3_vm_say, index + 1, sentences.size), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                    Text(sentences[index], style = Theme[typography][body], color = Theme[colors][text])
                    if (step == EnrollStep.Listening) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Spinner()
                            Text(stringResource(Res.string.wl3_vm_listening), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                        }
                    } else {
                        Button(
                            stringResource(Res.string.wl3_vm_record),
                            onClick = { microphone.withMicrophone(onDenied = { problem = micNeeded }) { record() } },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                EnrollStep.Saving -> Spinner()
                EnrollStep.Done -> {
                    Text(stringResource(Res.string.wl3_vm_done), style = Theme[typography][body], color = Theme[colors][text])
                    Button(stringResource(Res.string.app_done), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
                }
                EnrollStep.Failed -> {
                    Text(stringResource(Res.string.wl3_vm_failed), style = Theme[typography][body], color = Theme[colors][danger])
                    Button(stringResource(Res.string.wl3_vm_teach_again), onClick = { step = EnrollStep.Ready }, modifier = Modifier.fillMaxWidth())
                }
            }
            problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][warning]) }
        }
    }
}
