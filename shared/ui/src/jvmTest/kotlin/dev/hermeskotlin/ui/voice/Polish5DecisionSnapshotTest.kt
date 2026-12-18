package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.ui.magpie.*
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * polish5: the go-ahead card before a spoken request with effects, alone and on the voice screen it holds, in Night and
 * Dawn at phone width and on the 340×350 cover screen. All invented.
 */
class Polish5DecisionSnapshotTest {
    private val request = "Send the final agenda to the project team on Slack."

    @Test
    fun drawsTheGoAheadDecision() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(magpieLunaSnapshot("p5-decision-card-$mode", 360, 520, dark = dark) {
                Box(Modifier.padding(16.dp)) { Spoken4DecisionCard(Spoken4Decision(request), listening = true) }
            }.length() > 0)
            assertTrue(screen(360, 800, "p5-decision-screen-$mode", dark).length() > 0)
            assertTrue(screen(340, 350, "p5-decision-screen-cover-$mode", dark).length() > 0)
        }
    }

    private fun screen(width: Int, height: Int, name: String, dark: Boolean) = magpieLunaSnapshot(name, widthDp = width, heightDp = height, dark = dark) {
        VoiceScreen(
            active = true,
            chatTitle = "Trip planning",
            state = VoiceChatState(VoicePhase.Listening, level = 0.05f, spoken4Decision = Spoken4Decision(request)),
            lastReply = "The agenda is ready.",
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
}
