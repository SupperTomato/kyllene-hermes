package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.WakeListening3Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WakeListening3PhrasesTest {
    @Test
    fun learnedRenderingsAreHeardBesideTheTypedPhrases() {
        val settings = AppSettings(wakePhrases = "Hermes", wakeListening3 = WakeListening3Settings(wakeLearned = listOf("Her mess", "hermes")))
        // The typed one first; a learned one the same as it once normalized isn't listened for twice.
        assertEquals(listOf("Hermes", "Her mess"), WakeListening3Phrases.all(settings))
        assertTrue(WakePhrases.heard("hey her mess what's up", WakeListening3Phrases.all(settings)))
    }

    @Test
    fun aRenderingTheTypedPhraseAlreadyMatchesAddsNothing() {
        val taught = WakeListening3Phrases.teach("Hermès", listOf("Hermes"), emptyList())
        assertIs<WakeTaught.Already>(taught)
    }

    @Test
    fun aNewRenderingIsKeptAsAPhrase() {
        val taught = assertIs<WakeTaught.Learned>(WakeListening3Phrases.teach("  Air mass ", listOf("Hermes"), emptyList()))
        assertEquals("Air mass", taught.heard)
        assertEquals(listOf("Air mass"), taught.learned)
        // Heard that way again later: already learnt.
        assertIs<WakeTaught.Already>(WakeListening3Phrases.teach("air mass", listOf("Hermes"), taught.learned))
    }

    @Test
    fun nothingHeardTeachesNothing() {
        assertEquals(WakeTaught.Nothing, WakeListening3Phrases.teach("  ", listOf("Hermes"), emptyList()))
        assertEquals(WakeTaught.Nothing, WakeListening3Phrases.teach("…", listOf("Hermes"), emptyList()))
    }

    @Test
    fun onlyTheLatestFewAreKept() {
        var learned = emptyList<String>()
        for (i in 1..(WakeListening3Phrases.MAX_LEARNED + 3)) {
            learned = assertIs<WakeTaught.Learned>(WakeListening3Phrases.teach("word$i", listOf("Hermes"), learned)).learned
        }
        assertEquals(WakeListening3Phrases.MAX_LEARNED, learned.size)
        assertEquals("word${WakeListening3Phrases.MAX_LEARNED + 3}", learned.last())
        assertEquals("word4", learned.first())
    }
}
