package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.push.PushCrypto
import dev.hermeskotlin.core.push.PushDirection
import dev.hermeskotlin.core.push.PushMessage
import java.security.PrivateKey
import java.security.PublicKey
import java.util.UUID

/**
 * An approval answered from its push while the gateway can't be reached ([178]): an `approval_answer` (docs/push-
 * protocol.md, phone → gateway) sealed to the gateway's pinned `enc` key for this phone's reply topic ([PushDirection.
 * PhoneToGateway]) and signed with this phone's key, so only that gateway opens it and only this phone could have sent
 * it. herald-push 0.9 (server-patches/port4-push4) reads the reply topic while it waits on an approval it pushed, and
 * takes an answer only for a request it pushed to this phone that is still pending, once.
 */
object Push4OfflineAnswer {
    /** The choices an answer from a push may carry: never `always`, as the push never offers it. */
    val CHOICES = setOf("once", "session", "deny")

    /** The envelope to post to [replyTopic], as text. */
    fun seal(
        requestId: String,
        choice: String,
        replyTopic: String,
        gatewayEnc: PublicKey,
        phoneSig: PrivateKey,
        now: Long = System.currentTimeMillis() / 1000,
        id: String = UUID.randomUUID().toString(),
    ): String {
        require(choice in CHOICES) { "not an answer a push may give" }
        val message = PushMessage(id = id, ts = now, type = PushMessage.APPROVAL_ANSWER, requestId = requestId, choice = choice)
        val plain = HermesJson.encodeToString(PushMessage.serializer(), message).encodeToByteArray()
        return PushCrypto.encodeEnvelope(PushCrypto.seal(plain, replyTopic, PushDirection.PhoneToGateway, gatewayEnc, phoneSig))
    }

    /** Whether an approval push may still be answered: not past what it said it expires at (unix seconds). */
    fun stillOpen(expires: Long?, now: Long = System.currentTimeMillis() / 1000): Boolean = expires == null || now < expires
}
