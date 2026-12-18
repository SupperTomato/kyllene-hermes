package dev.hermeskotlin.core.voice

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WhisperPhantomsTest {
    @Test
    fun wholePhantomPhrasesAreDropped() {
        for (phantom in listOf(
            "Thank you for watching!",
            "  Thanks for watching.  ",
            "Please subscribe!",
            "Subtitles by the Amara.org community",
            "you",
            "You.",
            "Untertitel im Auftrag des ZDF für funk, 2017",
            "Sous-titres réalisés para la communauté d'Amara.org",
            "Gracias por ver el video.",
            "Obrigado por assistir!",
            "谢谢观看",
            "字幕由Amara.org社区提供",
            "[Music]",
            "(applause)",
            "[BLANK_AUDIO]",
            "*sigh*",
            "...",
            "♪ ♪",
        )) {
            assertTrue(WhisperPhantoms.isPhantom(phantom), "should drop: $phantom")
        }
    }

    @Test
    fun aSentenceThatOnlyContainsAPhantomIsKept() {
        for (real in listOf(
            "Thank you for watching the oven while I was out",
            "Can you check who said thanks for watching in the stream chat?",
            "Please subscribe me to the newsletter",
            "You were right about the deploy",
            "Set a timer [for] five minutes",
            "Hello (laughs) are you there?",
            "Is amara.org down?",
        )) {
            assertFalse(WhisperPhantoms.isPhantom(real), "should keep: $real")
        }
    }

    @Test
    fun wordsPeopleReallySayAloneAreKept() {
        for (real in listOf("Thank you.", "Bye!", "Okay.", "Yes", "No, no, no.", "Stop stop stop", "Hello?")) {
            assertFalse(WhisperPhantoms.isPhantom(real), "should keep: $real")
        }
    }

    @Test
    fun pureRepeatsAreDropped() {
        assertTrue(WhisperPhantoms.isPhantom("the the the the the"))
        assertTrue(WhisperPhantoms.isPhantom("I'm going to, I'm going to, I'm going to"))
        assertTrue(WhisperPhantoms.isPhantom("Thanks for watching. Thanks for watching."))
        assertTrue(WhisperPhantoms.isPhantom("哈哈哈哈哈哈哈哈"))
        // A real request with a repeat inside it stays.
        assertFalse(WhisperPhantoms.isPhantom("the the the the the meeting is at noon"))
        // Four of one word isn't yet a loop.
        assertFalse(WhisperPhantoms.isPhantom("go go go go"))
    }

    @Test
    fun blankIsNotAPhantom() {
        assertFalse(WhisperPhantoms.isPhantom(""))
        assertFalse(WhisperPhantoms.isPhantom("   "))
    }

    @Test
    fun theFilterBlanksOnlyWhenOnAndTellsWhenItDropped() {
        var dropped = 0
        assertEquals("", withoutWhisperPhantom("Thanks for watching!", enabled = true) { dropped++ })
        assertEquals(1, dropped)
        assertEquals("Thanks for watching!", withoutWhisperPhantom("Thanks for watching!", enabled = false) { dropped++ })
        assertEquals("Turn the lights off", withoutWhisperPhantom("Turn the lights off", enabled = true) { dropped++ })
        assertEquals(1, dropped)
    }

    @Test
    fun aLiveTranscriptionsFinalWordsAreFiltered() = runTest {
        var dropped = 0
        var on = true
        val inner = object : LiveTranscription {
            var final: String? = "Thank you for watching."
            override suspend fun send(pcm: ByteArray) = Unit
            override suspend fun finish(): String? = final
            override suspend fun close() = Unit
        }
        val filtered = PhantomFilteredTranscription(inner, { on }, { dropped++ })
        assertEquals("", filtered.finish())
        assertEquals(1, dropped)
        on = false
        assertEquals("Thank you for watching.", filtered.finish())
        inner.final = null
        assertNull(filtered.finish())
        assertEquals(1, dropped)
    }
}
