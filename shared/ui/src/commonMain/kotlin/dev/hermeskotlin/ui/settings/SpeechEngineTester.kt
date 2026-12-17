package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.engines.SpeechEngineUsed
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Why a speech test failed, in words the user can act on. */
enum class SpeechTestProblem {
    /** The app may not use the microphone. */
    MicrophoneDenied,

    /** The microphone couldn't record. */
    Microphone,

    /** Nothing was said, or nothing that could be made out. */
    NothingHeard,

    /** The gateway turned the request down: the sign-in is gone. */
    SignIn,

    /** The gateway couldn't be reached. */
    Unreachable,

    /** The gateway's provider failed or isn't set up (a missing or refused key, say). */
    Setup,

    /** The provider is rate-limiting. */
    RateLimited,

    /** The gateway failed otherwise. */
    Gateway,

    /** The voice came back but couldn't be played. */
    Player,
}

/** Where a test in Settings › Voice stands. */
sealed interface SpeechTestState {
    data object Idle : SpeechTestState

    /** Recording; [level] is the input level, 0..1. */
    data class Listening(val level: Float) : SpeechTestState

    /** Being written down or voiced. */
    data object Working : SpeechTestState

    /** Playing the sample. */
    data object Speaking : SpeechTestState

    /** What was heard, and which engine wrote it down. */
    data class Heard(val text: String, val engine: SpeechEngineUsed) : SpeechTestState

    /** The sample played, voiced by [engine]. */
    data class Played(val engine: SpeechEngineUsed) : SpeechTestState

    /** The gateway couldn't voice it ([why]), so the phone's own voice said it, as a reply would be. */
    data class PlayedOnDevice(val why: Failed) : SpeechTestState

    /** It failed: [problem] says why, [detail] adds what the gateway or the system said. */
    data class Failed(val problem: SpeechTestProblem, val detail: String? = null, val status: Int = 0) : SpeechTestState
}

/** What went wrong with a gateway call, as a test reports it. */
internal fun speechTestFailure(result: ApiResult<*>): SpeechTestState.Failed = when (result) {
    is ApiResult.Success -> SpeechTestState.Failed(SpeechTestProblem.Gateway)
    ApiResult.InvalidCredentials, ApiResult.SessionExpired -> SpeechTestState.Failed(SpeechTestProblem.SignIn)
    ApiResult.RateLimited -> SpeechTestState.Failed(SpeechTestProblem.RateLimited)
    is ApiResult.Unavailable -> SpeechTestState.Failed(SpeechTestProblem.Unreachable, result.message)
    is ApiResult.Failed -> when (result.status) {
        401, 403 -> SpeechTestState.Failed(SpeechTestProblem.SignIn, result.message, result.status)
        429 -> SpeechTestState.Failed(SpeechTestProblem.RateLimited, result.message, result.status)
        // The gateway answers a provider's failure (no key, a refused key, a provider that's down) with 400 and the
        // provider's own sentence; 503 is a missing credential.
        400, 502, 503 -> SpeechTestState.Failed(SpeechTestProblem.Setup, result.message, result.status)
        else -> SpeechTestState.Failed(SpeechTestProblem.Gateway, result.message, result.status)
    }
}

/**
 * Settings › Voice's Test speech recognition and Test read-aloud: a few seconds recorded and written down the way a
 * message is (by the engine picked, the gateway otherwise), and a sample sentence voiced the way a reply is, with the
 * phone's own voice taking over where the gateway can't.
 */
internal class SpeechEngineTester(
    private val audio: AudioApi,
    private val recorder: VoiceRecorder?,
    private val player: SpeechPlayer?,
    private val engines: SpeechEngines?,
    private val scope: CoroutineScope,
) {
    private val _recognition = MutableStateFlow<SpeechTestState>(SpeechTestState.Idle)
    val recognition: StateFlow<SpeechTestState> = _recognition.asStateFlow()

    private val _readAloud = MutableStateFlow<SpeechTestState>(SpeechTestState.Idle)
    val readAloud: StateFlow<SpeechTestState> = _readAloud.asStateFlow()

    private var listening: Job? = null
    private var speaking: Job? = null

    /** The microphone was refused: the test can't start. */
    fun microphoneDenied() {
        _recognition.value = SpeechTestState.Failed(SpeechTestProblem.MicrophoneDenied)
    }

    fun testRecognition(gateway: GatewayUrl, profile: String?) {
        listening?.cancel()
        speaking?.cancel()
        // A server that failed a moment ago is tried again: the user may just have fixed it.
        engines?.retryNow()
        val recorder = recorder ?: run {
            _recognition.value = SpeechTestState.Failed(SpeechTestProblem.Microphone)
            return
        }
        _recognition.value = SpeechTestState.Listening(0f)
        listening = scope.launch {
            val recording = try {
                recorder.record(TEST_LISTEN, onLevel = { level -> if (_recognition.value is SpeechTestState.Listening) _recognition.value = SpeechTestState.Listening(level) })
            } catch (e: CancellationException) {
                _recognition.value = SpeechTestState.Idle
                throw e
            } catch (e: Exception) {
                _recognition.value = SpeechTestState.Failed(SpeechTestProblem.Microphone, e.message)
                return@launch
            }
            if (!recording.heardSpeech) {
                _recognition.value = SpeechTestState.Failed(SpeechTestProblem.NothingHeard)
                return@launch
            }
            _recognition.value = SpeechTestState.Working
            _recognition.value = when (val result = audio.transcribe(gateway, recording.bytes, recording.mimeType, profile)) {
                is ApiResult.Success ->
                    if (result.value.isBlank()) SpeechTestState.Failed(SpeechTestProblem.NothingHeard)
                    else SpeechTestState.Heard(result.value, engines?.lastInput ?: SpeechEngineUsed.Hermes)
                else -> speechTestFailure(result)
            }
        }
    }

    /** Ends the recording now and writes down what was said. */
    fun finishRecognition() {
        if (_recognition.value is SpeechTestState.Listening) recorder?.finish()
    }

    fun testReadAloud(gateway: GatewayUrl, profile: String?, sample: String) {
        speaking?.cancel()
        listening?.cancel()
        engines?.retryNow()
        _readAloud.value = SpeechTestState.Working
        speaking = scope.launch {
            try {
                _readAloud.value = when (val result = audio.speak(gateway, sample, profile)) {
                    is ApiResult.Success -> {
                        val engine = engines?.lastOutput ?: SpeechEngineUsed.Hermes
                        val player = player ?: run {
                            _readAloud.value = SpeechTestState.Failed(SpeechTestProblem.Player)
                            return@launch
                        }
                        _readAloud.value = SpeechTestState.Speaking
                        try {
                            player.play(result.value)
                            SpeechTestState.Played(engine)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            SpeechTestState.Failed(SpeechTestProblem.Player, e.message)
                        }
                    }
                    else -> {
                        val failed = speechTestFailure(result)
                        val device = player as? DeviceSpeech
                        if (device != null) _readAloud.value = SpeechTestState.Speaking
                        if (device != null && device.speakOnDevice(sample)) SpeechTestState.PlayedOnDevice(failed) else failed
                    }
                }
            } catch (e: CancellationException) {
                _readAloud.value = SpeechTestState.Idle
                throw e
            }
        }
    }

    /** Stops both tests: the page closed. */
    fun stop() {
        listening?.cancel()
        speaking?.cancel()
    }

    private companion object {
        /** A few seconds: quiet for a second after the words ends it, and six seconds is the most. */
        val TEST_LISTEN = VoiceActivity(silenceMs = 1_000, idleMs = 5_000, maxMs = 6_000)
    }
}
