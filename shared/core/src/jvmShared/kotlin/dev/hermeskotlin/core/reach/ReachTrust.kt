package dev.hermeskotlin.core.reach

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.internal.tls.OkHostnameVerifier
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

internal actual fun <T> reachBlocking(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { block() }

/**
 * The gateway's certificate isn't the one pinned for it. [seen] is the pin of the one it showed, for the user to
 * compare; it is never trusted from here.
 */
class ReachCertificateChangedException(val host: String, val seen: String) :
    CertificateException("The certificate of $host changed: it is not the one trusted for this gateway")

/** `sha256/<base64>` of [certificate]'s public key (its SPKI), as OkHttp and HPKP write pins. */
fun reachSpkiPin(certificate: X509Certificate): String =
    "sha256/" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded))

/** The whole certificate's SHA-256, colon-separated hex, as browsers show a fingerprint. */
fun reachCertificateFingerprint(certificate: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString(":") { "%02X".format(it) }

/** What the settings say for a TLS connection to [host]:[port]; null for none. */
internal fun reachTlsSettings(host: String, port: Int): ReachGatewaySettings? =
    ReachRuntime.store?.forOriginBlocking(host, port, https = true)

/**
 * The gateway engine's trust: the platform's, plus per gateway what its settings allow.
 * - A gateway with a pin for this origin is trusted by that pin alone (a self-signed certificate too); any other
 *   certificate fails with [ReachCertificateChangedException], never silently taken.
 * - A gateway with [ReachGatewaySettings.trustUserCas] also takes a chain the user's own CAs ([userCas]) vouch for.
 * Everything else is checked by [platform] exactly as before.
 */
class ReachTrustManager(
    private val platform: X509TrustManager,
    private val userCas: () -> X509TrustManager? = { null },
    private val settings: (host: String, port: Int) -> ReachGatewaySettings? = ::reachTlsSettings,
) : X509ExtendedTrustManager() {

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) {
        val ssl = socket as? SSLSocket
        val host = ssl?.handshakeSession?.peerHost ?: (socket?.remoteSocketAddress as? InetSocketAddress)?.hostString
        val port = socket?.port ?: -1
        check(chain, authType, host, port) {
            val ext = platform as? X509ExtendedTrustManager
            if (ext != null) ext.checkServerTrusted(chain, authType, socket) else platform.checkServerTrusted(chain, authType)
        }
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) {
        check(chain, authType, engine?.peerHost, engine?.peerPort ?: -1) {
            val ext = platform as? X509ExtendedTrustManager
            if (ext != null) ext.checkServerTrusted(chain, authType, engine) else platform.checkServerTrusted(chain, authType)
        }
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        check(chain, authType, null, -1) { platform.checkServerTrusted(chain, authType) }

    private fun check(chain: Array<X509Certificate>, authType: String, host: String?, port: Int, platformCheck: () -> Unit) {
        val rules = host?.takeIf { port > 0 }?.let { settings(it, port) }
        val pin = rules?.pins?.get(reachOriginKey(host!!, port))
        if (pin != null) {
            val leaf = chain.firstOrNull() ?: throw CertificateException("No certificate")
            val seen = reachSpkiPin(leaf)
            if (seen != pin) throw ReachCertificateChangedException(host, seen)
            leaf.checkValidity()
            return
        }
        try {
            platformCheck()
        } catch (e: CertificateException) {
            val own = if (rules?.trustUserCas == true) userCas() else null
            if (own == null) throw e
            own.checkServerTrusted(chain, authType)
        }
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) =
        platform.checkClientTrusted(chain, authType)

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) =
        platform.checkClientTrusted(chain, authType)

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = platform.checkClientTrusted(chain, authType)

    override fun getAcceptedIssuers(): Array<X509Certificate> = platform.acceptedIssuers
}

/**
 * Host names are checked as before, except at an origin with a pin: the user accepted that very key, which is what
 * the name check would vouch for (a self-signed certificate rarely names the LAN address it's reached at).
 */
class ReachHostnameVerifier(
    private val platform: HostnameVerifier = OkHostnameVerifier,
    private val settings: (host: String, port: Int) -> ReachGatewaySettings? = ::reachTlsSettings,
) : HostnameVerifier {
    override fun verify(hostname: String, session: SSLSession): Boolean {
        val port = session.peerPort
        val pin = if (port > 0) settings(hostname, port)?.pins?.get(reachOriginKey(hostname, port)) else null
        if (pin != null) {
            val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull() ?: return false
            return reachSpkiPin(leaf) == pin
        }
        return platform.verify(hostname, session)
    }
}

