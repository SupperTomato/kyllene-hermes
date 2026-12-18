package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Settings › Voice › Engines › Who voices replies: the phone-voice card (round 4, engines4), Night and Dawn. */
class Engines4SettingsSnapshotTest {
    @Test
    fun drawsThePhoneVoiceCard() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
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
