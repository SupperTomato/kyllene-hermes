package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.Volume1
import com.composables.icons.lucide.Volume2
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.apiserver.ApiServerProbe
import dev.hermeskotlin.core.apiserver.ApiServerVoice
import dev.hermeskotlin.core.apiserver.ApiServerVoiceSupport
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.ui.connect.LunaOnbTint
import dev.hermeskotlin.ui.connect.LunaOnboardingGroup
import dev.hermeskotlin.ui.connect.LunaOnboardingRow
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * endpoints4: gateway voice on the API-server page. Once the page's server answers, it is asked once whether it has
 * Hermes's voices (the hermes-audio-api plugin, server-patches/port4-endpoints4): About says so or what's missing; a
 * finished reply gets Read aloud (the engine picked in Settings › Voice, then the server's voice, then the phone's);
 * the message field gets a microphone when the server can write speech down.
 */

/** Whether the server has Hermes's voices, as About shows it; null while asking. */
@Composable
internal fun ApiServerVoiceAbout(support: ApiServerVoiceSupport?) {
    LunaOnboardingGroup(stringResource(Res.string.port4_endpoints4_voice_title)) {
        val (title, detail) = when (support) {
            null -> stringResource(Res.string.port4_endpoints4_api_checking) to null
            is ApiServerVoiceSupport.Routes -> stringResource(Res.string.port4_endpoints4_voice_ok) to
                listOfNotNull(support.tts, support.stt).distinct().joinToString(" · ").ifEmpty { null }
            ApiServerVoiceSupport.Missing -> stringResource(Res.string.port4_endpoints4_voice_missing) to
                stringResource(Res.string.port4_endpoints4_voice_missing_detail)
            is ApiServerVoiceSupport.Unknown -> stringResource(Res.string.port4_endpoints4_voice_unknown) to support.reason.ifBlank { null }
        }
        // Each state its own icon, so a missing plugin doesn't wear the available one's green.
        val (icon, tint) = when (support) {
            is ApiServerVoiceSupport.Routes -> Lucide.Volume2 to LunaOnbTint.voice
            ApiServerVoiceSupport.Missing, is ApiServerVoiceSupport.Unknown -> Lucide.CircleAlert to LunaOnbTint.key
            null -> Lucide.Volume1 to LunaOnbTint.plain
        }
        LunaOnboardingRow(icon, tint, title, detail = detail)
    }
}

/** Read aloud under a finished reply; Stop while it reads. */
@Composable
internal fun ApiServerReadAloudButton(playing: Boolean, onClick: () -> Unit) {
    IconButton(
        if (playing) Lucide.CircleStop else Lucide.Volume2,
        contentDescription = stringResource(if (playing) Res.string.port4_endpoints4_voice_stop else Res.string.port4_endpoints4_voice_read),
        onClick = onClick,
        tint = Theme[colors][if (playing) accentText else textSecondary],
        // The glyph level with the reply's text; the touch area reaches into the margin.
        modifier = Modifier.offset(x = (-12).dp),
    )
}

/** Speak a message; Stop listening while it listens. */
@Composable
internal fun ApiServerMicButton(listening: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        if (listening) Lucide.CircleStop else Lucide.Mic,
        contentDescription = stringResource(if (listening) Res.string.port4_endpoints4_voice_listening else Res.string.port4_endpoints4_voice_speak),
        onClick = onClick,
        enabled = enabled,
        tint = Theme[colors][if (listening) accentText else textSecondary],
    )
}

/** The page's voice: none without the app's Koin, or until the server has answered with its key taken. */
@Composable
internal fun apiServerVoiceSlotsFor(model: ApiServerPageModel): ApiServerVoiceSlots {
    val voice = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ApiServerVoice>() }.getOrNull() } ?: return ApiServerVoiceSlots.None
    val player = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SpeechPlayer>() }.getOrNull() }
    val recorder = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceRecorder>() }.getOrNull() }
    val probe by model.probe.collectAsState()
    val ok = (probe as? ApiServerLoad.Ready)?.value is ApiServerProbe.Ok
    var support by remember(model) { mutableStateOf<ApiServerVoiceSupport?>(null) }
    // Asked once the page's server answers; again only after Try again.
    LaunchedEffect(model, ok) {
        val access = model.access
        support = if (ok && access != null) voice.support(access) else null
    }
    val scope = rememberCoroutineScope()
    val mic = rememberMicrophonePermission()
    var reading by remember { mutableStateOf<String?>(null) }
    var readJob by remember { mutableStateOf<Job?>(null) }
    var listening by remember { mutableStateOf(false) }

    fun read(text: String) {
        readJob?.cancel()
        if (reading == text) {
            reading = null
            return
        }
        val access = model.access ?: return
        reading = text
        readJob = scope.launch {
            try {
                val audio = try {
                    voice.speak(access, support ?: ApiServerVoiceSupport.Missing, text)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                // The phone's own voice when nothing else could.
                if (audio != null) player?.play(audio) else (player as? DeviceSpeech)?.speakOnDevice(text)
            } finally {
                if (reading == text) reading = null
            }
        }
    }

    fun listen() {
        val rec = recorder ?: return
        if (listening) {
            rec.finish()
            return
        }
        val access = model.access ?: return
        val routes = support ?: return
        mic.withMicrophone(onDenied = {}) {
            listening = true
            scope.launch {
                try {
                    val recording = rec.record(VoiceActivity())
                    if (recording.heardSpeech) {
                        val words = runCatching { voice.transcribe(access, routes, recording.bytes, recording.mimeType) }.getOrNull()
                        if (!words.isNullOrBlank()) {
                            val before = model.composer.text.toString().trimEnd()
                            model.composer.setTextAndPlaceCursorAtEnd(if (before.isEmpty()) words else "$before $words")
                        }
                    }
                } finally {
                    listening = false
                }
            }
        }
    }

    val canListen = recorder != null && support is ApiServerVoiceSupport.Routes
    return object : ApiServerVoiceSlots {
        @Composable
        override fun replyActions(reply: String) {
            if (player != null) ApiServerReadAloudButton(playing = reading == reply) { read(reply) }
        }

        @Composable
        override fun composerAction() {
            if (canListen) ApiServerMicButton(listening, enabled = true) { listen() }
        }

        @Composable
        override fun about() = ApiServerVoiceAbout(support)
    }
}
