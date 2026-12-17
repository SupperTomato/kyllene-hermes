package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoiceOutput3PhoneSettings
import dev.hermeskotlin.core.settings.VoiceOutput3Settings
import dev.hermeskotlin.core.settings.voiceOutput3BotKey
import dev.hermeskotlin.wearlink.SpokenLanguageMode
import dev.hermeskotlin.wearlink.SpokenPhrase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceSpeechPhrasesTest {
    private val voices = listOf(
        DeviceVoiceInfo("cmn-cn-x-ccc-local", "zh-CN"),
        DeviceVoiceInfo("en-us-x-iol-local", "en-US"),
        DeviceVoiceInfo("en-gb-x-rjs-local", "en-GB"),
    )

    @Test
    fun aPickedVoiceReadsItsLanguage() {
        val plan = DeviceSpeechPlan(emptyList(), languageVoices = mapOf("en" to "en-gb-x-rjs-local"))
        assertEquals(DevicePhraseVoice("en-gb-x-rjs-local", "en"), devicePhraseVoice("en", plan, voices) { true })
        // Not picked: the engine's own voice for the language.
        assertEquals(DevicePhraseVoice(null, "zh"), devicePhraseVoice("zh", plan, voices) { true })
    }

    @Test
    fun theBotsVoiceReadsOnlyTheLanguageItSpeaks() {
        val plan = DeviceSpeechPlan(emptyList(), botVoice = "en-us-x-iol-local", languageVoices = mapOf("zh" to "cmn-cn-x-ccc-local"))
        assertEquals("en-us-x-iol-local", devicePhraseVoice("en", plan, voices) { true }.voice)
        assertEquals("cmn-cn-x-ccc-local", devicePhraseVoice("zh", plan, voices) { true }.voice)
        // Language unknown: the bot's voice.
        assertEquals("en-us-x-iol-local", devicePhraseVoice(null, plan, voices) { true }.voice)
    }

    @Test
    fun aVoiceForAnotherLanguageIsNeverUsed() {
        // Picked for Chinese but it's an English voice (settings from another phone): the engine picks instead.
        val plan = DeviceSpeechPlan(emptyList(), languageVoices = mapOf("zh" to "en-us-x-iol-local"))
        assertEquals(DevicePhraseVoice(null, "zh"), devicePhraseVoice("zh", plan, voices) { true })
    }

    @Test
    fun aLanguageWithNoVoiceIsSaidToBeOnScreenOnceARun() {
        val plan = DeviceSpeechPlan(
            listOf(SpokenPhrase("Hi.", "en"), SpokenPhrase("Hej.", "sv"), SpokenPhrase("Tack.", "sv"), SpokenPhrase("Bye.", "en"), SpokenPhrase("Hej då.", "sv")),
            onScreen = "On screen.",
        )
        val said = deviceSpokenPhrases(plan) { devicePhraseVoice(it.language, plan, voices) { language -> language != "sv" } }
        assertEquals(listOf(0 to "Hi.", 1 to "On screen.", 3 to "Bye.", 4 to "On screen."), said.map { it.first to it.second })
        assertNull(said[1].third.language)
    }

    @Test
    fun thePlanFollowsSettings() {
        val settings = AppSettings(
            voiceOutput3 = VoiceOutput3Settings(languageMode = SpokenLanguageMode.Sentence),
            voiceOutput3Phone = VoiceOutput3PhoneSettings(
                languageVoices = mapOf("en" to "en-gb-x-rjs-local"),
                botVoices = mapOf(voiceOutput3BotKey("https://gw", "rin") to "en-us-x-iol-local"),
            ),
        )
        val plan = deviceSpeechPlan("你好。Hello there.", settings, "https://gw", "rin", listOf("zh"))
        assertEquals(listOf(SpokenPhrase("你好。", "zh"), SpokenPhrase("Hello there.", "en")), plan.phrases)
        assertEquals("en-us-x-iol-local", plan.botVoice)
        assertEquals(mapOf("en" to "en-gb-x-rjs-local"), plan.languageVoices)
        // Another bot has no voice of its own.
        assertNull(deviceSpeechPlan("Hi.", settings, "https://gw", null, listOf("zh")).botVoice)
    }

    @Test
    fun theDevicesDetectorAndLanguagesGoIntoThePlan() = runTest {
        val device = object : PhrasedDeviceSpeech {
            var spoken: DeviceSpeechPlan? = null
            override suspend fun speakPhrases(plan: DeviceSpeechPlan): Boolean = true.also { spoken = plan }
            override fun spokenLanguages() = listOf("zh")
            override suspend fun detectLanguages(texts: List<String>) = texts.map { if (it.startsWith("Hej")) "sv-SE" else null }
        }
        val plan = phrasedDeviceSpeechPlan(device, "Hej på dig. 你好。Plain words here.", AppSettings(), null, null)
        assertEquals(listOf("sv", "zh", "en"), plan.phrases.map { it.language })
        assertTrue(plan.text.contains("Plain words here."))
    }
}
