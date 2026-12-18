package dev.hermeskotlin.wearlink

import kotlinx.serialization.Serializable

/*
 * Talk on the watch, round 4 (talkwatch4): which device reads a reply (upstream PR #660). Every message here is new: an
 * older phone or watch ignores the paths (each listener takes only the ones it knows), and every new field elsewhere has
 * a default, so two builds still work together.
 */

/** The new Data Layer paths, under [WearPaths.PREFIX] so both apps' listeners take them. */
object TalkWatch4Paths {
    /**
     * Watch → phone: what the watch can play a reply through now ([WatchOutput]), told when its link starts and when
     * that changes. An older watch never tells it; the phone then keeps replies where they were asked.
     */
    const val OUTPUT = "/luna/tw4/output"

    /**
     * Phone → watch: a reply the phone would read is offered to the watch ([PhoneReplyStart]); its clips follow on
     * [WearPaths.speechPath] under its id only after the watch takes it ([PHONE_REPLY_ACK]).
     */
    const val PHONE_REPLY = "/luna/tw4/phone-reply"

    /** Watch → phone: the watch took that phone reply ([PhoneReplyAck]); only then do its clips go. */
    const val PHONE_REPLY_ACK = "/luna/tw4/phone-reply/ack"

    /**
     * Either way: that phone reply is no longer read ([PhoneReplyStop]): stopped, refused or replaced, or (from the
     * watch, [PhoneReplyStop.finished]) played to its end.
     */
    const val PHONE_REPLY_STOP = "/luna/tw4/phone-reply/stop"

    /** A phone reply's id, which the phone makes; never an ask's (those are UUIDs). */
    const val PHONE_REPLY_ID_PREFIX = "phone-"

    fun isPhoneReply(id: String): Boolean = id.startsWith(PHONE_REPLY_ID_PREFIX)
}

/** What the watch could play a reply through now: [earphones] connected to it, and [canPlay] anything audible at all. */
@Serializable
data class WatchOutput(val earphones: Boolean, val canPlay: Boolean)

/**
 * The phone's reply [replyId], in [count] clips, is to be read on the watch. [gateway]: the gateway it came from; the
 * watch takes it only when it talks to that one. [earphonesOnly]: the watch was picked for its earphones, so it's read
 * only through them, never its speaker.
 */
@Serializable
data class PhoneReplyStart(val replyId: String, val count: Int, val gateway: String, val earphonesOnly: Boolean = false)

/** The watch took the phone reply [replyId] and waits for its clips. */
@Serializable
data class PhoneReplyAck(val replyId: String)

/** The phone reply [replyId] is no longer read; [finished]: the watch played it to its end. */
@Serializable
data class PhoneReplyStop(val replyId: String, val finished: Boolean = false)
