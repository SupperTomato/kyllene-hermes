package dev.hermeskotlin.ui.botscreen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.botscreen.BotScreenProblem
import dev.hermeskotlin.core.botscreen.BotScreenStage
import dev.hermeskotlin.core.botscreen.DisplayLease
import dev.hermeskotlin.core.botscreen.DisplayStatus
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.settings.LunaStack
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A bot's screen in Night and Dawn at phone width (and the 340x350 dp cover size): watching, in control, stopped, not
 * installed and too old. The live picture comes from the viewer page, which a test can't run, so a made-up desktop with
 * a sign-in window stands in for it.
 */
class BotScreenSnapshotTest {
    private val status = DisplayStatus(profile = "scribe", supported = true, installed = true, running = true, geometry = "1440x900", profileKey = "/srv/scribe")
    private val target = BotScreenTarget("scribe", "Scribe")
    private val watching = BotScreenUiState(target, status, DisplayLease(DisplayLease.AGENT), "wss://fixture.example/api/display/ws?display_ticket=x", BotScreenStage.Connected, copy = BotScreenCopySupport.Available)
    private val inControl = watching.copy(lease = DisplayLease(DisplayLease.HUMAN, "h"), holding = true)

    private val scenes = mapOf(
        "watching" to watching,
        "control" to inControl,
        "stopped" to BotScreenUiState(target, status.copy(running = false)),
        "notinstalled" to BotScreenUiState(target, status.copy(installed = false, running = false, missing = listOf("Xvnc", "xfce4-session"), installCommand = "sudo apt-get install -y tigervnc-standalone-server xfce4")),
        "unsupported" to BotScreenUiState(target, supported = false),
        "failed" to BotScreenUiState(target, status, stage = BotScreenStage.Failed, problem = BotScreenProblem(BotScreenProblem.Kind.ViewerFailed, "closed")),
    )

    @Composable
    private fun Scene(state: BotScreenUiState, clipboard: Boolean = true) {
        BotScreenView(
            state = state,
            botName = "Scribe",
            onBack = {},
            onStart = {},
            onWatch = {},
            onTakeOver = {},
            onHandBack = {},
            clipboard = clipboard,
            screen = { _, area -> SampleDesktop(area) },
        )
    }

    @Test
    fun drawsTheBotsScreenInNightAndDawn() {
        for ((name, state) in scenes) for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = magpieLunaSnapshot("botscreen-$name-$mode", widthDp = 360, heightDp = 760, dark = dark) { Scene(state) }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun fitsTheCoverScreen() {
        for ((name, state) in listOf("watching" to watching, "control" to inControl)) for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = magpieLunaSnapshot("botscreen-cover-$name-$mode", widthDp = 340, heightDp = 350, dark = dark) { Scene(state, clipboard = false) }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun drawsTheSettingsSection() {
        for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = magpieLunaSnapshot("botscreen-settings-$mode", widthDp = 360, heightDp = 520, dark = dark) {
                Box(Modifier.padding(12.dp)) { LunaStack { BotScreenSettingsSection(AppSettings(), {}) } }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }
}

/**
 * A made-up remote desktop filling the whole stream, as the real viewer does: a panel along the top, a wallpaper, a
 * few desktop icons, and a browser window waiting at a sign-in, the way a bot waiting for a human looks.
 */
@Composable
private fun SampleDesktop(modifier: Modifier) {
    Column(modifier.background(Color(0xFF2B3A55)).clipToBounds()) {
        Box(Modifier.fillMaxWidth().height(10.dp).background(Color(0xFF5B6B86)))
        Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { Box(Modifier.width(18.dp).height(18.dp).background(Color(0xFF9FB4D6))) }
            }
            Column(
                Modifier.align(Alignment.Center).fillMaxWidth(0.62f).aspectRatio(1.5f).background(Color(0xFFF2F4F8)),
            ) {
                Box(Modifier.fillMaxWidth().height(12.dp).background(Color(0xFF3B6EA5)))
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth().height(14.dp).background(Color.White))
                    Box(Modifier.fillMaxWidth().height(14.dp).background(Color.White))
                    Box(Modifier.width(48.dp).height(16.dp).background(Color(0xFF3B6EA5)))
                }
            }
        }
    }
}
