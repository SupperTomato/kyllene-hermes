package dev.hermeskotlin.desktop

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.notify3.Notify3Cue
import dev.hermeskotlin.core.notify3.Notify3CueLimiter
import dev.hermeskotlin.core.notify3.Notify3CuePlayer
import dev.hermeskotlin.core.notify3.Notify3Tone
import dev.hermeskotlin.core.notify3.notify3Cues
import dev.hermeskotlin.core.notify3.notify3ToneSamples
import dev.hermeskotlin.core.settings.SettingsStore
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * The reply-finished sound on the computer (Settings › Notifications › More notification settings): a short tone,
 * made in the app, when the open chat's reply ends while Kyllene's window has the focus. Out of focus the desktop's
 * own notification tells it. A computer has no buzzes.
 */
class Notify3DesktopCues(
    private val host: ChatHost,
    private val settings: SettingsStore,
    private val focused: StateFlow<Boolean>,
    private val player: Notify3CuePlayer = Notify3JvmCues,
) {
    private val limiter = Notify3CueLimiter()
    private var previous: ChatState? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            host.session.flatMapLatest { it?.state ?: flowOf(null) }.collect { state ->
                val before = previous
                previous = state
                state ?: return@collect
                val prefs = settings.settings.value ?: return@collect
                if (!prefs.replyFinishedSound || !focused.value) return@collect
                if (Notify3Cue.Finished in notify3Cues(before, state) && limiter.tone(state.storedSessionId.orEmpty(), System.currentTimeMillis())) {
                    player.tone(prefs.replyFinishedTone)
                }
            }
        }
    }
}

/** Plays the tones through Java Sound; silently does nothing where there's no audio device. */
object Notify3JvmCues : Notify3CuePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun tone(tone: Notify3Tone) {
        scope.launch {
            runCatching {
                val samples = notify3ToneSamples(tone, SAMPLE_RATE)
                val bytes = ByteArray(samples.size * 2)
                samples.forEachIndexed { i, s ->
                    bytes[2 * i] = (s.toInt() and 0xFF).toByte()
                    bytes[2 * i + 1] = (s.toInt() shr 8 and 0xFF).toByte()
                }
                val format = AudioFormat(SAMPLE_RATE.toFloat(), 16, 1, true, false)
                AudioSystem.getSourceDataLine(format).use { line ->
                    line.open(format)
                    line.start()
                    line.write(bytes, 0, bytes.size)
                    line.drain()
                }
            }
        }
    }

    override fun buzz(cue: Notify3Cue) = Unit

    private const val SAMPLE_RATE = 44_100
}
