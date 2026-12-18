package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.settings.VoiceOutput3PhoneSettings
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Replies voiced by Kokoro on the phone (Who voices replies › This phone); what it can't read is left to the phone's own voice. */
class Engines4PhoneVoiceTest {
    /** Kokoro that "speaks" two samples per phrase, and remembers what it was asked. */
    private class FakeKokoro(
        installed: Boolean = true,
        private val unsupported: OnDeviceSpeechUnsupported? = null,
        private val fails: Boolean = false,
    ) : KokoroVoice {
        override val state: StateFlow<KokoroState> = MutableStateFlow(if (installed) KokoroState.Installed else KokoroState.NotInstalled)
        val asked = ArrayList<Triple<String, String, Int>>()

        override fun unsupported() = unsupported
        override fun metered() = false
        override fun freeBytes() = 0L
        override fun download() = Unit
        override fun cancel() = Unit
        override suspend fun delete() = Unit

        override suspend fun speak(phrases: List<Pair<String, String>>, player: SpeechPlayer, speed: Float, speakerFor: (String) -> Int): Boolean {
            if (fails) return false
            val pcm = Channel<ByteArray>(Channel.UNLIMITED)
            for ((text, language) in phrases) {
                asked += Triple(text, language, speakerFor(language))
                pcm.send(byteArrayOf(1, 0, 2, 0))
            }
            pcm.close()
            player.playPcm(24_000, 1, pcm)
            return true
        }
    }

    private val onPhone = AppSettings(
        speechOutputSource = SpeechOutputSource.OnPhone,
        voiceOutput3Phone = VoiceOutput3PhoneSettings(kokoroEnglishVoice = 1, kokoroChineseVoice = 4),
    )

    @Test
    fun aReplyIsSplitIntoTheLanguagesKokoroReads() {
        assertEquals(listOf("Hello there." to "en"), engines4KokoroPhrases("Hello there."))
        assertEquals(
            listOf("The word is" to "en", "你好。" to "zh", "Bye." to "en"),
            engines4KokoroPhrases("The word is 你好。 Bye."),
        )
        // Accents are still Latin; another script isn't Kokoro's.
        assertEquals(listOf("Café crème" to "en"), engines4KokoroPhrases("Café crème"))
        assertNull(engines4KokoroPhrases("Привет"))
        assertEquals(emptyList(), engines4KokoroPhrases(" … "))
    }

    @Test
    fun thePhoneSpeaksAReplyAsWavInEachLanguagesVoice() = runTest {
        val kokoro = FakeKokoro()
        val audio = engines4PhoneSpeak(onPhone, "**Two** meetings. 明天见。", kokoro = { kokoro })
        assertNotNull(audio)
        assertEquals("audio/wav", audio.mimeType)
        assertEquals(44 + 8, audio.bytes.size)
        assertEquals(listOf(Triple("Two meetings.", "en", 1), Triple("明天见。", "zh", 4)), kokoro.asked)
    }

    @Test
    fun kokoroLeavesWhatItCantReadToThePhonesOwnVoice() = runTest {
        // Not picked; not downloaded; not runnable here; another language; Kokoro failing; no Kokoro at all.
        assertNull(engines4PhoneSpeak(AppSettings(), "Hello.", kokoro = { FakeKokoro() }))
        assertNull(engines4PhoneSpeak(onPhone, "Hello.", kokoro = { FakeKokoro(installed = false) }))
        assertNull(engines4PhoneSpeak(onPhone, "Hello.", kokoro = { FakeKokoro(unsupported = OnDeviceSpeechUnsupported.NotArm64) }))
        assertNull(engines4PhoneSpeak(onPhone, "Здравствуйте.", kokoro = { FakeKokoro() }))
        assertNull(engines4PhoneSpeak(onPhone, "Hello.", kokoro = { FakeKokoro(fails = true) }))
        assertNull(engines4PhoneSpeak(onPhone, "Hello.", kokoro = { null }))
        assertNull(engines4PhoneStream(AppSettings(), kokoro = { FakeKokoro() }))
    }

    @Test
    fun aStreamedReplyIsSpokenSentenceBySentence() = runTest {
        val kokoro = FakeKokoro()
        val stream = assertNotNull(engines4PhoneStream(onPhone, kokoro = { kokoro }))
        stream.append("It's sunny. And")
        stream.append(" warm.")
        stream.finish()
        val events = stream.events.toList()
        assertEquals(SpeechStreamEvent.Start(24_000, 1), events.first())
        assertEquals(2, events.count { it is SpeechStreamEvent.Audio })
        assertIs<SpeechStreamEvent.End>(events.last())
        assertEquals(listOf("It's sunny.", "And warm."), kokoro.asked.map { it.first })
    }

    @Test
    fun aStreamInAnotherLanguageFallsBack() = runTest {
        val stream = assertNotNull(engines4PhoneStream(onPhone, kokoro = { FakeKokoro() }))
        stream.append("Привет. ")
        stream.finish()
        assertEquals(listOf<SpeechStreamEvent>(SpeechStreamEvent.Fallback), stream.events.toList())
        val failing = assertNotNull(engines4PhoneStream(onPhone, kokoro = { FakeKokoro(fails = true) }))
        failing.append("Hello. ")
        failing.finish()
        assertTrue(SpeechStreamEvent.Fallback in failing.events.toList())
    }
}
