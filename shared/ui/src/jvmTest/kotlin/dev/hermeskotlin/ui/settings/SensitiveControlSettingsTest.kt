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
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SensitiveControlSettings
import dev.hermeskotlin.core.settings.SensitiveTalkKeyGestureKind
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SensitiveControlSettingsTest {

    @Test
    fun eachPowerStartsOffAndShowsItsChoicesOnlyOnceOn() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        setContent {
            HermesTheme(ColorScheme.Light) {
                SensitiveControlSettingsView(settings, { settings = it(settings) }, phone = null, onBack = {})
            }
        }
        onNodeWithText("Translate into").assertDoesNotExist()
        onNodeWithText("Offers Kyllene as a keyboard in Android’s keyboard list").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.sensitiveControl.keyboard)
        onNodeWithText("Translate into").assertExists()

        onNodeWithText("Press twice").assertDoesNotExist()
        onNodeWithText("A volume key talks to Hermes from any app").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.sensitiveControl.talkKey)
        onNodeWithText("Press twice").performScrollTo().performClick()
        assertEquals(SensitiveTalkKeyGestureKind.DoublePress, settings.sensitiveControl.talkKeyGesture)

        onNodeWithText("Shell and Python code blocks can run in Termux on this phone").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.sensitiveControl.termux)
        // The other powers stayed as they were.
        assertFalse(settings.sensitiveControl.keyboardTransformsAgreed)
    }

    @Test
    fun theFirstUseAgreementCanBeTakenBack() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings(sensitiveControl = SensitiveControlSettings(keyboard = true, keyboardTransformsAgreed = true)))
        setContent {
            HermesTheme(ColorScheme.Light) {
                SensitiveControlSettingsView(settings, { settings = it(settings) }, phone = null, onBack = {})
            }
        }
        onNodeWithText("Transforms send without asking").performScrollTo().performClick()
        assertFalse(settings.sensitiveControl.keyboardTransformsAgreed)
        onNodeWithText("Transforms send without asking").assertDoesNotExist()
    }

    @Test
    fun snapshot() {
        val on = AppSettings(sensitiveControl = SensitiveControlSettings(keyboard = true, talkKey = true, termux = true))
        magpieSnapshot("sensitive-control-settings", heightDp = 2000) {
            SensitiveControlSettingsView(on, {}, phone = null, onBack = {})
        }
    }
}
