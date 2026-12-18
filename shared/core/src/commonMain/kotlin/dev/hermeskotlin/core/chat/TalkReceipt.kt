package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * A Talk request's one-use receipt for its own final reply (Settings › Voice › Talk reads only its own reply).
 *
 * A spoken request's reply can come minutes later, after other clients have used the chat, so reading "the last reply"
 * can read someone else's answer, or read one twice. The receipt ties the request to its own turn:
 * - on a session-authority gateway, by the admission `prompt.submit` answers with (`admission_id`), which the turn's
 *   `message.complete` carries; a completion that arrives before the answer is kept until it names its admission;
 * - on the legacy gateway, by being the only prompt this device has pending in an idle chat: the next `message.start`
 *   on the same socket and runtime session is its turn, and that turn's end is its final.
 *
 * Nothing about it is shown or stored. A dropped or replaced socket, a replay gap, another turn starting first, or End
 * retires it, and then nothing is read ([ChatSession.takeTalkFinal] gives null).
 */
class TalkReceipt {
    enum class Settlement {
        /** Legacy gateway, or not yet sent: the chat's own running flag says when the turn ends. */
        Shared,

        /** Session authority: its admission is known and its completion hasn't come yet. */
        Pending,

        /** Its own completion came. */
        Settled,

        /** It can't be told which reply is its own any more (a reconnect, a gap, an unclear answer). */
        Uncertain,
    }

    internal val progress = MutableStateFlow(Settlement.Shared)
    val settlement: StateFlow<Settlement> = progress.asStateFlow()
}

/** The final of one Talk request: its words ([body], null when it failed, was cancelled or said nothing). */
data class TalkFinal(val body: String?, val failed: Boolean)

/**
 * What a Stop for one Talk request may stop (talkwatch4): on [client]'s [runtimeId], its own [admissionId] (session
 * authority), or with none its own running turn (legacy).
 */
internal class TalkStopTarget(val client: Any, val runtimeId: String, val admissionId: String?)

/**
 * The one receipt a [ChatSession] holds at a time, and what its events say about it. Every call is made under the
 * session's stream lock, with the events in the order they're applied.
 */
internal class TalkReceiptTracker {
    private class Capture(
        val receipt: TalkReceipt,
        val client: Any,
        val runtimeId: String,
        val canonical: Boolean,
    ) {
        var started = false
        var acknowledged = false
        var admissionId: String? = null
        var final: TalkFinal? = null
        val early = LinkedHashMap<String, TalkFinal>()
        var earlyChars = 0L
        var overflow = false
    }

    private var capture: Capture? = null

    /** Whether a receipt is held now. */
    val armed: Boolean get() = capture != null

    /**
     * [receipt]'s prompt is about to go to [client]'s [runtimeId]. [followable]: it goes on the chat's live attachment
     * and, on the legacy gateway, into an idle chat with no other prompt of ours pending, the only case in which the
     * next turn there is surely its own. The session authority's turns are told apart by admission, so there it only
     * needs the attachment.
     */
    fun arm(receipt: TalkReceipt, client: Any, runtimeId: String, canonical: Boolean, followable: Boolean) {
        retireCanonical()
        capture = if (followable) Capture(receipt, client, runtimeId, canonical) else null
        if (canonical) receipt.progress.value = if (capture != null) TalkReceipt.Settlement.Pending else TalkReceipt.Settlement.Uncertain
    }

    /**
     * `prompt.submit` answered [status] with [admission]. True when the reply already came (a short turn whose end was
     * read before this answer).
     */
    fun acknowledge(receipt: TalkReceipt, status: String?, admission: String?): Boolean {
        val held = capture?.takeIf { it.receipt === receipt } ?: return false
        held.acknowledged = if (held.canonical) !admission.isNullOrBlank() && status != "unknown" else status == "streaming"
        if (!held.acknowledged) {
            retire(receipt)
            return false
        }
        held.admissionId = admission
        if (held.canonical) {
            held.final = admission?.let { held.early[it] }
            held.early.clear()
            receipt.progress.value = when {
                held.overflow -> TalkReceipt.Settlement.Uncertain
                held.final != null -> TalkReceipt.Settlement.Settled
                else -> TalkReceipt.Settlement.Pending
            }
        }
        return held.final != null
    }

