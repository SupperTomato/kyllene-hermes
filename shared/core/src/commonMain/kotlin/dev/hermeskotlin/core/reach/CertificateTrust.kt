package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayUrl
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/**
 * A server certificate as the user is shown it before trusting it: [pin] is what gets stored (its public key's
 * SHA-256, `sha256/<base64>`), [fingerprint] the whole certificate's SHA-256 as browsers show it.
 */
data class ReachCertificateInfo(
    val pin: String,
    val fingerprint: String,
    val subject: String,
    val issuer: String,
    val notAfterMillis: Long,
    val selfSigned: Boolean,
)

/** Reads the certificate [host]:[port] shows, trusting nothing; null when no TLS handshake got that far. */
internal expect suspend fun reachFetchCertificate(host: String, port: Int): ReachCertificateInfo?

/**
 * Trusting a gateway's own certificate by its key (trust on first use, or again after a change the user looked at),
 * and the user's own CAs. Pins are per origin: a gateway's public and home-network addresses each have their own.
 */
class ReachCertificates(
    private val store: ReachStore,
    private val fetch: suspend (host: String, port: Int) -> ReachCertificateInfo? = ::reachFetchCertificate,
) {

    /** The certificate [address] shows now; null for a plain-http address or when nothing answered TLS. */
    suspend fun look(address: GatewayUrl): ReachCertificateInfo? {
        val url = Url(address.value)
        if (url.protocol != URLProtocol.HTTPS) return null
        return fetch(url.host, url.port)
    }

    /** The pin trusted at [address] for [gateway] (its saved address), if any. */
    suspend fun pinned(gateway: String, address: GatewayUrl): String? = store.get(gateway).pins[origin(address)]

    /**
     * Trusts [certificate] at [address] for [gateway]: from now on only that key is taken there. The user saw it, and
     * when a pin was there before, saw that it changed.
     */
    suspend fun trust(gateway: String, address: GatewayUrl, certificate: ReachCertificateInfo) =
        store.update(gateway) { it.copy(pins = it.pins + (origin(address) to certificate.pin)) }

    /** Goes back to the platform's own checks at [address]. */
    suspend fun forget(gateway: String, address: GatewayUrl) = store.update(gateway) { it.copy(pins = it.pins - origin(address)) }

    suspend fun setTrustUserCas(gateway: String, on: Boolean) = store.update(gateway) { it.copy(trustUserCas = on) }

    private fun origin(address: GatewayUrl): String = Url(address.value).let { reachOriginKey(it.host, it.port) }
}
