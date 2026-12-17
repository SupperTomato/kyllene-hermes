package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.LinuxClientCertificatesTest
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.gatewayFailure
import java.net.URI
import java.net.Proxy
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ReachTrustTest {
    private val fixtures = LinuxClientCertificatesTest()
    private val server = fixtures.fixture().getCertificate("server") as X509Certificate
    private val client = fixtures.fixture().getCertificate("client") as X509Certificate

    /** Trusts nothing: the platform's answer for a self-signed certificate. */
    private val nobody = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no")
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("PKIX path building failed")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun trusting(certificate: X509Certificate): X509TrustManager {
        val store = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setCertificateEntry("ca", certificate)
        }
        return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
            init(store)
            trustManagers.filterIsInstance<X509TrustManager>().single()
        }
    }

    private fun engine(host: String = "gateway.lan", port: Int = 8443) = SSLContext.getDefault().createSSLEngine(host, port)

    @Test
    fun aPinnedCertificateIsTrustedByItsKeyAlone() {
        val pin = reachSpkiPin(server)
        assertTrue(pin.startsWith("sha256/"))
        val trust = ReachTrustManager(nobody, settings = { _, _ -> ReachGatewaySettings(pins = mapOf("gateway.lan:8443" to pin)) })
        trust.checkServerTrusted(arrayOf(server), "RSA", engine())
    }

    @Test
    fun anyOtherCertificateAtAPinnedOriginIsRefusedAndNamedAsChanged() {
        val pin = reachSpkiPin(server)
        assertNotEquals(pin, reachSpkiPin(client))
        // Even one the platform trusts: a pin is never overridden silently.
        val trust = ReachTrustManager(trusting(client), settings = { _, _ -> ReachGatewaySettings(pins = mapOf("gateway.lan:8443" to pin)) })
        val error = assertFailsWith<ReachCertificateChangedException> { trust.checkServerTrusted(arrayOf(client), "RSA", engine()) }
        assertEquals(reachSpkiPin(client), error.seen)
        assertEquals(GatewayFailure.CertificateChanged, gatewayFailure(SSLHandshakeException("handshake").apply { initCause(error) }))
    }

    @Test
    fun aPinForAnotherOriginDoesntApply() {
        val trust = ReachTrustManager(nobody, settings = { _, _ -> ReachGatewaySettings(pins = mapOf("gateway.lan:9443" to reachSpkiPin(server))) })
        assertFailsWith<CertificateException> { trust.checkServerTrusted(arrayOf(server), "RSA", engine()) }
    }

    @Test
    fun theUsersOwnCasCountOnlyWhereSwitchedOn() {
        val off = ReachTrustManager(nobody, userCas = { trusting(server) }, settings = { _, _ -> ReachGatewaySettings() })
        assertFailsWith<CertificateException> { off.checkServerTrusted(arrayOf(server), "RSA", engine()) }
        val on = ReachTrustManager(nobody, userCas = { trusting(server) }, settings = { _, _ -> ReachGatewaySettings(trustUserCas = true) })
        on.checkServerTrusted(arrayOf(server), "RSA", engine())
        // With no settings for the host, the platform alone decides, as before.
        val none = ReachTrustManager(nobody, userCas = { trusting(server) }, settings = { _, _ -> null })
        assertFailsWith<CertificateException> { none.checkServerTrusted(arrayOf(server), "RSA", engine()) }
    }

    @Test
    fun aGatewaysProxyCarriesOnlyItsOwnRequests() {
        val selector = ReachProxySelector(
            fallback = null,
            settings = { host, port -> if (host == "hermes.example.com" && port == 443) ReachGatewaySettings(proxy = ReachProxy(ReachProxyType.Socks5, "127.0.0.1", 1080)) else null },
        )
        val proxied = selector.select(URI("https://hermes.example.com/api/status")).single()
        assertEquals(Proxy.Type.SOCKS, proxied.type())
        assertEquals(Proxy.NO_PROXY, selector.select(URI("https://other.example.com/")).single())
    }
}
