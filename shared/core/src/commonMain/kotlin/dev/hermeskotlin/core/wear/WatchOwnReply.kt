package dev.hermeskotlin.core.wear

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TalkReceipt
import dev.hermeskotlin.core.settings.AppSettings

/*
 * The watch reads only a recorded request's own final reply (upstream PR #644, talkwatch4). It follows the phone's
 * Settings › Voice › Talk reads only its own reply (talkOwnReplyOnly, off by default) rather than a switch of its own:
 * with it on, a request recorded on the watch goes out with a one-use receipt (TalkReceipt), and once its own turn has
 * ended only that turn's final is shown as done and read aloud on the watch, once: never another device's reply that
 * left the shared chat idle first, nor a replay, nor what came after a dropped connection. Off, the watch reads the last
 * reply after its prompt, as before. Typed asks and the watch's own recognizer keep the old path, as upstream does.
 */
internal object WatchOwnReply {
    /** Whether a watch ask goes out with a receipt: recorded, with Talk reads only its own reply on. */
    fun wanted(settings: AppSettings?, recorded: Boolean): Boolean = recorded && settings?.talkOwnReplyOnly == true

    /**
     * Whether the watch stops waiting on its turn: on the legacy gateway (or before the answer), when the chat stops
     * running; on the session authority, when its own admission ends or can't be told any more.
     */
    fun settled(chat: ChatState, receipt: TalkReceipt): Boolean = when (receipt.settlement.value) {
        TalkReceipt.Settlement.Shared -> !chat.running
        TalkReceipt.Settlement.Pending -> false
        TalkReceipt.Settlement.Settled, TalkReceipt.Settlement.Uncertain -> true
    }
}

/** A recorded watch ask under way with its receipt, in [session]. */
internal class WatchOwnTurn(val session: ChatSession, val receipt: TalkReceipt)

/**
 * Asks the watch stopped before they reached the phone (a plain fix, always on): Stop is a message and a recording
 * comes on a channel, so Stop can land while the recording is still being read. Its ask then goes no further. A few
 * are kept, newest last. Used under the relay's turn lock.
 */
internal class WatchStoppedEarly(private val kept: Int = 8) {
    private val ids = ArrayDeque<String>()

    fun remember(askId: String) {
        if (askId in ids) return
        ids.addLast(askId)
        while (ids.size > kept) ids.removeFirst()
    }

    /** Whether [askId] was stopped before it came; forgotten then. */
    fun take(askId: String): Boolean = ids.remove(askId)
}
