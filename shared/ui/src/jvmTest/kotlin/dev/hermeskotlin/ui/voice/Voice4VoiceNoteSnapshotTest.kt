package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The voice screen's round-4 notes (voice4): "heard only noise" after Whisper's phantom was dropped, and the switch to
 * the phone's microphone, in Night and Dawn at phone width and on the 340×350 cover screen. All invented.
 */
class Voice4VoiceNoteSnapshotTest {
    private val noise = "Only noise was heard, so nothing was sent. Say it again."
    private val mic = "Your earphones’ microphone sent only silence, so Luna switched to the phone’s microphone."

    private fun screen(note: String, width: Int, height: Int, name: String, dark: Boolean) = magpieLunaSnapshot(name, widthDp = width, heightDp = height, dark = dark) {
        VoiceScreen(
            active = true,
            chatTitle = "Trip planning",
            state = VoiceChatState(VoicePhase.Listening, level = 0.08f, voice4Note = note),
            lastReply = "The morning train is the cheaper one.",
            captions = true,
            onToggleCaptions = {},
            onMinimize = {},
            onSkip = {},
            onMute = {},
            onEnd = {},
            onType = {},
            onInputMode = {},
            mobileControls = true,
        )
    }

    @Test
    fun drawsTheNotesOnTheVoiceScreen() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(screen(noise, 360, 800, "voice4-note-noise-$mode", dark).length() > 0)
            assertTrue(screen(mic, 360, 800, "voice4-note-mic-$mode", dark).length() > 0)
            assertTrue(screen(noise, 340, 350, "voice4-note-noise-cover-$mode", dark).length() > 0)
            assertTrue(screen(mic, 340, 350, "voice4-note-mic-cover-$mode", dark).length() > 0)
        }
    }
}