    /**
     * One event of the chat, before it's applied. [sameAttachment] tells whether it came on the receipt's own socket and
     * runtime session; [ownTurnsPending] and [foreignTurn] are the session's counts before this event.
     */
    fun observe(
        event: GatewayEvent,
        sameAttachment: (client: Any, runtimeId: String) -> Boolean,
        ownTurnsPending: Int,
        foreignTurn: Boolean,
        queuedSettlement: Boolean,
    ) {
        val held = capture ?: return
        if (event.sessionId != null && event.sessionId != held.runtimeId) return
        if (!sameAttachment(held.client, held.runtimeId)) return
        if (held.canonical && event.type == REPLAY_GAP) {
            retireCanonical()
            return
        }
        if (!held.canonical && event.type == "message.start") {
            if (held.final != null) return
            // Not the only turn of ours to come, or another's started: whose this is can't be told.
            if (held.started || ownTurnsPending != 1 || foreignTurn) capture = null else held.started = true
            return
        }
        if (event.type != "message.complete" || held.final != null || held.overflow) return
        val payload = event.payload as? JsonObject
        val status = payload?.get("status")
        val statusText = payload.string("status")
        val failed = statusText == "error"
        if (!held.canonical) {
            // Its start wasn't seen: only an explicit error before it (the agent couldn't be built) settles it, unread.
            if (!held.started) {
                if (failed && !foreignTurn && ownTurnsPending == 1) held.final = TalkFinal(null, true)
                return
            }
            if (foreignTurn) return
        }
        val success = !queuedSettlement && (status == null || status is JsonNull || statusText == "complete")
        val body = payload.string("text")?.takeIf { success && it.isNotBlank() && !TranscriptRows.isSilence(it) }
        val final = TalkFinal(body, failed)
        if (!held.canonical) {
            held.final = final
            return
        }
        val stamped = event.admissionId?.takeIf { it.isNotBlank() }
        val named = payload.string("admission_id")?.takeIf { it.isNotBlank() }
        if (stamped != null && named != null && stamped != named) return
        val admission = stamped ?: named ?: return
        if (held.acknowledged) {
            if (admission == held.admissionId) {
                held.final = final
                held.receipt.progress.value = TalkReceipt.Settlement.Settled
            }
        } else if (admission !in held.early) {
            // Kept until the answer names its admission; bounded, as other clients' turns can come meanwhile.
            held.earlyChars += admission.length + (body?.length ?: 0)
            if (held.early.size >= EARLY_FINALS || held.earlyChars > EARLY_CHARS) {
                held.early.clear()
                held.overflow = true
            } else {
                held.early[admission] = final
            }
        }
    }

    /** The chat's connection is now [client] (null: none). A session-authority receipt on another socket is retired. */
    fun connectionChanged(client: Any?) {
        val held = capture ?: return
        if (held.canonical && held.client !== client) retireCanonical()
    }

    /**
     * Takes [receipt]'s final and retires it: its words when its own turn ended with some on the same socket and
     * runtime session it was sent on, else null.
     */
    fun take(receipt: TalkReceipt, sameAttachment: (client: Any, runtimeId: String) -> Boolean): TalkFinal? {
        val held = capture?.takeIf { it.receipt === receipt } ?: return null
        capture = null
        if (!held.acknowledged || !sameAttachment(held.client, held.runtimeId)) return null
        return held.final
    }

    /**
     * Stop for [receipt] (talkwatch4): it's retired, as [retire] does, and what Stop may stop of its own is returned: its
     * admission while that hasn't ended (session authority), or its turn once seen to start and not yet ended (legacy).
     * Null when it has nothing of its own running or waiting.
     */
    fun stop(receipt: TalkReceipt): TalkStopTarget? {
        val held = capture?.takeIf { it.receipt === receipt } ?: return null
        retire(receipt)
        if (!held.acknowledged || held.final != null) return null
        return when {
            held.canonical -> held.admissionId?.takeIf { it.isNotBlank() }?.let { TalkStopTarget(held.client, held.runtimeId, it) }
            held.started -> TalkStopTarget(held.client, held.runtimeId, null)
            else -> null
        }
    }

    /** End, a failed send, or an unclear answer: [receipt] is let go; nothing of it is read. */
    fun retire(receipt: TalkReceipt) {
        val held = capture?.takeIf { it.receipt === receipt } ?: return
        capture = null
        if (held.canonical) receipt.progress.value = TalkReceipt.Settlement.Uncertain
    }

    private fun retireCanonical() {
        val held = capture?.takeIf { it.canonical } ?: return
        capture = null
        held.receipt.progress.value = TalkReceipt.Settlement.Uncertain
    }

    private companion object {
        const val REPLAY_GAP = "session.replay_gap"

        /** Other admissions' completions kept before the answer: at most this many, and this many characters. */
        const val EARLY_FINALS = 8
        const val EARLY_CHARS = 64 * 1024L
    }
}
