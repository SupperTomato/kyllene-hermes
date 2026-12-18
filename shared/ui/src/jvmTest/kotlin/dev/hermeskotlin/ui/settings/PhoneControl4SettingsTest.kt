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
import dev.hermeskotlin.core.phonecontrol4.ControlSession
import dev.hermeskotlin.core.phonecontrol4.ControlWay
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Settings
import dev.hermeskotlin.core.phonecontrol4.ShizukuState
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.magpie.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PhoneControl4SettingsTest {

    @Test
    fun everythingStartsOffAndShowsItsStateOnceOn() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        var asked = 0
        val phone = PhoneControl4PhoneState(serviceOn = false, shizuku = ShizukuState.NeedsPermission, requestShizuku = { asked++ })
        setContent {
            HermesTheme(ColorScheme.Light) {
                PhoneControl4SettingsView(settings, { settings = it(settings) }, phone = phone, session = null, now = 0L, onBack = {})
            }
        }
        assertFalse(settings.phoneControl4.anyWay)
        onNodeWithText("Open Accessibility settings").assertDoesNotExist()
        onNodeWithText("Luna’s control service").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.phoneControl4.accessibility)
        onNodeWithText("Open Accessibility settings").performScrollTo().assertExists()
        // The tool itself is still off under Phone tools: the page says so.
        onNodeWithText("Turn on Screen control under Phone tools too: until then Hermes can’t ask for a session.").assertExists()

        // Shizuku's own prompt shows only once the user turns it on.
        assertEquals(0, asked)
        onNodeWithText("Through Shizuku").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.phoneControl4.shizuku)
        assertEquals(1, asked)
        onNodeWithText("Allow Luna in Shizuku").performScrollTo().assertExists()

        onNodeWithText("Screenshots").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.phoneControl4.screenshots)
        onNodeWithText("30 min").performScrollTo().performClick()
        assertEquals(30, settings.phoneControl4.minutes)
    }

    @Test
    fun aRunningSessionShowsStop() = runComposeUiTest {
        var stopped = 0
        val phone = PhoneControl4PhoneState(serviceOn = true, shizuku = ShizukuState.Ready, stop = { stopped++ })
        setContent {
            HermesTheme(ColorScheme.Light) {
                PhoneControl4SettingsView(ON, {}, phone = phone, session = SESSION, now = 0L, onBack = {})
            }
        }
        onNodeWithText("Hermes is in control").assertExists()
        onNodeWithText("7 min left · 4 steps so far").assertExists()
        onNodeWithText("Stop").performClick()
        assertEquals(1, stopped)
    }

    @Test
    fun aBuildWithoutShizukuSaysSo() = runComposeUiTest {
        setContent {
            HermesTheme(ColorScheme.Light) {
                PhoneControl4SettingsView(AppSettings(), {}, phone = PhoneControl4PhoneState(false, ShizukuState.NotInBuild), session = null, now = 0L, onBack = {})
            }
        }
        onNodeWithText("Through Shizuku").assertDoesNotExist()
        onNodeWithText("This build of Luna has no Shizuku. Luna’s control service works without it.").performScrollTo().assertExists()
    }

    @Test
    fun snapshots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "night" else "dawn"
            magpieSnapshot("phonecontrol4-settings-off-$mode", heightDp = 1500, dark = dark) {
                PhoneControl4SettingsView(AppSettings(), {}, phone = null, session = null, now = 0L, onBack = {})
            }
            magpieSnapshot("phonecontrol4-settings-on-$mode", heightDp = 2050, dark = dark) {
                PhoneControl4SettingsView(ON, {}, phone = PhoneControl4PhoneState(serviceOn = true, shizuku = ShizukuState.NotRunning, apps = APPS), session = SESSION, now = 0L, onBack = {})
            }
            magpieSnapshot("phonecontrol4-settings-waiting-$mode", heightDp = 2050, dark = dark) {
                PhoneControl4SettingsView(ON, {}, phone = PhoneControl4PhoneState(serviceOn = false, shizuku = ShizukuState.NotRunning, apps = APPS), session = null, now = 0L, onBack = {})
            }
            magpieSnapshot("phonecontrol4-settings-$mode-cover", 340, 350, dark) {
                PhoneControl4SettingsView(ON, {}, phone = PhoneControl4PhoneState(serviceOn = true, shizuku = ShizukuState.Ready), session = SESSION, now = 0L, onBack = {})
            }
        }
    }

    private companion object {
        val ON = AppSettings(
            phoneToolsOn = listOf("phone_control"),
            phoneControl4 = PhoneControl4Settings(accessibility = true, shizuku = true, screenshots = true, blockedApps = listOf("org.fixture.chat")),
        )
        val APPS: suspend () -> List<Pair<String, String>> = { listOf("org.fixture.chat" to "Fixture Chat", "org.fixture.notes" to "Fixture Notes") }
        val SESSION = ControlSession(1, "chat", ControlWay.Accessibility, startedAt = -180_000, endsAt = 7 * 60_000L - 30_000, steps = 4)
    }
}
