package dev.hermeskotlin.wear

import kotlin.test.Test
import kotlin.test.assertEquals

/** A frameless call (ChatGPT sign-in) refuses `session.input_audio.mute`: the watch pauses its input instead (#740). */
class FramelessWatchMuteTest {

    @Test
    fun aFramelessCallMutesWithPauseAndResume() {
        assertEquals("""{"event_id":"m1","type":"input_audio.pause"}""", muteEvent("m1", true, frameless = true))
        assertEquals("""{"event_id":"m2","type":"input_audio.resume"}""", muteEvent("m2", false, frameless = true))
        // The Live API keeps its own names.
        assertEquals("""{"event_id":"m3","type":"session.input_audio.mute"}""", muteEvent("m3", true))
    }
}
