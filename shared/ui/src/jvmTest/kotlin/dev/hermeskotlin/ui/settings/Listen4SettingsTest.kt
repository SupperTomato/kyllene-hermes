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
import dev.hermeskotlin.core.settings.Listen4WakeEngineChoice
import dev.hermeskotlin.core.voice.handsfree.HandsFreeModelPack
import dev.hermeskotlin.core.voice.handsfree.HandsFreePackState
import dev.hermeskotlin.core.voice.listen4.Listen4Packs
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Listen4SettingsTest {
    internal class Pack(state: HandsFreePackState) : HandsFreeModelPack {
        override val spec = Listen4Packs.keywords
        override val state = MutableStateFlow(state)
        override val folder = "/fixture.example/keyword-spotter"
        var downloads = 0

        override fun metered() = false

        override fun freeBytes() = 8_000_000_000L

        override fun download() {
            downloads++
        }

        override fun cancel() = Unit

        override suspend fun delete() = Unit
    }

    private val wakeOn = AppSettings(wakePhrase = true)
    private val keyword = AppSettings(wakePhrase = true, listen4 = Listen4Settings(wakeEngine = Listen4WakeEngineChoice.KeywordModel, callCommands = true))

    @Composable
    private fun Page(settings: AppSettings, pack: HandsFreeModelPack, onUpdate: ((AppSettings) -> AppSettings) -> Unit = {}) {
        LunaStack(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            LunaGroup("Wake phrase") { Listen4WakeRows(settings, onUpdate, pack, phone = true) }
            LunaGroup("Hands-free") { Listen4CommandRow(settings, onUpdate, pack, phone = true) }
        }
    }

    @Test
    fun everythingStartsOffAndTheModelDownloadsOnlyWhenAgreedTo() = runComposeUiTest {
        var settings by mutableStateOf(wakeOn)
        val pack = Pack(HandsFreePackState.NotInstalled)
        setContent { HermesTheme(ColorScheme.Light) { Page(settings, pack) { settings = it(settings) } } }
        val off = AppSettings().listen4
        assertEquals(Listen4WakeEngineChoice.Recognizer, off.wakeEngine)
        assertFalse(off.callCommands)
        // Picking the keyword model asks before anything downloads.
        onNodeWithText("Keyword model").performClick()
        assertEquals(0, pack.downloads)
        assertEquals(Listen4WakeEngineChoice.Recognizer, settings.listen4.wakeEngine)
        onNodeWithText("Download").performClick()
        assertEquals(1, pack.downloads)
        assertEquals(Listen4WakeEngineChoice.KeywordModel, settings.listen4.wakeEngine)
    }

    @Test
    fun theCommandsAreOffAndTurnOnOnceTheModelIsThere() = runComposeUiTest {
        var settings by mutableStateOf(wakeOn)
        setContent { HermesTheme(ColorScheme.Light) { Page(settings, Pack(HandsFreePackState.Installed)) { settings = it(settings) } } }
        onNodeWithText("“Send now” and “hold on”").assertIsOff().performClick()
        assertTrue(settings.listen4.callCommands)
    }

    @Test
    fun withTheWakePhraseOffOrNoPackThereIsNoEngineChoice() = runComposeUiTest {
        setContent {
            HermesTheme(ColorScheme.Light) {
                LunaStack {
                    LunaGroup("Wake phrase") { Listen4WakeRows(AppSettings(), {}, Pack(HandsFreePackState.Installed), phone = true) }
                    LunaGroup("Desktop") { Listen4WakeRows(wakeOn, {}, Pack(HandsFreePackState.Installed), phone = false) }
                }
            }
        }
        onNodeWithText("Listen with").assertDoesNotExist()
    }

    @Test
    fun snapshots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "night" else "dawn"
            magpieSnapshot("listen4-wake-off-$mode", heightDp = 700, dark = dark) {
                Page(wakeOn, Pack(HandsFreePackState.NotInstalled))
            }
            magpieSnapshot("listen4-wake-keyword-$mode", heightDp = 900, dark = dark) {
                Page(keyword, Pack(HandsFreePackState.Installed))
            }
            magpieSnapshot("listen4-wake-downloading-$mode", heightDp = 900, dark = dark) {
                Page(keyword.copy(listen4 = keyword.listen4.copy(callCommands = true)), Pack(HandsFreePackState.Downloading(2_100_000, Listen4Packs.keywords.totalBytes)))
            }
            magpieSnapshot("listen4-wake-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                Page(keyword, Pack(HandsFreePackState.Installed))
            }
        }
    }
}