/** Sends a gateway's requests through its [ReachProxy]; everything else goes direct, as before. */
class ReachProxySelector(
    private val fallback: ProxySelector? = ProxySelector.getDefault(),
    private val settings: (host: String, port: Int) -> ReachGatewaySettings? = { host, port -> ReachRuntime.store?.forOriginBlocking(host, port) },
) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> {
        val host = uri.host
        val port = if (uri.port > 0) uri.port else if (uri.scheme == "https" || uri.scheme == "wss") 443 else 80
        // A gateway reached through a way in (SSH, the relay, the tailnet node) never goes through a proxy as well.
        if (host != null && dev.hermeskotlin.core.transport.TransportRuntime.plan(host, port)?.always == true) return listOf(Proxy.NO_PROXY)
        val proxy = host?.let { settings(it, port)?.proxy }
        if (proxy != null) {
            val type = if (proxy.type == ReachProxyType.Socks5) Proxy.Type.SOCKS else Proxy.Type.HTTP
            return listOf(Proxy(type, InetSocketAddress(proxy.host, proxy.port)))
        }
        return fallback?.select(uri) ?: listOf(Proxy.NO_PROXY)
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        fallback?.connectFailed(uri, sa, ioe)
    }
}

/** Answers an HTTP proxy's 407 with the user and password saved for it; once, so a wrong password fails. */
val ReachProxyAuthenticator = Authenticator { route, response ->
    if (response.request.header("Proxy-Authorization") != null) return@Authenticator null
    val address = route?.proxy?.address() as? InetSocketAddress ?: return@Authenticator null
    val target = response.request.url
    val proxy = ReachRuntime.store?.forOriginBlocking(target.host, target.port)?.proxy ?: return@Authenticator null
    if (proxy.type != ReachProxyType.Http || proxy.user.isNullOrEmpty() || address.port != proxy.port) return@Authenticator null
    response.request.newBuilder().header("Proxy-Authorization", Credentials.basic(proxy.user, proxy.password.orEmpty())).build()
}

/**
 * Adds the per-gateway proxy and the pinned-origin name check to the gateway engine's client, and its ways in
 * (transport/TransportRouting.kt): sockets and lookups that ask the router first.
 */
fun OkHttpClient.Builder.reachExtras(): OkHttpClient.Builder = this
    .socketFactory(dev.hermeskotlin.core.transport.TransportSocketFactory())
    .dns(dev.hermeskotlin.core.transport.TransportDns())
    .proxySelector(ReachProxySelector())
    .proxyAuthenticator(ReachProxyAuthenticator)
    .hostnameVerifier(ReachHostnameVerifier())

/** A certificate a server showed, for the user to look at before trusting it. */
internal fun reachDescribe(chain: List<X509Certificate>): ReachCertificateInfo? {
    val leaf = chain.firstOrNull() ?: return null
    return ReachCertificateInfo(
        pin = reachSpkiPin(leaf),
        fingerprint = reachCertificateFingerprint(leaf),
        subject = leaf.subjectX500Principal.name,
        issuer = leaf.issuerX500Principal.name,
        notAfterMillis = leaf.notAfter.time,
        selfSigned = leaf.subjectX500Principal == leaf.issuerX500Principal,
    )
}

/**
 * Shakes hands with [host]:[port] only to read the certificate it shows: nothing is sent over the connection, and
 * accepting any certificate here trusts nothing (the user decides from what this returns).
 */
internal actual suspend fun reachFetchCertificate(host: String, port: Int): ReachCertificateInfo? = withContext(Dispatchers.IO) {
    var seen: List<X509Certificate> = emptyList()
    val look = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            seen = chain.toList()
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    runCatching {
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(look), null) }
        Socket().use { raw ->
            raw.connect(InetSocketAddress(host, port), FETCH_TIMEOUT_MS)
            raw.soTimeout = FETCH_TIMEOUT_MS
            (context.socketFactory.createSocket(raw, host, port, true) as SSLSocket).use { ssl ->
                if (host.any { it.isLetter() } && ':' !in host) {
                    ssl.sslParameters = ssl.sslParameters.apply { serverNames = listOf(SNIHostName(host)) }
                }
                ssl.startHandshake()
            }
        }
    }
    reachDescribe(seen)
}

private const val FETCH_TIMEOUT_MS = 8_000
