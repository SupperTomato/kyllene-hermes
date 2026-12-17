package dev.hermeskotlin.wear

import androidx.lifecycle.Lifecycle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrbMotionTest {

    @Test
    fun talkMovesOnlyWhileTheMicrophoneOrTheReplySounds() {
        assertTrue(talkMedia(Listening(recording = true), replyPlaying = false).active)
        assertTrue(talkMedia(Listening(), replyPlaying = true).active)
        // At rest, waiting on the phone, or a failed recording: still.
        assertFalse(talkMedia(Listening(), replyPlaying = false).active)
        assertFalse(talkMedia(Listening(waiting = true), replyPlaying = false).active)
        assertFalse(talkMedia(Listening(error = NOTHING_HEARD), replyPlaying = false).active)
    }

    @Test
    fun aCallMovesOnlyWhenSomeoneIsHeard() {
        assertEquals(WatchMedia(), callMedia(null))
        assertEquals(WatchMedia(), callMedia(WatchCallState("c", CallStage.Starting, speaking = true, level = 1f)))
        assertEquals(WatchMedia(), callMedia(WatchCallState("c", CallStage.Connecting, level = 1f)))
        assertEquals(WatchMedia(), callMedia(WatchCallState("c", CallStage.Ended, speaking = true)))
        val live = WatchCallState("c", CallStage.Live)
        assertFalse(callMedia(live).active, "a silent call")
        assertTrue(callMedia(live.copy(speaking = true)).playing)
        assertTrue(callMedia(live.copy(level = CALL_VOICE_LEVEL)).capturing)
        assertFalse(callMedia(live.copy(level = CALL_VOICE_LEVEL / 2)).active, "room noise")
        assertFalse(callMedia(live.copy(level = 1f, muted = true)).active, "muted")
    }

    @Test
    fun onlyOnScreen() {
        val media = WatchMedia(capturing = true)
        assertTrue(orbMoves(media, shownIn(Lifecycle.State.RESUMED)))
        // Ambient (paused), covered or the screen off (stopped).
        assertFalse(orbMoves(media, shownIn(Lifecycle.State.STARTED)))
        assertFalse(orbMoves(media, shownIn(Lifecycle.State.CREATED)))
        assertFalse(orbMoves(WatchMedia(), shownIn(Lifecycle.State.RESUMED)))
    }

    @Test
    fun eitherSourceMovesIt() {
        assertEquals(WatchMedia(capturing = true, playing = true), WatchMedia(capturing = true) + WatchMedia(playing = true))
        assertEquals(WatchMedia(), WatchMedia() + WatchMedia())
    }
}
