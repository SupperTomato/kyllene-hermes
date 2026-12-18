package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Volume2
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.voice.engines.SpeechEngineUsed
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission

/** Settings › Voice: Test speech recognition and Test read-aloud, each with what came of it under its row. */
@Composable
internal fun SpeechTestRows(tester: SpeechEngineTester, gateway: GatewayUrl, profile: String?) {
    val recognition by tester.recognition.collectAsState()
    val readAloud by tester.readAloud.collectAsState()
    val microphone = rememberMicrophonePermission()
    val sample = stringResource(Res.string.speng_test_sample)
    SpeechTestRow(
        title = stringResource(Res.string.speng_test_recognition),
        detail = stringResource(Res.string.speng_test_recognition_detail),
        icon = Lucide.Mic,
        state = recognition,
        busy = recognition is SpeechTestState.Listening || recognition == SpeechTestState.Working,
        // While it listens, the button ends the recording early.
        buttonLabel = stringResource(if (recognition is SpeechTestState.Listening) Res.string.speng_test_done else Res.string.speng_test_start),
        onClick = {
            if (recognition is SpeechTestState.Listening) tester.finishRecognition()
            else microphone.withMicrophone(onDenied = tester::microphoneDenied) { tester.testRecognition(gateway, profile) }
        },
    )
    Divider()
    SpeechTestRow(
        title = stringResource(Res.string.speng_test_read),
        detail = stringResource(Res.string.speng_test_read_detail),
        icon = Lucide.Volume2,
        state = readAloud,
        busy = readAloud == SpeechTestState.Working || readAloud == SpeechTestState.Speaking,
        buttonLabel = stringResource(Res.string.speng_test_start),
        onClick = { tester.testReadAloud(gateway, profile, sample) },
    )
}

@Composable
private fun SpeechTestRow(
    title: String,
    detail: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    state: SpeechTestState,
    busy: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    if (!settingShown(title, detail)) return
    val outcome = speechTestOutcome(state)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            if (outcome != null) {
                Text(outcome, style = Theme[typography][bodySmall], color = if (state is SpeechTestState.Failed) Theme[colors][warning] else Theme[colors][textSecondary])
            }
        }
        Button(
            buttonLabel,
            onClick = onClick,
            size = ButtonSize.Small,
            variant = ButtonVariant.Secondary,
            // Listening, the button is Done; otherwise a test under way can't be started again.
            enabled = !busy || state is SpeechTestState.Listening,
            loading = busy && state !is SpeechTestState.Listening,
        )
    }
}

/** What a test's state says under its row; null when there's nothing to say. */
@Composable
private fun speechTestOutcome(state: SpeechTestState): String? = when (state) {
    SpeechTestState.Idle -> null
    is SpeechTestState.Listening -> stringResource(Res.string.speng_test_listening)
    SpeechTestState.Working -> stringResource(Res.string.speng_test_working)
    SpeechTestState.Speaking -> stringResource(Res.string.speng_test_speaking)
    is SpeechTestState.Heard -> stringResource(Res.string.speng_test_heard, engineName(state.engine), state.text)
    is SpeechTestState.Played -> stringResource(Res.string.speng_test_played, engineName(state.engine))
    is SpeechTestState.PlayedOnDevice -> stringResource(Res.string.speng_test_played_device, failureText(state.why))
    is SpeechTestState.Failed -> failureText(state)
}

@Composable
private fun engineName(engine: SpeechEngineUsed): String = stringResource(
    when (engine) {
        SpeechEngineUsed.Hermes -> Res.string.speng_engine_hermes
        SpeechEngineUsed.Wyoming -> Res.string.speng_engine_wyoming
        SpeechEngineUsed.OnDevice -> Res.string.speng_engine_device
        SpeechEngineUsed.SpeechServer -> Res.string.port4_voice4_engine_server
    },
)

@Composable
private fun failureText(failed: SpeechTestState.Failed): String {
    val sentence = when (failed.problem) {
        SpeechTestProblem.MicrophoneDenied -> stringResource(Res.string.speng_error_mic_denied)
        SpeechTestProblem.Microphone -> stringResource(Res.string.speng_error_microphone)
        SpeechTestProblem.NothingHeard -> stringResource(Res.string.speng_error_nothing)
        SpeechTestProblem.SignIn -> stringResource(Res.string.speng_error_sign_in)
        SpeechTestProblem.Unreachable -> stringResource(Res.string.speng_error_unreachable)
        SpeechTestProblem.Setup -> stringResource(Res.string.speng_error_setup)
        SpeechTestProblem.RateLimited -> stringResource(Res.string.speng_error_rate)
        SpeechTestProblem.Gateway -> stringResource(Res.string.speng_error_gateway, failed.status)
        SpeechTestProblem.Player -> stringResource(Res.string.speng_error_player)
    }
    // What the gateway or the system said, after the app's own sentence: the provider's words name the real fault.
    return failed.detail?.takeIf { it.isNotBlank() }?.let { "$sentence ($it)" } ?: sentence
}
