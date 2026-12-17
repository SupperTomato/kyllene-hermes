package dev.hermeskotlin.core.reach

import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * A trust manager over the CA certificates the user installed on this device (Settings › Security › Encryption &
 * credentials › Install a certificate › CA certificate), as Chrome trusts them. An app targeting API 24+ ignores them
 * unless asked; [ReachTrustManager] asks only for a gateway whose settings say so. Read at each use, so a CA added or
 * removed counts from the next handshake. Null when there are none.
 */
fun reachAndroidUserCas(): X509TrustManager? = runCatching {
    val system = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
    val own = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
    var count = 0
    for (alias in system.aliases()) {
        // AndroidCAStore names the user's own "user:<hash>", the system's "system:<hash>".
        if (!alias.startsWith("user:")) continue
        val certificate = system.getCertificate(alias) as? X509Certificate ?: continue
        own.setCertificateEntry(alias, certificate)
        count++
    }
    if (count == 0) return null
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
        init(own)
        trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
    }
}.getOrNull()

/** How many CA certificates the user installed, for Settings to say whether turning trust on would help. */
fun reachAndroidUserCaCount(): Int = runCatching {
    val system = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
    system.aliases().toList().count { it.startsWith("user:") }
}.getOrDefault(0)
