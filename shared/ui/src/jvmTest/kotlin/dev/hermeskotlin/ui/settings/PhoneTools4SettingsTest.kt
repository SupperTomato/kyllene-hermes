package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.StickyNote
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phonetools4.AgentBoard
import dev.hermeskotlin.core.phonetools4.AntiTheftState
import dev.hermeskotlin.core.phonetools4.PhoneTools4Settings
import dev.hermeskotlin.core.phonetools4.TheftEvent
import dev.hermeskotlin.core.phonetools4.TrailPoint
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.magpie.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Round 4, phonetools4: the Anti-theft page, the board's rows and the record's lines. */
@OptIn(ExperimentalTestApi::class)
class PhoneTools4SettingsTest {

    @Test
    fun antiTheftStartsOffAndCantBeArmedWithoutACode() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        val codes = mutableListOf<String>()
        setContent {
            HermesTheme(ColorScheme.Light) {
                AntiTheftSettingsView(settings, { settings = it(settings) }, AntiTheftState(), phone = null, files = emptyList(),
                    onSetCode = { codes += it; it.trim().length >= 6 }, onClearKept = {}, onBack = {})
            }
        }
        onNodeWithText("Arm anti-theft").performScrollTo().assertIsOff().assertIsNotEnabled()
        onNodeWithText("Set a theft code first.").assertExists()
        onNode(hasSetTextAction()).performScrollTo().performTextInput("abc")
        onNodeWithText("Save code").performScrollTo().performClick()
        assertEquals(listOf("abc"), codes)
        onNodeWithText("At least 6 characters.").assertExists()
        for (title in listOf("Theft photos", "Theft location", "Ambient audio", "Lock the phone", "Theft response")) {
            onNodeWithText(title).performScrollTo().assertIsOff()
        }
        onNodeWithText("Watch for a SIM change").performScrollTo().assertIsOff()
        assertTrue(settings.phoneTools4 == PhoneTools4Settings())
    }

    @Test
    fun aToolsSwitchIsItsPhoneToolSwitch() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings(phoneTools = true))
        setContent {
            HermesTheme(ColorScheme.Light) {
                AntiTheftSettingsView(settings, { settings = it(settings) }, CODE_SET, phone = null, files = emptyList(),
                    onSetCode = { true }, onClearKept = {}, onBack = {})
            }
        }
        onNodeWithText("Lock the phone").performScrollTo().performClick()
        assertEquals(listOf(PhoneTool.TheftLock.id), settings.phoneToolsOn)
        onNodeWithText("Arm anti-theft").performScrollTo().performClick()
        assertTrue(settings.phoneTools4.theftArmed)
        onNodeWithText("Watch for a SIM change").performScrollTo().performClick()
        assertTrue(settings.phoneTools4.theftSimWatch)
    }

    @Test
    fun keptThingsCanBeDeleted() = runComposeUiTest {
        var cleared = 0
        setContent {
            HermesTheme(ColorScheme.Light) {
                AntiTheftSettingsView(AppSettings(), {}, KEPT, phone = null, files = FILES, onSetCode = { true }, onClearKept = { cleared++ }, onBack = {})
            }
        }
        onNodeWithText("Photos: 2 · recordings: 1 · places in the trail: 2 · SIM changes: 1. They stay on this phone until you share or delete them.")
            .performScrollTo().assertExists()
        onNodeWithText("Photo, front camera").performScrollTo().assertExists()
        onNodeWithText("Delete everything kept").performScrollTo().performClick()
        assertEquals(0, cleared)
        onNodeWithText("Delete").performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun theRecordSaysWhoRefusedAndWhatWasAsked() = runComposeUiTest {
        setContent {
            HermesTheme(ColorScheme.Light) {
                Column {
                    PhoneTools4AskedLine(ASKED)
                    androidx.compose.foundation.text.BasicText(phoneTools4RefusedText(ASKED).orEmpty())
                }
            }
        }
        onNodeWithText("Asked: set hour=7 minute=30").assertExists()
        onNodeWithText("you said no").assertExists()
    }

    @Test
    fun snapshots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "night" else "dawn"
            magpieSnapshot("phonetools4-antitheft-off-$mode", heightDp = 2600, dark = dark) {
                AntiTheftSettingsView(AppSettings(), {}, AntiTheftState(), phone = null, files = emptyList(), onSetCode = { true }, onClearKept = {}, onBack = {})
            }
            magpieSnapshot("phonetools4-antitheft-armed-$mode", heightDp = 3000, dark = dark) {
                AntiTheftSettingsView(ARMED, {}, KEPT, phone = null, files = FILES, onSetCode = { true }, onClearKept = {}, onBack = {}, onOpenPhoneTools = {})
            }
            magpieSnapshot("phonetools4-antitheft-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                AntiTheftSettingsView(ARMED, {}, KEPT, phone = null, files = FILES, onSetCode = { true }, onClearKept = {}, onBack = {})
            }
            magpieSnapshot("phonetools4-rows-$mode", heightDp = 520, dark = dark) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    LunaGroup("Agent board") {
                        SwitchRow("Agent board", "The agent writes a few lines of plain text on a home-screen widget of its own.", true, {}, icon = Lucide.StickyNote)
                        BoardRowsView(AgentBoard("Today", listOf("Gym 7:00", "Call the plumber")), onClear = {})
                    }
                    LunaGroup("Activity") {
                        Column(Modifier.padding(14.dp)) {
                            com.composeunstyled.Text("Alarms and timers", style = com.composeunstyled.theme.Theme[typography][body], color = com.composeunstyled.theme.Theme[colors][text])
                            com.composeunstyled.Text("2 min ago · default · you said no", style = com.composeunstyled.theme.Theme[typography][bodySmall], color = com.composeunstyled.theme.Theme[colors][danger])
                            PhoneTools4AskedLine(ASKED)
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val CODE_SET = AntiTheftState(codeSalt = "00", codeHash = "ab".repeat(32))
        val ARMED = AppSettings(
            phoneTools = true,
            phoneToolsOn = listOf(PhoneTool.TheftPhotos.id, PhoneTool.TheftLocation.id, PhoneTool.TheftLock.id),
            phoneTools4 = PhoneTools4Settings(theftArmed = true, theftSimWatch = true),
        )
        val KEPT = CODE_SET.copy(
            trail = listOf(TrailPoint(1, 47.5, 19.0), TrailPoint(2, 47.6, 19.1)),
            events = listOf(TheftEvent(1, TheftEvent.Kind.SimChanged)),
        )
        val FILES = listOf(
            TheftFile("20261218-101500-000-front.jpg", "18/12/2026, 10:15", 412_000, photo = true),
            TheftFile("20261218-101500-500-back.jpg", "18/12/2026, 10:15", 655_000, photo = true),
            TheftFile("20261218-101600-000-audio.m4a", "18/12/2026, 10:16", 240_000, photo = false),
        )
        val ASKED = PhoneActivity("phone_alarm", 1, PhoneActivity.Outcome.Refused, asked = "set hour=7 minute=30", refusedBy = PhoneActivity.RefusedBy.User)
    }
}
