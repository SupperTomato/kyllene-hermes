package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.messages4.ForwardMode
import dev.hermeskotlin.core.messages4.ForwardStats
import dev.hermeskotlin.core.messages4.Messages4Settings
import dev.hermeskotlin.core.messages4.WatchRule
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.magpie.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Messages4SettingsTest {

    @Test
    fun everythingStartsOffAndShowsItsChoicesOnlyOnceOn() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        setContent {
            HermesTheme(ColorScheme.Light) {
                Messages4SettingsView(settings, { settings = it(settings) }, phone = null, rules = emptyList(), stats = null, onRemoveRule = {}, onBack = {})
            }
        }
        assertEquals(0, messages4OnCount(settings.messages4))
        onNodeWithText("Apps to forward").assertDoesNotExist()
        onNodeWithText("Forward notifications to Hermes").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.messages4.forward)
        onNodeWithText("Apps to forward").performScrollTo().assertExists()

        onNodeWithText("Your trusted number").assertDoesNotExist()
        onNodeWithText("Text Hermes by SMS").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.messages4.relay)
        onNodeWithText("Your trusted number").performScrollTo().assertExists()

        onNodeWithText("Keep message text from Hermes").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.messages4.textPrivate)
        assertEquals(3, messages4OnCount(settings.messages4))
    }

    @Test
    fun aRuleCanBeRemovedFromThePage() = runComposeUiTest {
        val removed = mutableListOf<String>()
        setContent {
            HermesTheme(ColorScheme.Light) {
                Messages4SettingsView(AppSettings(), {}, phone = null, rules = listOf(RULE), stats = null, onRemoveRule = { removed += it }, onBack = {})
            }
        }
        onNodeWithText("battery below 15%").performScrollTo().assertExists()
        onNodeWithText("Remove").performScrollTo().performClick()
        assertEquals(listOf("w1"), removed)
    }

    @Test
    fun snapshots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "night" else "dawn"
            magpieSnapshot("messages4-settings-off-$mode", heightDp = 2600, dark = dark) {
                Messages4SettingsView(AppSettings(), {}, phone = null, rules = emptyList(), stats = null, onRemoveRule = {}, onBack = {})
            }
            magpieSnapshot("messages4-settings-on-$mode", heightDp = 3400, dark = dark) {
                Messages4SettingsView(ON, {}, phone = null, rules = listOf(RULE, SMS_RULE), stats = ForwardStats(sent = 12, waiting = 1, expired = 2), onRemoveRule = {}, onBack = {})
            }
        }
    }

    private companion object {
        val RULE = WatchRule("w1", WatchRule.Kind.BatteryBelow, percent = 15)
        val SMS_RULE = WatchRule("w2", WatchRule.Kind.Sms, from = "Courier", contains = "arrived", tellAgent = true, chatTitle = "Errands", fireCount = 2)
        val ON = AppSettings(
            phoneToolsOn = listOf("phone_watch"),
            messages4 = Messages4Settings(
                replies = true, replyApps = listOf("org.fixture.chat"), forward = true,
                forwardApps = mapOf("org.fixture.chat" to ForwardMode.Title.wire), relay = true, relayNumber = "+44 7700 900000",
                otpReveal = true, watchTellAgent = true,
            ),
        )
    }
}
