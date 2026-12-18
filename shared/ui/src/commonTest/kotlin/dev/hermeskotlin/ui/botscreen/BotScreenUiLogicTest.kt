package dev.hermeskotlin.ui.botscreen

import dev.hermeskotlin.core.botscreen.BotScreenStage
import dev.hermeskotlin.core.botscreen.DisplayLease
import dev.hermeskotlin.core.botscreen.DisplayStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the pane shows for each state, the page's answers, the scripts sent to it, and the zoom steps. */
class BotScreenUiLogicTest {
    private val running = DisplayStatus(profile = "scribe", supported = true, installed = true, running = true, geometry = "1440x900")

    private fun stage(state: BotScreenUiState) = botScreenPaneStage(state)

    @Test
    fun eachStateHasItsPane() {
        assertEquals(BotScreenPaneStage.Unsupported, stage(BotScreenUiState(supported = false)))
        assertEquals(BotScreenPaneStage.Looking, stage(BotScreenUiState()))
        assertEquals(BotScreenPaneStage.HostUnsupported, stage(BotScreenUiState(status = DisplayStatus(supported = false))))
        // A sandboxed screen runs on a host the gateway doesn't call supported, and is still offered.
        assertEquals(BotScreenPaneStage.Stopped, stage(BotScreenUiState(status = DisplayStatus(supported = false, installed = true, placement = "terminal:docker"))))
        assertEquals(BotScreenPaneStage.NotInstalled, stage(BotScreenUiState(status = DisplayStatus(supported = true, installed = false))))
        assertEquals(BotScreenPaneStage.Blocked, stage(BotScreenUiState(status = DisplayStatus(supported = true, installed = true, blocker = "low memory"))))
        assertEquals(BotScreenPaneStage.Stopped, stage(BotScreenUiState(status = running.copy(running = false))))
        // Running but not opened: watching waits for a tap.
        assertEquals(BotScreenPaneStage.Ready, stage(BotScreenUiState(status = running)))
        assertEquals(BotScreenPaneStage.Opening, stage(BotScreenUiState(status = running, stage = BotScreenStage.Opening)))
        assertEquals(BotScreenPaneStage.Watching, stage(BotScreenUiState(status = running, stage = BotScreenStage.Connected)))
        assertEquals(BotScreenPaneStage.Failed, stage(BotScreenUiState(status = running, stage = BotScreenStage.Failed)))
        assertEquals(BotScreenPaneStage.Failed, stage(BotScreenUiState(stage = BotScreenStage.Failed)))
    }

    @Test
    fun thePageMaySayOnlyAFewThings() {
        assertEquals(BotScreenViewerEvent.Connected, botScreenEvent("luna-screen://bot?state=connected"))
        assertEquals(BotScreenViewerEvent.Closed, botScreenEvent("luna-screen://bot?state=closed"))
        assertEquals(BotScreenViewerEvent.Failed("refused"), botScreenEvent("luna-screen://bot?state=failed&reason=refused"))
        // A reason that isn't one of the page's codes is dropped, not shown.
        assertEquals(BotScreenViewerEvent.Failed(null), botScreenEvent("luna-screen://bot?state=failed&reason=%3Cb%3E"))
        assertEquals(BotScreenViewerEvent.Zoomed(2.5f), botScreenEvent("luna-screen://bot?state=zoom&zoom=2.50"))
        assertNull(botScreenEvent("luna-screen://bot?state=zoom&zoom=NaN"))
        assertNull(botScreenEvent("luna-screen://bot?state=other"))
        assertNull(botScreenEvent("https://example.com/?state=connected"))
    }

    @Test
    fun aReplacedViewersWordsAreDropped() {
        val event = BotScreenViewerEvent.Connected
        assertEquals(event, botScreenEventAbout("wss://a/x?display_ticket=1", "wss://a/x?display_ticket=1", event))
        assertNull(botScreenEventAbout("wss://a/x?display_ticket=1", "wss://a/x?display_ticket=2", event))
    }

    @Test
    fun scriptsCarryTextSafely() {
        val sent = mutableListOf<String>()
        val handle = BotScreenScriptHandle { sent += it }
        handle.viewOnly(true)
        handle.key(0xFF0D, false)
        handle.paste("a\"b\\c\n</script>")
        handle.setZoom(2f)
        assertEquals("window.lunaBotScreen && window.lunaBotScreen.setViewOnly(true)", sent[0])
        assertEquals("window.lunaBotScreen && window.lunaBotScreen.sendKey(65293, false)", sent[1])
        assertEquals("window.lunaBotScreen && window.lunaBotScreen.paste(\"a\\\"b\\\\c\\n\\u003c/script\\u003e\")", sent[2])
        assertTrue(sent[3].endsWith("setZoom(2.0)"))
    }

    @Test
    fun theFragmentCarriesTheStreamAndTheLease() {
        val fragment = botScreenFragment("wss://h/api/display/ws?display_ticket=T", viewOnly = true) { it.replace(":", "%3A").replace("/", "%2F").replace("?", "%3F").replace("=", "%3D") }
        assertEquals("#ws=wss%3A%2F%2Fh%2Fapi%2Fdisplay%2Fws%3Fdisplay_ticket%3DT&viewOnly=1", fragment)
    }

    @Test
    fun zoomStepsGoFromAllOfItToEightTimesCloser() {
        assertEquals(1.5f, botScreenZoomIn(1f))
        assertEquals(3f, botScreenZoomIn(2.2f))
        assertEquals(8f, botScreenZoomIn(8f))
        assertEquals(2f, botScreenZoomOut(2.2f))
        assertEquals(1f, botScreenZoomOut(1f))
        assertEquals(8f, botScreenZoom(20f))
        assertEquals(1f, botScreenZoom(0.2f))
    }

    @Test
    fun theFrameTakesTheScreensShape() {
        assertEquals(1.6f, botScreenAspect("1440x900"))
        assertEquals(0.5f, botScreenAspect(" 900X1800 "))
        assertNull(botScreenAspect(""))
        assertNull(botScreenAspect("0x900"))
        assertNull(botScreenAspect("wide"))
    }

    @Test
    fun theKeyBarShowsEveryKeyOnceAndTheCoverRowStopsOnWholeKeys() {
        val named = dev.hermeskotlin.core.botscreen.BotScreenKey.entries.filter { it.name in setOf("Escape", "Tab", "Left", "Up", "Down", "Right", "Backspace", "Enter") }
        val rows = BOT_SCREEN_KEY_ROWS.flatten()
        assertEquals(rows.size, rows.toSet().size)
        assertTrue(named.all { BotScreenBarKey.Named(it) in rows })
        assertTrue(dev.hermeskotlin.core.botscreen.BotScreenModifier.entries.all { BotScreenBarKey.Held(it) in rows })
        assertTrue(BotScreenBarKey.CtrlAltDel in rows)
        assertEquals(rows.toSet(), BOT_SCREEN_KEY_LINE.toSet())
        assertEquals(5, botScreenWholeKeys(androidx.compose.ui.unit.Dp(276f), androidx.compose.ui.unit.Dp(52f)))
        assertEquals(1, botScreenWholeKeys(androidx.compose.ui.unit.Dp(10f), androidx.compose.ui.unit.Dp(52f)))
    }

    @Test
    fun theLaunchProfileIsSentAsNone() {
        val target = BotScreenTarget(null, "Hermes")
        assertNull(target.profile)
        assertEquals(DisplayLease.AGENT, DisplayLease(DisplayLease.AGENT).holder)
    }
}
