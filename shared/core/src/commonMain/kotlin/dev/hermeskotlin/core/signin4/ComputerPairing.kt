package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.gateway.AccessToken
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

/*
 * Pairing a computer from the phone: the desktop app shows a QR code ([Signin4PairOffer]) with a one-time X25519 public
 * key, a session id and the addresses it listens on. The phone scans it and sends the desktop only its own one-time
 * public key ([Signin4PairHello]); both screens then show the same six-digit code, derived from both keys
 * ([Signin4PairCrypto.code]). Nothing of the user's leaves the phone until its user confirms the codes match; then the
 * sign-in ([Signin4PairSignIn]) goes to the desktop sealed to the desktop's key (X25519, HKDF-SHA256, AES-256-GCM; see
 * Signin4PairCrypto), and the desktop signs in only once its own user has confirmed the code too.
 *
 * Transport: plain HTTP from the phone straight to the desktop ([SIGNIN4_PAIR_PATH]), which needs both on one network
 * (or one tailnet). No gateway change is needed. Across networks a relay would have to carry the two messages.
 */

/** The QR code the desktop shows: `luna://pair?v=1&k=<key>&s=<session>&a=<host:port>,…&n=<name>`. */
data class Signin4PairOffer(
    val desktopKey: ByteArray,
    val session: ByteArray,
    /** Where the desktop listens, `host:port`, best first. */
    val addresses: List<String>,
    /** The computer's name, shown on the phone. */
    val name: String? = null,
) {
    fun toUri(): String = URLBuilder("$SIGNIN4_PAIR_SCHEME://$SIGNIN4_PAIR_HOST").apply {
        parameters.append("v", "1")
        parameters.append("k", signin4B64(desktopKey))
        parameters.append("s", signin4B64(session))
        parameters.append("a", addresses.joinToString(","))
        name?.let { parameters.append("n", it) }
    }.buildString()

    override fun equals(other: Any?): Boolean = other is Signin4PairOffer && desktopKey.contentEquals(other.desktopKey) &&
        session.contentEquals(other.session) && addresses == other.addresses && name == other.name

    override fun hashCode(): Int = desktopKey.contentHashCode() * 31 + session.contentHashCode()

    companion object {
        /** The offer [text] holds (a scanned QR code), or null when it isn't a pairing code this app understands. */
        fun parse(text: String?): Signin4PairOffer? {
            val raw = text?.trim()?.takeIf { it.isNotEmpty() && it.length < 2_000 } ?: return null
            val url = runCatching { Url(raw) }.getOrNull() ?: return null
            if (raw.substringBefore(':').lowercase() != SIGNIN4_PAIR_SCHEME) return null
            if (!url.host.equals(SIGNIN4_PAIR_HOST, ignoreCase = true)) return null
            if (url.parameters["v"] != "1") return null
            val key = url.parameters["k"]?.let(::signin4Unb64)?.takeIf { it.size == 32 } ?: return null
            val session = url.parameters["s"]?.let(::signin4Unb64)?.takeIf { it.size == 16 } ?: return null
            val addresses = url.parameters["a"].orEmpty().split(',').map { it.trim() }.filter(::isHostPort).take(8)
            if (addresses.isEmpty()) return null
            val name = url.parameters["n"]?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
            return Signin4PairOffer(key, session, addresses, name)
        }

        private fun isHostPort(value: String): Boolean {
            val port = value.substringAfterLast(':', "").toIntOrNull() ?: return false
            val host = value.substringBeforeLast(':')
            return port in 1..65535 && host.isNotEmpty() && host.all { it.isLetterOrDigit() || it in ".-[]:" }
        }
    }
}

/** The phone's first message: its one-time public key. Carries nothing of the user's. */
@Serializable
data class Signin4PairHello(val session: String, @SerialName("phone_key") val phoneKey: String)

/** The phone's second message, once its user confirmed the code: the sealed [Signin4PairSignIn]. */
@Serializable
data class Signin4PairBox(val session: String, @SerialName("phone_key") val phoneKey: String, val box: String)

/** A cookie of the gateway's session, as the desktop puts it into its own jar. */
@Serializable
data class Signin4PairCookie(
    val name: String,
    val value: String,
    val path: String? = null,
    val secure: Boolean = false,
    @SerialName("http_only") val httpOnly: Boolean = true,
    /** Unix milliseconds; null for a session cookie. */
    val expires: Long? = null,
) {
    override fun toString(): String = "Signin4PairCookie(name=$name, value=***)"
}

/**
 * What the phone hands the computer: the gateway, and whatever sign-in it can share. A password (or tailnet) session's
 * cookies can be shared: their refresh tokens may be used from both devices. A browser sign-in's tokens can't (each
 * refresh retires the last), so then only the address goes and the computer signs in itself.
 */
@Serializable
data class Signin4PairSignIn(
    val url: String,
    @SerialName("local_url") val localUrl: String? = null,
    val name: String? = null,
    val provider: String = "basic",
    @SerialName("session_token") val sessionToken: String? = null,
    val cookies: List<Signin4PairCookie> = emptyList(),
    val access: AccessToken? = null,
    @SerialName("proxy_login") val proxyLogin: ProxyBasicLogin? = null,
) {
    /** Whether the computer can sign in with what came, rather than only learning the address. */
    val signsIn: Boolean get() = sessionToken != null || cookies.isNotEmpty()

    override fun toString(): String = "Signin4PairSignIn(url=$url, signsIn=$signsIn)"

    fun encode(): ByteArray = HermesJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        /** The sign-in in [bytes], checked: a usable gateway address, or null. */
        fun decode(bytes: ByteArray): Signin4PairSignIn? = runCatching {
            HermesJson.decodeFromString(serializer(), bytes.decodeToString())
        }.getOrNull()?.takeIf { GatewayUrl.parseOrNull(it.url) != null }
    }
}

/**
 * The pairing's cryptography: X25519 key agreement, HKDF-SHA256 and AES-256-GCM, each key used for one message (the
 * same shape as HPKE's base mode). Implemented on the JVM and Android with the relay's X25519 (transport/relay).
 */
expect object Signin4PairCrypto {
    /** A new one-time private key. */
    fun newPrivate(): ByteArray

    fun publicKey(private: ByteArray): ByteArray

    /** The phone's side: [plain] sealed to [desktopKey] with the phone's one-time key pair. */
    fun seal(phonePrivate: ByteArray, phoneKey: ByteArray, desktopKey: ByteArray, session: ByteArray, plain: ByteArray): ByteArray

    /** The desktop's side: [box] opened with its private key; throws when it wasn't sealed by [phoneKey] for this session. */
    fun open(desktopPrivate: ByteArray, desktopKey: ByteArray, phoneKey: ByteArray, session: ByteArray, box: ByteArray): ByteArray

    /** The six digits both screens show (`123 456`), from both public keys and the session. */
    fun code(desktopKey: ByteArray, phoneKey: ByteArray, session: ByteArray): String
}

/** Where the desktop takes the phone's two messages: `POST <address>/luna-pair/v1/hello` and `…/box`. */
const val SIGNIN4_PAIR_PATH = "/luna-pair/v1"
const val SIGNIN4_PAIR_SCHEME = "luna"
const val SIGNIN4_PAIR_HOST = "pair"

/** URL-safe base64 without padding, as the QR code and the messages carry keys. */
fun signin4B64(bytes: ByteArray): String = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(bytes)

fun signin4Unb64(text: String): ByteArray? = runCatching { Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(text.trim()) }.getOrNull()
