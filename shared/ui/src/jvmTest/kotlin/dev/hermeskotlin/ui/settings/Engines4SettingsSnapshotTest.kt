package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue
import androidx.compose.foundation.text.input.TextFieldState
import dev.hermeskotlin.core.settings.Engines4Settings
import dev.hermeskotlin.core.settings.LiveCallEngine

/** Settings › Voice › Live calls: the engine choice and the Qwen server rows (round 4, engines4), Night and Dawn. */
class Engines4SettingsSnapshotTest {
    @Test
    fun drawsTheEngineChoiceAndTheQwenServer() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val phone = magpieLunaSnapshot("engines4-settings-$mode", widthDp = 360, heightDp = 1120, dark = dark) {
                LunaStack {
                    LunaGroup("Live calls") {
                        Engines4LiveEngineRows(AppSettings()) {}
                    }
                    LunaGroup("Live calls, Qwen") {
                        Engines4LiveEngineRows(AppSettings(engines4 = Engines4Settings(LiveCallEngine.Qwen))) {}
                        Engines4QwenServerView(
                            address = TextFieldState("192.168.1.20:8787"),
                            key = TextFieldState("token-fixture"),
                            voice = TextFieldState(""),
                            result = Engines4CheckResult.Ok,
                            canCheck = true,
                            onCheck = {},
                        )
                    }
                }
            }
            assertTrue(phone.length() > 0)
            val cover = magpieLunaSnapshot("engines4-settings-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack {
                    LunaGroup("Qwen") {
                        Engines4QwenServerView(
                            address = TextFieldState("qwen host"),
                            key = TextFieldState(""),
                            voice = TextFieldState(""),
                            result = Engines4CheckResult.Failed("The Qwen server isn’t running at that address."),
                            canCheck = true,
                            onCheck = {},
                        )
                    }
                }
            }
            assertTrue(cover.length() > 0)
            val voice = magpieLunaSnapshot("engines4-phone-voice-$mode", widthDp = 360, heightDp = 360, dark = dark) {
                LunaStack {
                    LunaGroup("Who voices replies") {
                        Engines4PhoneVoiceView(ready = false)
                        Engines4PhoneVoiceView(ready = true)
                    }
                }
            }
            assertTrue(voice.length() > 0)
        }
    }
}
