package dev.hermeskotlin.ui.browser4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.botscreen.BotScreenProblem
import dev.hermeskotlin.core.botscreen.BotScreenStage
import dev.hermeskotlin.core.botscreen.DisplayLease
import dev.hermeskotlin.core.botscreen.DisplayStatus
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.LocalDesktopLayout
import dev.hermeskotlin.ui.botscreen.BotScreenTarget
import dev.hermeskotlin.ui.botscreen.BotScreenUiState
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.settings.LunaStack
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Hermes's browser beside the chat, in Night and Dawn: docked on a desktop, the phone's sheet open and folded, the
 * table-top split, the cover screen's bar, and the Settings section. The live picture comes from the viewer page,
 * which a test can't run, so a made-up web page stands in for it; a plain stand-in chat fills the chat's place.
 */
class Browser4SnapshotTest {
    private val status = DisplayStatus(profile = "scribe", supported = true, installed = true, running = true, geometry = "1280x800", profileKey = "/srv/scribe")
    private val target = BotScreenTarget("scribe", "Scribe")
    private val watching = BotScreenUiState(target, status, DisplayLease(DisplayLease.AGENT), "wss://fixture.example/api/display/ws?display_ticket=x", BotScreenStage.Connected)
    private val inControl = watching.copy(lease = DisplayLease(DisplayLease.HUMAN, "h"), holding = true)
    private val stopped = BotScreenUiState(target, status.copy(running = false))
    private val failed = BotScreenUiState(target, status, stage = BotScreenStage.Failed, problem = BotScreenProblem(BotScreenProblem.Kind.ViewerFailed, "closed"))
    private val modes = listOf("night" to true, "dawn" to false)

    @Composable
    private fun Pane(state: BotScreenUiState, expanded: Boolean = true, actions: Browser4Actions = Browser4Actions(onPopOut = {}), browsing: Boolean = true, modifier: Modifier = Modifier) {
        Browser4PaneView(state, "Scribe", browsing = browsing, expanded = expanded, actions = actions, modifier = modifier, screen = { _, area -> SamplePage(area) })
    }

