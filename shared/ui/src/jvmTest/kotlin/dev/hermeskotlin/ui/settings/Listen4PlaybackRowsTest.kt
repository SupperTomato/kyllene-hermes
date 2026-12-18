package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Listen4Settings
import dev.hermeskotlin.core.voice.listen4.Listen4Capture
import dev.hermeskotlin.core.voice.listen4.Listen4CaptureProblem
import dev.hermeskotlin.core.voice.listen4.Listen4CaptureState
import dev.hermeskotlin.core.voice.listen4.Listen4PlaybackCapture
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Listen4PlaybackRowsTest {
    private class Capture(now: Listen4Capture, private val supported: Boolean = true) : Listen4PlaybackCapture {
        override val capture = MutableStateFlow(now)
        var starts = 0
        var stops = 0
        var toChat = 0

        override fun supported() = supported

        override fun start() {
            starts++
        }

        override fun stop() {
            stops++
        }

        override fun clear() = Unit

        override fun toNewChat(): Boolean {
            toChat++
            return true
        }
    }

    private val on = AppSettings(listen4 = Listen4Settings(playbackCapture = true))

    @Composable
    private fun Page(settings: AppSettings, capture: Listen4PlaybackCapture?, onUpdate: ((AppSettings) -> AppSettings) -> Unit = {}) {
        LunaStack(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            LunaGroup("Other apps’ audio") { Listen4PlaybackRows(settings, onUpdate, capture, phone = true) }
        }
    }

    @Test
    fun itStartsOffAndStartAsksOnlyWhenPressed() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        val capture = Capture(Listen4Capture())
        setContent { HermesTheme(ColorScheme.Light) { Page(settings, capture) { settings = it(settings) } } }
        assertFalse(AppSettings().listen4.playbackCapture)
        onNodeWithText("Start").assertDoesNotExist()
        onNodeWithText("Transcribe other apps’ audio").assertIsOff().performClick()
        assertTrue(settings.listen4.playbackCapture)
        assertEquals(0, capture.starts)
        onNodeWithText("Start").performClick()
        assertEquals(1, capture.starts)
    }

    @Test
    fun aCaptureUnderWayCanBeStopped() = runComposeUiTest {
        val capture = Capture(Listen4Capture(Listen4CaptureState.Capturing(0L)))
        setContent { HermesTheme(ColorScheme.Light) { Page(on, capture) } }
        onNodeWithText("Start").assertDoesNotExist()
        onNodeWithText("Stop").performClick()
        assertEquals(1, capture.stops)
    }

    @Test
    fun aFinishedTranscriptGoesToANewChatOnlyOnATap() = runComposeUiTest {
        val capture = Capture(Listen4Capture(Listen4CaptureState.Done, transcript = TRANSCRIPT))
        setContent { HermesTheme(ColorScheme.Light) { Page(on, capture) } }
        assertEquals(0, capture.toChat)
        onNodeWithText("Put in a new chat").performClick()
        assertEquals(1, capture.toChat)
    }

    @Test
    fun withoutCaptureItSaysWhatsNeeded() = runComposeUiTest {
        setContent { HermesTheme(ColorScheme.Light) { Page(on, Capture(Listen4Capture(), supported = false)) } }
        onNodeWithText("Start").assertDoesNotExist()
    }

    @Test
    fun aLongTranscriptShowsItsEnd() {
        val long = (1..200).joinToString(" ") { "word$it" }
        val tail = listen4Tail(long, max = 100)
        assertTrue(tail.startsWith("…word"))
        assertTrue(tail.endsWith("word200"))
        assertEquals("short", listen4Tail("  short "))
    }

    @Test
    fun snapshots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "night" else "dawn"
            magpieSnapshot("listen4-playback-off-$mode", heightDp = 420, dark = dark) {
                Page(AppSettings(), Capture(Listen4Capture()))
            }
            magpieSnapshot("listen4-playback-idle-$mode", heightDp = 620, dark = dark) {
                Page(on, Capture(Listen4Capture()))
            }
            magpieSnapshot("listen4-playback-capturing-$mode", heightDp = 760, dark = dark) {
                Page(on, Capture(Listen4Capture(Listen4CaptureState.Capturing(0L, heardSound = true), transcript = TRANSCRIPT, pending = 1)))
            }
            magpieSnapshot("listen4-playback-done-$mode", heightDp = 760, dark = dark) {
                Page(on, Capture(Listen4Capture(Listen4CaptureState.Done, transcript = TRANSCRIPT)))
            }
            magpieSnapshot("listen4-playback-failed-$mode", heightDp = 620, dark = dark) {
                Page(on, Capture(Listen4Capture(Listen4CaptureState.Failed(Listen4CaptureProblem.NoModel))))
            }
            magpieSnapshot("listen4-playback-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                Page(on, Capture(Listen4Capture(Listen4CaptureState.Capturing(0L), transcript = TRANSCRIPT)))
            }
        }
    }

    private companion object {
        const val TRANSCRIPT = "Welcome back to the show. Today we look at how small keyword models listen for a wake phrase " +
            "on a phone, why they use so little power, and what it takes to make one hear you in a noisy kitchen."
    }
}
