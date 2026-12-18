package dev.hermeskotlin.wear

import dev.hermeskotlin.wearlink.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which phone replies the watch takes (talkwatch4, upstream PR #660), and the new messages both ways. */
class WatchReplyHandoffTest {
    private val gateway = "https://hermes.example.ts.net"
    private val free = WatchFree(turnRunning = false, speaking = false, micInUse = false, onCall = false)
    private val start = PhoneReplyStart("phone-1", 2, gateway)

    @Test
    fun aFreeWatchWithReadAloudOnTheSameGatewayTakesIt() {
        assertTrue(takesPhoneReply(start, free, readAloud = true, canPlay = true, earphones = false, gateway = gateway))
    }

    @Test
    fun itsOwnTurnItsMicrophoneACallOrAnotherReadingRefuseIt() {
        for (busy in listOf(free.copy(turnRunning = true), free.copy(speaking = true), free.copy(micInUse = true), free.copy(onCall = true))) {
            assertFalse(takesPhoneReply(start, busy, readAloud = true, canPlay = true, earphones = true, gateway = gateway), busy.toString())
        }
    }

    @Test
    fun readAloudOffNothingToPlayThroughOrAnotherGatewayRefuseIt() {
        assertFalse(takesPhoneReply(start, free, readAloud = false, canPlay = true, earphones = true, gateway = gateway))
        assertFalse(takesPhoneReply(start, free, readAloud = true, canPlay = false, earphones = true, gateway = gateway))
        assertFalse(takesPhoneReply(start, free, readAloud = true, canPlay = true, earphones = true, gateway = "https://other.example"))
        assertFalse(takesPhoneReply(start, free, readAloud = true, canPlay = true, earphones = true, gateway = null))
        assertFalse(takesPhoneReply(start.copy(count = 0), free, readAloud = true, canPlay = true, earphones = true, gateway = gateway))
    }

    @Test
    fun pickedForItsEarphonesItIsReadOnlyWhileTheyAreThere() {
        val forEarphones = start.copy(earphonesOnly = true)
        assertFalse(takesPhoneReply(forEarphones, free, readAloud = true, canPlay = true, earphones = false, gateway = gateway))
        assertTrue(takesPhoneReply(forEarphones, free, readAloud = true, canPlay = true, earphones = true, gateway = gateway))
    }

    @Test
    fun theNewMessagesAreUnderTheListenersPrefixAndAPhoneReplysIdIsNeverAnAsks() {
        for (path in listOf(TalkWatch4Paths.OUTPUT, TalkWatch4Paths.PHONE_REPLY, TalkWatch4Paths.PHONE_REPLY_ACK, TalkWatch4Paths.PHONE_REPLY_STOP)) {
            assertTrue(path.startsWith(WearPaths.PREFIX), path)
        }
        assertTrue(TalkWatch4Paths.isPhoneReply("phone-1a2b"))
        assertFalse(TalkWatch4Paths.isPhoneReply("8c1e6c2e-0000-4000-8000-000000000000"))
        val clip = WearPaths.parseSpeech(WearPaths.speechPath("phone-1a2b", 0, 2, "audio/mpeg"))
        assertEquals("phone-1a2b", clip?.askId)
    }

    @Test
    fun olderAndNewerBuildsStillReadEachOther() {
        // An older watch's ask has no earphones field; an older phone's reply update no earphonesOnly.
        val ask = WearJson.decode<WatchAsk>("""{"id":"a","text":"hi"}""".encodeToByteArray())
        assertNull(ask?.earphones)
        val update = WearJson.decode<ReplyUpdate>("""{"askId":"a","phase":"Done"}""".encodeToByteArray())
        assertEquals(false, update?.earphonesOnly)
        // A newer side's unknown field is ignored.
        val start = WearJson.decode<PhoneReplyStart>("""{"replyId":"phone-1","count":1,"gateway":"g","later":true}""".encodeToByteArray())
        assertEquals("phone-1", start?.replyId)
        // A false earphonesOnly isn't written at all, so an older watch reads the update as before.
        assertFalse(WearJson.encode(ReplyUpdate("a", ReplyPhase.Done)).decodeToString().contains("earphonesOnly"))
    }
}
