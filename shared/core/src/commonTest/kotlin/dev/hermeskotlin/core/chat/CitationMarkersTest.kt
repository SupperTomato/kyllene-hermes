package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.voice.speakableText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class CitationMarkersTest {
    private val cite = "\uE200cite\uE202turn0search3\uE201"

    @Test
    fun markersGoAndTheWordsStaySpaced() {
        assertEquals("Up 4%.", withoutCitationMarkers("Up 4%$cite."))
        assertEquals("rose and fell", withoutCitationMarkers("rose $cite and fell"))
        assertEquals("one two", withoutCitationMarkers("one ${cite}two"))
        assertEquals("cut off", withoutCitationMarkers("cut off\uE200cite\uE202turn0"))
    }

    @Test
    fun textWithoutMarkersIsUntouched() {
        val text = "Nothing to see"
        assertSame(text, withoutCitationMarkers(text))
    }

    @Test
    fun aSpokenReplyHasNoMarkers() {
        assertEquals("Prices rose 4%.", speakableText("Prices rose 4%$cite."))
    }
}