    @Test
    fun docksBesideTheChatOnADesktop() {
        for ((name, state) in listOf("watching" to watching, "control" to inControl, "stopped" to stopped)) for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("browser4-side-$name-$mode", widthDp = 1200, heightDp = 760, dark = dark) {
                // As on a desktop: the pane docked with its grip, its buttons a mouse's size and named on hover.
                CompositionLocalProvider(LocalDesktopLayout provides true) {
                    Row(Modifier.fillMaxSize()) {
                        SampleChat(Modifier.weight(1f).fillMaxHeight())
                        Browser4SideFrame(Modifier.width(528.dp).fillMaxHeight().background(Theme[colors][background])) { Pane(state) }
                    }
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun foldsToASheetOnAPhone() {
        val sheet = Browser4Actions(onToggleFold = {})
        for ((name, pair) in listOf("open" to (watching to true), "control" to (inControl to true), "folded" to (watching to false), "failed" to (failed to true))) for ((mode, dark) in modes) {
            val (state, expanded) = pair
            val file = magpieLunaSnapshot("browser4-sheet-$name-$mode", widthDp = 412, heightDp = 860, dark = dark) {
                val top = if (expanded) 387.dp else BROWSER4_BAR_HEIGHT
                // Drawn as the dock draws it: the chat first in its room, the sheet over the top after it.
                Box(Modifier.fillMaxSize()) {
                    SampleChat(Modifier.fillMaxSize().padding(top = top))
                    Box(Modifier.fillMaxWidth().height(top)) {
                        Browser4SheetBackdrop(860.dp - top, Modifier.matchParentSize())
                        Column(Modifier.fillMaxSize()) {
                            Pane(state, expanded = expanded, actions = sheet, modifier = Modifier.weight(1f))
                            if (expanded) Browser4SheetHandle()
                        }
                    }
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun splitsAtTheHingeInTableTop() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("browser4-tabletop-$mode", widthDp = 412, heightDp = 860, dark = dark) {
                Box(Modifier.fillMaxSize()) {
                    SampleChat(Modifier.fillMaxSize().padding(top = 430.dp))
                    Box(Modifier.fillMaxWidth().height(430.dp)) {
                        Browser4SheetBackdrop(430.dp, Modifier.matchParentSize())
                        Pane(watching, actions = Browser4Actions())
                    }
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun fitsTheCoverScreenAsABar() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("browser4-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                Box(Modifier.fillMaxSize()) {
                    SampleChat(Modifier.fillMaxSize().padding(top = BROWSER4_BAR_HEIGHT))
                    Box(Modifier.fillMaxWidth().height(BROWSER4_BAR_HEIGHT)) {
                        Browser4SheetBackdrop(350.dp - BROWSER4_BAR_HEIGHT, Modifier.matchParentSize())
                        Pane(watching, expanded = false, actions = Browser4Actions(onOpenFull = {}))
                    }
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun drawsThePoppedOutNoteAndSettings() {
        for ((mode, dark) in modes) {
            val popped = magpieLunaSnapshot("browser4-popped-$mode", widthDp = 528, heightDp = 420, dark = dark) {
                CompositionLocalProvider(LocalDesktopLayout provides true) { Browser4PoppedOutNote("Scribe", onDock = {}, onClose = {}) }
            }
            assertTrue(popped.length() > 1000, "nothing drawn to $popped")
            val settings = magpieLunaSnapshot("browser4-settings-$mode", widthDp = 360, heightDp = 420, dark = dark) {
                Box(Modifier.padding(12.dp)) { LunaStack { Browser4SettingsSection(AppSettings(), {}) } }
            }
            assertTrue(settings.length() > 1000, "nothing drawn to $settings")
        }
    }
}

/** A stand-in chat: a few bubbles and a composer on its own ground, painted as the chat screen paints it, so the pane is seen beside something. */
@Composable
private fun SampleChat(modifier: Modifier) {
    Column(modifier.background(Theme[colors][background]).halo().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Bubble("Find the cheapest flight to Lisbon in May.", mine = true)
        Bubble("Looking at the airline’s fares now.", mine = false)
        Box(Modifier.weight(1f))
        Box(
            Modifier.fillMaxWidth().height(52.dp).glass(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) { Text("Message Scribe", style = Theme[typography][body], color = Theme[colors][textTertiary]) }
    }
}

@Composable
private fun Bubble(words: String, mine: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            words,
            style = Theme[typography][body],
            color = Theme[colors][if (mine) accentText else text],
            modifier = Modifier
                .then(if (mine) Modifier.background(Theme[colors][accentSoft], RoundedCornerShape(18.dp)) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** A made-up fares page in a browser, as the viewer would show it: a tab strip, an address bar and a page of results. */
@Composable
private fun SamplePage(modifier: Modifier) {
    Column(modifier.background(Color(0xFFF4F5F7)).clipToBounds()) {
        Box(Modifier.fillMaxWidth().height(14.dp).background(Color(0xFFDDE1E7)))
        Box(Modifier.fillMaxWidth().padding(6.dp).height(14.dp).background(Color.White))
        Column(Modifier.weight(1f).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(120.dp).height(12.dp).background(Color(0xFF1F3A5F)))
            repeat(6) {
                Row(Modifier.fillMaxWidth().weight(1f).heightIn(max = 30.dp).background(Color.White), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(start = 8.dp).width(60.dp).height(8.dp).background(Color(0xFF8A94A6)))
                    Box(Modifier.weight(1f))
                    Box(Modifier.padding(end = 8.dp).width(36.dp).height(14.dp).background(Color(0xFF2E7D5B)))
                }
            }
        }
    }
}
