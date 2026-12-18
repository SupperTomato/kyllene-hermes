package dev.hermeskotlin.core.messages4

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How handing a text to Hermes went. */
sealed interface RelayAnswer {
    /** Hermes finished and replied [text]. */
    data class Reply(val text: String) : RelayAnswer

    /** It certainly never reached Hermes (signed out, no link): safe to try again. */
    data class NotSent(val why: String) : RelayAnswer

    /** It may have reached Hermes, but no reply came back (dropped, failed, still running): never repeated. */
    data class Unknown(val why: String) : RelayAnswer
}

/** The phone's side of the relay: Hermes, texting, asking the user and telling them. Faked in tests. */
interface RelayPhone {
    /** Hands [prompt] to Hermes in the relay's chat and waits for the finished reply. */
    suspend fun ask(prompt: String): RelayAnswer

    /** Texts [body] to [to]: true sent, false certainly not sent, null unknown (never repeated). */
    suspend fun text(to: String, body: String): Boolean?

    /** Asks the user on the phone whether the reply may go; false when they said no or didn't answer. */
    suspend fun allow(to: String, body: String): Boolean

    /** Tells the user what happened to a text, in a notification. */
    fun tell(what: RelayEvent)
}

/** What the user is told about a relayed text. */
enum class RelayEvent { Expired, NotRepeated, LimitReached, Declined, SendFailed, Replied }

/**
 * Text Hermes by SMS from a trusted number (R3-33-7, after robotOS's HermesTexts, MIT). Only texts from
 * [Messages4Settings.relayNumber] are taken (a sender's number can be faked, so it's only as safe as that number), and
 * only while the relay is on; every other text stays in Messages. Each goes to Hermes once; the finished reply goes back
 * to the same number by text, asked on the phone first unless the user turned that off, and within the daily limit
 * shared with the agent's own texts ([SmsQuota]). Texts not handed on within 30 minutes expire.
 */
class SmsRelay(
    private val queue: RelayQueue,
    private val quota: SmsQuota,
    private val settings: suspend () -> Messages4Settings?,
    private val phone: RelayPhone,
    private val now: () -> Long,
) {
    private val draining = Mutex()

    /** A text arrived: true when it's the trusted number's and was queued for Hermes. */
    suspend fun received(id: String, from: String, body: String): Boolean {
        val own = settings() ?: return false
        if (!accepts(own, from) || body.isBlank()) return false
        return queue.add(RelayText(id, from, body.take(MAX_BODY), now()))
    }

    /** Works through the queue: what waits goes to Hermes, replies go back. One pass at a time. */
    suspend fun drain() = draining.withLock {
        for (expired in queue.expire()) phone.tell(RelayEvent.Expired)
        for (text in queue.all()) {
            val own = settings()
            if (own == null || !accepts(own, text.from)) {
                // Turned off or another number since: nothing more goes to Hermes or back.
                queue.update(text.id) { it.copy(state = RelayText.State.Done, note = "relay off") }
                continue
            }
            when (text.state) {
                RelayText.State.Waiting -> submit(text)
                // Left half way by a process that ended: whether Hermes got it is unknown, so it isn't sent again.
                RelayText.State.Submitted -> {
                    queue.update(text.id) { it.copy(state = RelayText.State.Done, note = "unknown") }
                    phone.tell(RelayEvent.NotRepeated)
                }
                RelayText.State.Replying -> reply(own, text)
                RelayText.State.Done -> Unit
            }
        }
    }

    private suspend fun submit(text: RelayText) {
        // Marked before it goes, so a crash while it's on its way can't send it twice.
        queue.update(text.id) { it.copy(state = RelayText.State.Submitted, tries = it.tries + 1) }
        val answer = try {
            phone.ask(RelayQueue.prompt(text.body))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RelayAnswer.Unknown(e.message ?: "failed")
        }
        when (answer) {
            is RelayAnswer.Reply -> {
                queue.update(text.id) { it.copy(state = RelayText.State.Replying, reply = RelayQueue.fit(answer.text)) }
                settings()?.let { own -> queue.all().firstOrNull { it.id == text.id }?.let { reply(own, it) } }
            }
            is RelayAnswer.NotSent -> queue.update(text.id) { it.copy(state = RelayText.State.Waiting, note = answer.why) }
            is RelayAnswer.Unknown -> {
                queue.update(text.id) { it.copy(state = RelayText.State.Done, note = answer.why) }
                phone.tell(RelayEvent.NotRepeated)
            }
        }
    }

    private suspend fun reply(own: Messages4Settings, text: RelayText) {
        val body = text.reply?.takeIf { it.isNotBlank() } ?: run {
            queue.update(text.id) { it.copy(state = RelayText.State.Done, note = "empty") }
            return
        }
        suspend fun done(note: String) = queue.update(text.id) { it.copy(state = RelayText.State.Done, note = note) }
        if (own.relayAskFirst && !phone.allow(text.from, body)) {
            done("declined")
            phone.tell(RelayEvent.Declined)
            return
        }
        val claim = "relay-" + text.id
        if (!quota.claim(claim, own.smsDailyLimit)) {
            done("limit")
            phone.tell(RelayEvent.LimitReached)
            return
        }
        // Done before it goes: a crash during the send must not text it twice.
        done("sending")
        when (phone.text(text.from, body)) {
            true -> phone.tell(RelayEvent.Replied)
            false -> {
                quota.release(claim)
                phone.tell(RelayEvent.SendFailed)
            }
            null -> phone.tell(RelayEvent.SendFailed)
        }
    }

    companion object {
        const val MAX_BODY = 2000

        /** Whether [own] takes a text from [from]: the relay is on and it's the trusted number. */
        fun accepts(own: Messages4Settings, from: String): Boolean =
            own.relay && Messages4Numbers.valid(own.relayNumber) && Messages4Numbers.same(own.relayNumber, from)
    }
}
