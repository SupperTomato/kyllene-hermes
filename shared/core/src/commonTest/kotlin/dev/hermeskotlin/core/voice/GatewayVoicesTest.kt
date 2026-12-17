package dev.hermeskotlin.core.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayVoicesTest {
    private fun config(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun theVoiceIsReadFromTheProvidersOwnKey() {
        val edge = gatewayVoiceSetup(config("""{"tts":{"provider":"edge","edge":{"voice":"en-US-AriaNeural"}}}"""))
        assertEquals(GatewayVoiceSetup("edge", "en-US-AriaNeural", ""), edge)
        val eleven = gatewayVoiceSetup(config("""{"tts":{"provider":"elevenlabs","elevenlabs":{"voice_id":"abc123","model_id":"eleven_multilingual_v2"}}}"""))
        assertEquals(GatewayVoiceSetup("elevenlabs", "abc123", "eleven_multilingual_v2"), eleven)
        assertNull(gatewayVoiceSetup(config("""{"tts":{}}""")))
        assertNull(gatewayVoiceSetup(config("""{}""")))
    }

    @Test
    fun aChoiceIsWrittenUnderTheProvidersKey() {
        assertEquals("""{"tts":{"openai":{"voice":"nova"}}}""", gatewayVoicePatch("openai", "nova").toString())
        assertEquals("""{"tts":{"elevenlabs":{"voice_id":"abc"}}}""", gatewayVoicePatch("elevenlabs", "abc").toString())
        assertNull(gatewayVoicePatch("neutts", "x"))
        assertNull(gatewayVoicePatch("", "x"))
    }

    @Test
    fun aVoiceTypedIntoConfigIsKeptFirst() {
        val listed = GatewayVoiceCatalog.builtIn("openai")
        assertEquals("custom-voice", gatewayVoiceChoices(listed, "custom-voice").first().id)
        assertEquals(listed, gatewayVoiceChoices(listed, "nova"))
        assertEquals(listed, gatewayVoiceChoices(listed, ""))
    }

    @Test
    fun aVoicesLanguagesComeFromItsNameOrModel() {
        assertEquals(setOf("en"), GatewayVoiceCatalog.languagesOf("edge", "en-US-AriaNeural"))
        assertEquals(setOf("zh"), GatewayVoiceCatalog.languagesOf("edge", "zh-CN-XiaoxiaoNeural"))
        assertNull(GatewayVoiceCatalog.languagesOf("edge", "en-US-AvaMultilingualNeural"))
        assertEquals(setOf("de"), GatewayVoiceCatalog.languagesOf("piper", "de_DE-thorsten-medium"))
        assertEquals(setOf("en"), GatewayVoiceCatalog.languagesOf("elevenlabs", "abc", "eleven_monolingual_v1"))
        assertNull(GatewayVoiceCatalog.languagesOf("elevenlabs", "abc", "eleven_multilingual_v2"))
        assertNull(GatewayVoiceCatalog.languagesOf("openai", "nova"))
        assertEquals(setOf("en"), GatewayVoiceCatalog.languagesOf("kittentts", "Jasper"))
    }

    @Test
    fun anEnglishVoiceCantSpeakChinese() {
        val setup = GatewayVoiceSetup("edge", "en-US-AriaNeural", "")
        assertTrue(setup.speaks("en"))
        assertFalse(setup.speaks("zh"))
        assertTrue(setup.speaks(null))
        assertTrue(GatewayVoiceSetup("openai", "nova", "").speaks("zh"))
    }

    @Test
    fun labelsAreReadable() {
        assertEquals("Aria (en-US)", GatewayVoiceCatalog.label("en-US-AriaNeural"))
        assertEquals("Marin", GatewayVoiceCatalog.label("marin"))
        assertEquals("voice_id", GatewayVoiceCatalog.voiceKey("xai"))
        assertEquals("voice", GatewayVoiceCatalog.voiceKey("Edge"))
    }

    @Test
    fun theElevenLabsListIsRead() {
        val list = Json { ignoreUnknownKeys = true }.decodeFromString(
            ElevenLabsVoices.serializer(),
            """{"available":true,"voices":[{"voice_id":"v1","name":"Adam","label":"Adam (premade)"}]}""",
        )
        assertTrue(list.available)
        assertEquals(ElevenLabsVoice("v1", "Adam", "Adam (premade)"), list.voices.single())
    }
}
