package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.settings.Voice4Settings
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Settings › Voice's round-4 rows (voice4) in Luna's Night and Dawn: the voice chat's switches off and on, and the speech
 * engines' phantom filter and speech server, at phone width and on the 340×350 cover screen. All invented.
 */
class Voice4SettingsSnapshotTest {
    private val on = AppSettings(
        speechOutputSource = SpeechOutputSource.SpeechServer,
        voice4 = Voice4Settings(
            primeLockedOutput = true,
            spokenDigest = true,
            spokenProgressFromModel = true,
            adaptiveReplyVolume = true,
            speechServerModel = "kokoro",
            speechServerVoice = "af_heart",
        ),
    )

    @Test
    fun drawsTheVoiceChatRows() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val file = magpieLunaSnapshot("voice4-chat-settings-$mode", widthDp = 360, heightDp = 1500, dark = dark) {
                LunaStack {
                    LunaGroup("Voice chat, as it comes") { Voice4ChatRowsBody(AppSettings(), onUpdate = {}) }
                    LunaGroup("Voice chat, all on") { Voice4ChatRowsBody(on, onUpdate = {}) }
                }
            }
            assertTrue(file.length() > 0)
            val cover = magpieLunaSnapshot("voice4-chat-settings-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack { LunaGroup("Voice chat") { Voice4ChatRowsBody(on, onUpdate = {}) } }
            }
            assertTrue(cover.length() > 0)
        }
    }

    @Test
    fun drawsTheSpeechEngineRows() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val file = magpieLunaSnapshot("voice4-engine-settings-$mode", widthDp = 360, heightDp = 1100, dark = dark) {
                LunaStack {
                    LunaGroup("Speech engines") {
                        Voice4PhantomRow(AppSettings()) {}
                        SpeechServerRowsBody(on, {}, savedAddress = "http://speech.fixture.example:8880", keySaved = true) { _, _ -> }
                    }
                }
            }
            assertTrue(file.length() > 0)
            val cover = magpieLunaSnapshot("voice4-engine-settings-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack {
                    LunaGroup("Speech engines") {
                        SpeechServerRowsBody(on, {}, savedAddress = "http://speech.fixture.example:8880", keySaved = false) { _, _ -> }
                    }
                }
            }
            assertTrue(cover.length() > 0)
        }
    }
}
