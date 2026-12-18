package dev.hermeskotlin.core.wear

import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.wearlink.*
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Each reply read on one device, the phone or the watch (talkwatch4, upstream PR #660): the choice and the handover. */
class WatchReplyRouteTest {
    private class Outbox(var delivers: Boolean = true) : WatchOutbox {
        val messages = mutableListOf<Pair<String, JsonObject>>()
        val streams = mutableListOf<String>()
        override suspend fun send(node: String, path: String, data: ByteArray): Boolean {
            messages += path to WearJson.decode<JsonObject>(data)!!
            return delivers
        }
        override suspend fun stream(node: String, path: String, data: ByteArray): Boolean {
            streams += path
            return delivers
        }
        fun replyId(): String = messages.first { it.first == TalkWatch4Paths.PHONE_REPLY }.second["replyId"]!!.jsonPrimitive.content
        fun stops() = messages.count { it.first == TalkWatch4Paths.PHONE_REPLY_STOP }
    }

    private class Phone(val earphones: Boolean, val free: Boolean = true) : PhoneReplyOutput {
        override fun earphones() = earphones
        override fun free() = free
        override suspend fun play(earphonesOnly: Boolean, next: suspend (index: Int) -> SpokenAudio?) = true
    }

    private val clip = SpokenAudio(byteArrayOf(1, 2, 3), "audio/mpeg")

    @Test
    fun earphonesOnOneDeviceTakeTheReplyAndOtherwiseItStaysWhereItWasAsked() {
        assertEquals(VoiceDevice.Phone, ReplyOutput.choose(VoiceDevice.Watch, phoneEarphones = true, watchEarphones = false))
        assertEquals(VoiceDevice.Watch, ReplyOutput.choose(VoiceDevice.Phone, phoneEarphones = false, watchEarphones = true))
        assertEquals(VoiceDevice.Watch, ReplyOutput.choose(VoiceDevice.Watch, phoneEarphones = true, watchEarphones = true))
        assertEquals(VoiceDevice.Phone, ReplyOutput.choose(VoiceDevice.Phone, phoneEarphones = false, watchEarphones = false))
    }

    @Test
    fun aWatchAsksReplyMovesToThePhoneOnlyWithTheSwitchOnAndThePhonesVoiceFree() {
        val onlyPhone = Phone(earphones = true)
        // Off (the default): the watch reads it, as today.
        assertEquals(VoiceDevice.Watch to false, watchAskReader(false, watchEarphones = false, phone = onlyPhone))
        assertEquals(VoiceDevice.Phone to true, watchAskReader(true, watchEarphones = false, phone = onlyPhone))
        // An older watch doesn't say whether it has earphones: it keeps it.
        assertEquals(VoiceDevice.Watch to false, watchAskReader(true, watchEarphones = null, phone = onlyPhone))
        // A voice chat on the phone has its voice: the watch keeps it.
        assertEquals(VoiceDevice.Watch to false, watchAskReader(true, watchEarphones = false, phone = Phone(earphones = true, free = false)))
        // Earphones on the watch alone: the watch, through them only.
        assertEquals(VoiceDevice.Watch to true, watchAskReader(true, watchEarphones = true, phone = Phone(earphones = false)))
        assertEquals(VoiceDevice.Watch to false, watchAskReader(true, watchEarphones = true, phone = Phone(earphones = true)))
    }

    @Test
    fun theWatchGetsClipsOnlyOnceItTookTheReplyAndItsEndIsItsOwnToTell() = runTest {
        val outbox = Outbox()
        val replies = WatchPhoneReplies(outbox)
        replies.output("watch", WatchOutput(earphones = false, canPlay = true))
        val made = mutableListOf<Int>()
        val reading = async { replies.play("watch", "https://hermes.example", 2, earphonesOnly = false) { made += it; clip } }
        runCurrent()
        assertTrue(outbox.streams.isEmpty())
        assertTrue(made.isEmpty())
        val id = outbox.replyId()
        assertTrue(TalkWatch4Paths.isPhoneReply(id))
        replies.accepted(id)
        runCurrent()
        assertEquals(2, outbox.streams.size)
        assertTrue(outbox.streams.all { WearPaths.parseSpeech(it)?.askId == id })
        // Still the caller's until the watch says it finished: its Stop would still reach it there.
        assertTrue(reading.isActive)
        replies.stopped(id, finished = true)
        assertEquals(WatchDelivery.Started, reading.await())
        // The watch said so itself: no stop is sent back.
        assertEquals(0, outbox.stops())
    }

    @Test
    fun aRefusalOrNoAnswerSendsNothingAndTheWatchIsAskedAgainBeforeNextTime() = runTest {
        val outbox = Outbox()
        val replies = WatchPhoneReplies(outbox)
        replies.output("watch", WatchOutput(earphones = true, canPlay = true))
        val refused = async { replies.play("watch", "g", 1, earphonesOnly = true) { clip } }
        runCurrent()
        replies.stopped(outbox.replyId(), finished = false)
        assertEquals(WatchDelivery.NotStarted, refused.await())
        assertTrue(outbox.streams.isEmpty())
        assertNull(replies.watchOutput())

        replies.output("watch", WatchOutput(earphones = true, canPlay = true))
        val silent = async { replies.play("watch", "g", 1, earphonesOnly = false) { clip } }
        advanceTimeBy(WatchPhoneReplies.ACCEPT_MS + 1)
        assertEquals(WatchDelivery.NotStarted, silent.await())
        assertTrue(outbox.streams.isEmpty())
    }

    @Test
    fun cutShortOnThePhoneTheWatchIsToldToDropIt() = runTest {
        val outbox = Outbox()
        val replies = WatchPhoneReplies(outbox)
        replies.output("watch", WatchOutput(earphones = false, canPlay = true))
        val reading = async { replies.play("watch", "g", 1, earphonesOnly = false) { clip } }
        runCurrent()
        replies.accepted(outbox.replyId())
        runCurrent()
        // A new ask on the watch, its Stop, or Skip on the phone.
        replies.cancelCurrent()
        runCurrent()
        assertTrue(reading.isCancelled)
        assertEquals(1, outbox.stops())
    }

    @Test
    fun aStaleAckOrStopChangesNothing() = runTest {
        val outbox = Outbox()
        val replies = WatchPhoneReplies(outbox)
        replies.output("watch", WatchOutput(earphones = false, canPlay = true))
        val reading = async { replies.play("watch", "g", 1, earphonesOnly = false) { clip } }
        runCurrent()
        replies.accepted("phone-old")
        replies.stopped("phone-old", finished = false)
        runCurrent()
        assertTrue(outbox.streams.isEmpty())
        assertTrue(reading.isActive)
        replies.accepted(outbox.replyId())
        runCurrent()
        replies.stopped(outbox.replyId(), finished = true)
        assertEquals(WatchDelivery.Started, reading.await())
    }
}
