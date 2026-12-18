package dev.hermeskotlin.core.wear

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** One utterance starts voice once across the phone and the watch (talkwatch4, upstream PR #661). */
class WakeClaimsTest {
    private var time = 1_000_000L
    private val claims = WakeClaims(now = { time })

    @Test
    fun theWatchHeardFirstSoThePhoneDoesNotStartTheSameWords() {
        assertTrue(claims.watchClaims(phoneVoiceOn = false))
        time += 1_200
        assertFalse(claims.phoneHeard())
        // A while later, another utterance: the phone starts.
        time += WakeClaims.WINDOW_MS
        assertTrue(claims.phoneHeard())
    }

    @Test
    fun thePhoneHeardFirstSoTheWatchIsRefused() {
        assertTrue(claims.phoneHeard())
        time += 800
        assertFalse(claims.watchClaims(phoneVoiceOn = false))
        time += WakeClaims.WINDOW_MS
        assertTrue(claims.watchClaims(phoneVoiceOn = false))
    }

    @Test
    fun aVoiceChatOnThePhoneRefusesTheWatchAndATwiceSentClaimStartsOnce() {
        assertFalse(claims.watchClaims(phoneVoiceOn = true))
        assertTrue(claims.watchClaims(phoneVoiceOn = false))
        assertFalse(claims.watchClaims(phoneVoiceOn = false))
    }
}
