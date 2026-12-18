package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TalkReceipt
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.core.voice.shortSpokenReply
import dev.hermeskotlin.core.voice.speakableText
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_talk4_own_reply_unmatched
import org.jetbrains.compose.resources.getString

/*
 * Talk reads only its own reply (Settings › Voice, off by default; upstream PR #638). In Talk, each request is sent
 * with a one-use receipt ([TalkReceipt]) and, once its own turn has ended, only that turn's final is read, once: not
 * what another device asked meanwhile, nor a later turn, nor the reply again. The reply isn't voiced as it's written
 * then (the speech socket follows the chat's newest reply, not one turn). When the receipt can't tell (a reconnect, a
 * replay gap, another turn in between on a gateway without the session authority), nothing is read, and the panel
 * says the reply is in the chat. Off, Talk reads as the rest of the voice chat does.
 *
 * VoiceController calls these from its turn (converseOnce, finishTurn, nextStop); everything else is here.
 */
internal object TalkOwnReply {
    /** A receipt for the request about to be sent, or null to send and read it the usual way. */
    fun receiptFor(chat: VoiceChatState, options: VoiceOptions, cutIn: String?): TalkReceipt? =
        if (options.talkOwnReply && chat.inputMode == VoiceInputMode.Talk && !chat.live && cutIn == null) TalkReceipt() else null

    /**
     * Whether the voice stops waiting on the turn. Without a receipt, or on a gateway that tells turns apart only by
     * order, when the chat stops running; on the session authority, when its own admission ends (or can't be told),
     * since its prompt may wait queued behind another device's turn while the chat shows idle in between.
     */
    fun settled(chat: ChatState, receipt: TalkReceipt?): Boolean = when (receipt?.settlement?.value) {
        null, TalkReceipt.Settlement.Shared -> !chat.running
        TalkReceipt.Settlement.Pending -> false
        TalkReceipt.Settlement.Settled, TalkReceipt.Settlement.Uncertain -> true
    }

    /**
     * What's read for [receipt]'s request: its own final, as the voice says a reply ([short]: cut to its start, the
     * rest said to be in the chat). Empty when there's nothing of its own to read; [unmatched] then tells why, unless it
     * simply said nothing.
     */
    suspend fun text(session: ChatSession, receipt: TalkReceipt, short: Boolean, unmatched: (String) -> Unit): String {
        val final = session.takeTalkFinal(receipt)
        if (final == null) {
            unmatched(unmatchedLine())
            return ""
        }
        // It failed, was cancelled or said nothing: the chat shows that, and nothing is read.
        val body = final.body ?: return ""
        val said = if (short) shortSpokenReply(body, fullAnswerLine()) else body
        return speakableText(said)
    }

    private suspend fun unmatchedLine(): String = runCatching { getString(Res.string.port4_talk4_own_reply_unmatched) }.getOrNull()
        ?: "The reply couldn’t be matched to your request, so it wasn’t read. It’s in the chat."
}
