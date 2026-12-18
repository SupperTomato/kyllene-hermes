package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.push.PushCrypto
import dev.hermeskotlin.core.push.PushDirection
import dev.hermeskotlin.core.push.PushMessage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Push4CryptoTest {

    private val key = ByteArray(32) { (it * 7 + 1).toByte() }
    private val installKey = "fixture-install-key-0123456789abcdefghijklmnop"
    private val installId = MessageDigest.getInstance("SHA-256").digest(installKey.toByteArray()).joinToString("") { "%02x".format(it) }

    /** What the connector's privacy.protect does: nonce + AES-256-GCM, aad `hermes-preview-v1:<install id>`. */
    private fun seal(private: String, aadId: String = installId, withKey: ByteArray = key): String {
        val nonce = ByteArray(12) { it.toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(withKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("hermes-preview-v1:$aadId".toByteArray())
        return Base64.getEncoder().encodeToString(nonce + cipher.doFinal(private.toByteArray()))
    }

    private fun body(sealed: String?, kind: String = "approval") = buildJsonObject {
        put("title", "Hermes")
        put("body", "New activity. Open Hermes to view.")
        put("kind", kind)
        putJsonObject("hermes") {
            put("session_id", "s-1")
            put("event_id", "e-1")
            if (sealed != null) putJsonObject("sealed") { put("v", 1); put("data", sealed) } else put("private_preview_unavailable", true)
        }
    }

    private val now = 1_800_000_000L
    private val private = """{"title":"Approve a command?","subtitle":"","body":"rm -rf build [proposal:7]","thread_id":"t","hermes":{"profile":"work","session_id":"s-1","request_id":"r-9","kind":"approval"},"issued_at":$now}"""

    @Test
    fun theInstallIdIsTheSha256OfTheKey() = assertEquals(installId, push4InstallId(installKey))

    @Test
    fun aSealedPreviewOpensWithThePreviewKeyAndCarriesItsRouting() {
        val notice = push4OpenNotice(body(seal(private)), installId, Base64.getEncoder().encodeToString(key), now + 5)
        assertNotNull(notice)
        assertTrue(notice.sealed)
        assertTrue(notice.asks)
        assertEquals("Approve a command?", notice.title)
        assertEquals("rm -rf build [proposal:7]", notice.body)
        assertEquals("work", notice.profile)
        assertEquals("r-9", notice.requestId)
        assertEquals("e-1", notice.eventId)
        assertEquals(listOf(7), push4Proposals(notice.body!!))
    }

    @Test
    fun anotherInstallsOrAForgedOrAStalePreviewIsDropped() {
        val previewKey = Base64.getEncoder().encodeToString(key)
        assertNull(push4OpenNotice(body(seal(private, aadId = "0".repeat(64))), installId, previewKey, now))
        assertNull(push4OpenNotice(body(seal(private, withKey = ByteArray(32))), installId, previewKey, now))
        assertNull(push4OpenNotice(body(seal(private)), installId, previewKey, now + PUSH4_MAX_AGE_SECONDS + 1))
        assertNull(push4OpenNotice(body(seal(private)), installId, null, now))
    }

    @Test
    fun anUnsealedPushCarriesNoContent() {
        val notice = push4OpenNotice(body(null, kind = "reply"), installId, null, now)!!
        assertFalse(notice.sealed)
        assertNull(notice.title)
        assertNull(notice.body)
        assertEquals("s-1", notice.sessionId)
        assertEquals("reply", notice.kind)
    }

    @Test
    fun theRelaysEnvelopeIsReadAndAnythingElseIsNot() {
        val text = """{"luna_relay":1,"type":"notify","install_id":"$installId","body":${body(null)}}"""
        val envelope = Push4RelayEnvelope.parse(text)!!
        assertEquals("notify", envelope.type)
        assertEquals(installId, envelope.installId)
        assertNotNull(envelope.body)
        assertNull(Push4RelayEnvelope.parse("""{"v":1,"epk":"x"}"""))
        assertNull(Push4RelayEnvelope.parse("""{"luna_relay":1,"type":"other","install_id":"$installId"}"""))
        assertEquals("d-1", Push4RelayEnvelope.parse("""{"luna_relay":1,"type":"wake","install_id":"$installId","device_id":"d-1"}""")!!.deviceId)
    }

    @Test
    fun aPushIsShownOnce() {
        val seen = Push4SeenEvents { now }
        assertTrue(seen.firstTime("e-1"))
        assertFalse(seen.firstTime("e-1"))
        assertTrue(seen.firstTime(null))
    }

    @Test
    fun anOfflineAnswerOpensOnlyForTheGatewayAsThisPhonesP2g() {
        val gatewayEnc = PushCrypto.generateKeyPair()
        val phoneSig = PushCrypto.generateKeyPair()
        val text = Push4OfflineAnswer.seal("r-9", "once", "hp-reply", gatewayEnc.public, phoneSig.private, now = now, id = "a-1")
        val plain = PushCrypto.open(PushCrypto.decodeEnvelope(text), "hp-reply", PushDirection.PhoneToGateway, gatewayEnc.private, phoneSig.public)
        val message = HermesJson.decodeFromString(PushMessage.serializer(), plain.decodeToString())
        assertEquals(PushMessage.APPROVAL_ANSWER, message.type)
        assertEquals("r-9", message.requestId)
        assertEquals("once", message.choice)
        assertFailsWith<Exception> {
            PushCrypto.open(PushCrypto.decodeEnvelope(text), "hp-other", PushDirection.PhoneToGateway, gatewayEnc.private, phoneSig.public)
        }
        assertFailsWith<IllegalArgumentException> { Push4OfflineAnswer.seal("r-9", "always", "hp-reply", gatewayEnc.public, phoneSig.private) }
        assertTrue(Push4OfflineAnswer.stillOpen(now + 10, now))
        assertFalse(Push4OfflineAnswer.stillOpen(now - 1, now))
        assertTrue(HermesJson.parseToJsonElement(text).jsonObject.containsKey("sig"))
    }
}
