package dev.hermeskotlin.core.signin4

import java.security.GeneralSecurityException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Signin4PairCryptoTest {

    private val session = ByteArray(16) { it.toByte() }
    private val desktop = Signin4PairCrypto.newPrivate()
    private val desktopKey = Signin4PairCrypto.publicKey(desktop)
    private val phone = Signin4PairCrypto.newPrivate()
    private val phoneKey = Signin4PairCrypto.publicKey(phone)

    @Test
    fun whatThePhoneSealsOnlyThisComputerOpens() {
        val plain = "made-up sign-in".encodeToByteArray()
        val box = Signin4PairCrypto.seal(phone, phoneKey, desktopKey, session, plain)
        assertContentEquals(plain, Signin4PairCrypto.open(desktop, desktopKey, phoneKey, session, box))
        // Another computer, another phone key or another session can't open it.
        val other = Signin4PairCrypto.newPrivate()
        assertFailsWith<GeneralSecurityException> { Signin4PairCrypto.open(other, Signin4PairCrypto.publicKey(other), phoneKey, session, box) }
        val stranger = Signin4PairCrypto.publicKey(Signin4PairCrypto.newPrivate())
        assertFailsWith<GeneralSecurityException> { Signin4PairCrypto.open(desktop, desktopKey, stranger, session, box) }
        assertFailsWith<GeneralSecurityException> { Signin4PairCrypto.open(desktop, desktopKey, phoneKey, ByteArray(16), box) }
        val tampered = box.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFailsWith<GeneralSecurityException> { Signin4PairCrypto.open(desktop, desktopKey, phoneKey, session, tampered) }
    }

    @Test
    fun bothScreensShowTheSameSixDigits() {
        val code = Signin4PairCrypto.code(desktopKey, phoneKey, session)
        assertTrue(Regex("\\d{3} \\d{3}").matches(code), code)
        assertEquals(code, Signin4PairCrypto.code(desktopKey.copyOf(), phoneKey.copyOf(), session.copyOf()))
        val other = Signin4PairCrypto.publicKey(Signin4PairCrypto.newPrivate())
        assertNotEquals(code, Signin4PairCrypto.code(desktopKey, other, session))
    }

    @Test
    fun theQrCodeRoundTrips() {
        val offer = Signin4PairOffer(desktopKey, session, listOf("192.168.1.20:41234", "100.100.1.2:41234"), "Desk")
        val uri = offer.toUri()
        assertTrue(uri.startsWith("luna://pair?v=1"), uri)
        assertEquals(offer, Signin4PairOffer.parse(uri))
        assertNull(Signin4PairOffer.parse("luna://connect?url=https%3A%2F%2Fgw.fixture.example"))
        assertNull(Signin4PairOffer.parse("https://gw.fixture.example"))
        assertNull(Signin4PairOffer.parse(uri.replace("v=1", "v=2")))
        assertNull(Signin4PairOffer.parse("luna://pair?v=1&k=AAAA&s=AAAA&a=1.2.3.4:1"))
        assertNull(Signin4PairOffer.parse(uri.substringBefore("&a=") + "&a=not%20an%20address"))
    }

    @Test
    fun aSignInRoundTripsAndHidesItsSecrets() {
        val signIn = Signin4PairSignIn(
            url = "https://gw.fixture.example/", sessionToken = "made-up-token",
            cookies = listOf(Signin4PairCookie("hermes_session_at", "made-up-at")),
            proxyLogin = ProxyBasicLogin("made-up-user", "made-up-pass"),
        )
        assertEquals(signIn, Signin4PairSignIn.decode(signIn.encode()))
        assertNull(Signin4PairSignIn.decode("{\"url\":\"not a url\"}".encodeToByteArray()))
        assertTrue("made-up" !in signIn.toString())
    }
}
