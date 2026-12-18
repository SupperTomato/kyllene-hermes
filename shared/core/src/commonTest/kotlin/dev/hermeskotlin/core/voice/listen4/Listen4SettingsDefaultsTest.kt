package dev.hermeskotlin.core.voice.listen4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Listen4Settings
import dev.hermeskotlin.core.settings.Listen4WakeEngineChoice
import dev.hermeskotlin.wearlink.Listen4KeywordSensitivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Listen4SettingsDefaultsTest {
    @Test
    fun everythingIsOffByDefaultAndStoredSettingsWithoutItStillLoad() {
        val defaults = AppSettings().listen4
        assertEquals(Listen4WakeEngineChoice.Recognizer, defaults.wakeEngine)
        assertFalse(defaults.callCommands)
        assertFalse(defaults.playbackCapture)
        assertEquals(Listen4KeywordSensitivity.Normal, defaults.keywordSensitivity)
        assertEquals(Listen4Settings(), HermesJson.decodeFromString(AppSettings.serializer(), "{}").listen4)
        val changed = AppSettings(listen4 = Listen4Settings(Listen4WakeEngineChoice.KeywordModel, Listen4KeywordSensitivity.Strict, callCommands = true, playbackCapture = true))
        assertEquals(changed.listen4, HermesJson.decodeFromString(AppSettings.serializer(), HermesJson.encodeToString(AppSettings.serializer(), changed)).listen4)
    }

    @Test
    fun theKeywordPackIsPinnedFileByFile() {
        val spec = Listen4Packs.keywords
        assertEquals(5, spec.files.size)
        assertTrue(spec.files.all { it.sha256 && it.hash.length == 64 })
        assertEquals(6_283_571L, spec.totalBytes)
        assertTrue(spec.files.all { spec.url(it).contains("/resolve/${Listen4Packs.KEYWORDS_REVISION}/") })
    }
}
