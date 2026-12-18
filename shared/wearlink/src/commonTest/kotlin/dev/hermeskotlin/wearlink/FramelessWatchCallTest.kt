package dev.hermeskotlin.wearlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A GPT-Live call on a ChatGPT sign-in (frameless dialect) works from the watch too (upstream #740). */
class FramelessWatchCallTest {

    @Test
    fun theWatchForwardsBothDialectsEventsToThePhone() {
        for (type in listOf("input_transcript.added", "output_transcript.added", "delegation.created")) {
            assertTrue(type in CALL_EVENT_TYPES, type)
        }
        // The Live API's own events stay.
        assertTrue("session.delegation.created" in CALL_EVENT_TYPES)
    }

    @Test
    fun theCallsDialectGoesToTheWatchAndAnOlderPhonesUpdateReadsAsTheLiveApi() {
        val update = CallUpdate("c1", CallPhase.Live, seq = 1, answerSdp = "v=0", frameless = true)
        assertEquals(update, WearJson.decode<CallUpdate>(WearJson.encode(update)))
        val older = WearJson.decode<CallUpdate>("""{"callId":"c1","phase":"Live","seq":1,"answerSdp":"v=0"}""".encodeToByteArray())!!
        assertFalse(older.frameless)
    }
}
