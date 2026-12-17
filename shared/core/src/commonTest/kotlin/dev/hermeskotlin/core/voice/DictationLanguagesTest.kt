package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DictationLanguagesTest {

    @Test
    fun aListedTagNamesItsLanguage() {
        assertEquals("English (US)", dictationLanguageFor("en-US")?.endonym)
        // As a recognizer or a hand-edited setting might write it.
        assertEquals("en-US", dictationLanguageFor(" en_us ")?.tag)
        assertEquals("yue-Hant-HK", dictationLanguageFor("yue-hant-hk")?.tag)
    }

    @Test
    fun noTagOrAnUnlistedOneListensForThePhonesLanguage() {
        assertNull(dictationLanguageFor(null))
        assertNull(dictationLanguageFor(""))
        assertNull(dictationLanguageFor("xx-YY"))
    }

    @Test
    fun eachLanguageIsListedOnceWithAName() {
        assertEquals(DictationLanguages.size, DictationLanguages.map { it.tag.lowercase() }.toSet().size)
        assertTrue(DictationLanguages.all { it.endonym.isNotBlank() && it.tag.matches(Regex("[a-z]{2,3}(-[A-Za-z]{4})?-[A-Z]{2}")) })
    }

    @Test
    fun settingsStoredBeforeTheLanguageReadAsThePhonesLanguage() {
        val json = Json { ignoreUnknownKeys = true }
        assertNull(json.decodeFromString(AppSettings.serializer(), "{}").dictationLanguage)
        val picked = AppSettings(dictationLanguage = "en-US")
        assertEquals("en-US", json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), picked)).dictationLanguage)
    }
}
