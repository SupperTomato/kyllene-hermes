package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoicePause
import dev.hermeskotlin.core.voice.DictationClip
import dev.hermeskotlin.ui.chat.MicGestureButton
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import dev.hermeskotlin.ui.settings.Listening2PauseRow
import dev.hermeskotlin.ui.settings.Listening2Settings
import kotlin.test.Test
import kotlin.test.assertTrue

/** The kept dictations over the composer, the gesture mic and the new Settings rows, drawn for a look. */
class Listening2SnapshotsTest {

    private val clips = listOf(
        DictationClip("a", 0, 12_000, "audio/wav", "https://hermes.example.ts.net"),
        DictationClip("b", 0, 64_000, "audio/wav", "https://hermes.example.ts.net", attempts = 3, lastError = "Speech-to-text is restarting"),
        DictationClip("c", 0, 4_000, "audio/wav", "https://hermes.example.ts.net"),
        DictationClip("d", 0, 4_000, "audio/wav", "https://hermes.example.ts.net"),
    )

    @Test
    fun drawsTheNewListeningPieces() {
        for (dark in listOf(false, true)) {
            val file = magpieSnapshot("listen2-pieces-${if (dark) "dark" else "light"}", widthDp = 360, heightDp = 980, dark = dark) {
                Column {
                    DictationClipsView(clips, retrying = setOf("c"), noWords = emptySet(), onRetry = {}, onDelete = {})
                    Row {
                        MicGestureButton(DictationState(), enabled = true, onToggle = {}, onFinish = {}, onVoiceChat = {})
                        MicGestureButton(DictationState(recording = true, level = 0.6f), enabled = true, onToggle = {}, onFinish = {}, onVoiceChat = null)
                        MicGestureButton(DictationState(transcribing = true), enabled = true, onToggle = {}, onFinish = {}, onVoiceChat = null)
                    }
                    Listening2PauseRow(AppSettings(voicePause = VoicePause.Patient)) {}
                    Listening2Settings(AppSettings(listen2CleanUp = true, listen2KnownWords = "Grafana, Kubeflow")) {}
                }
            }
            assertTrue(file.length() > 0)
        }
    }
}
