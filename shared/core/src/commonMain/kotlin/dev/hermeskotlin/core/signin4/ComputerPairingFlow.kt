package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.auth.SessionTokens
import dev.hermeskotlin.core.gateway.AccessTokens
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.HermesJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.util.date.GMTDate
import kotlinx.coroutines.CancellationException

/** The phone's side of a pairing in progress: the computer it reached, and the code both screens show. */
class Signin4PairStarted internal constructor(
    val offer: Signin4PairOffer,
    /** The address (`host:port`) that answered. */
    val address: String,
    internal val phonePrivate: ByteArray,
    internal val phoneKey: ByteArray,
    val code: String,
)

/** How the phone's part of a pairing ended. */
sealed interface Signin4PairOutcome {
    data object Sent : Signin4PairOutcome

    /** None of the computer's addresses answered: not on the same network, or a firewall in between. */
    data object Unreachable : Signin4PairOutcome

    /** The computer answered, but turned the message down (another phone got there first, or it was closed). */
    data class Refused(val status: Int) : Signin4PairOutcome
}

/**
 * The phone's side of pairing a computer: [hello] reaches the computer and gives both screens the code; [send] seals
 * the sign-in to the computer's key and hands it over, only once the user has confirmed. [client] is a plain client:
 * no gateway cookies or tokens travel with these requests.
 */
class Signin4PairSender(private val client: HttpClient) {

    /** Tries the computer's addresses in turn with the phone's one-time key; null when none answers. */
    suspend fun hello(offer: Signin4PairOffer): Signin4PairStarted? {
        val private = Signin4PairCrypto.newPrivate()
        val key = Signin4PairCrypto.publicKey(private)
        val body = HermesJson.encodeToString(Signin4PairHello.serializer(), Signin4PairHello(signin4B64(offer.session), signin4B64(key)))
        for (address in offer.addresses) {
            if (post(address, "hello", body) == 200) {
                return Signin4PairStarted(offer, address, private, key, Signin4PairCrypto.code(offer.desktopKey, key, offer.session))
            }
        }
        return null
    }

    /** Seals [signIn] to the computer that answered [started] and sends it. */
    suspend fun send(started: Signin4PairStarted, signIn: Signin4PairSignIn): Signin4PairOutcome {
        val offer = started.offer
        val sealed = Signin4PairCrypto.seal(started.phonePrivate, started.phoneKey, offer.desktopKey, offer.session, signIn.encode())
        val body = HermesJson.encodeToString(
            Signin4PairBox.serializer(),
            Signin4PairBox(signin4B64(offer.session), signin4B64(started.phoneKey), signin4B64(sealed)),
        )
        return when (val status = post(started.address, "box", body)) {
            null -> Signin4PairOutcome.Unreachable
            in 200..299 -> Signin4PairOutcome.Sent
            else -> Signin4PairOutcome.Refused(status)
        }
    }

    /** The status the computer answered with, or null when it couldn't be reached. */
    private suspend fun post(address: String, step: String, body: String): Int? = try {
        client.post("http://$address$SIGNIN4_PAIR_PATH/$step") {
            contentType(ContentType.Application.Json)
            setBody(body)
            timeout {
                connectTimeoutMillis = CONNECT_TIMEOUT_MS
                requestTimeoutMillis = REQUEST_TIMEOUT_MS
            }
        }.status.value
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 4_000L
        const val REQUEST_TIMEOUT_MS = 8_000L
    }
}

/** What a gateway's sign-in on this phone can give a computer, and what it can't (the screens say which). */
enum class Signin4PairShare {
    /** The deployment session token. */
    SessionToken,

    /** A password or tailnet session, whose cookies both devices can use. */
    Session,

    /** Only the address: a browser sign-in's tokens can't be shared, so the computer signs in itself. */
    AddressOnly,
}

/**
 * Reads what the phone can hand a computer for a gateway ([collect]) and puts it into the computer's own stores
 * ([apply]). Both sides use the encrypted stores every other gateway credential lives in.
 */
class Signin4PairCredentials(
    private val cookies: PersistentCookiesStorage,
    private val sessionTokens: SessionTokens,
    private val nativeTokens: NativeTokens,
    private val access: AccessTokens,
    private val proxyLogins: ProxyBasicLogins,
    private val gateways: GatewayRepository,
) {

    /** What [gateway]'s sign-in on this phone can give, for the phone's screen to say before anything goes. */
    suspend fun share(gateway: SavedGateway): Signin4PairShare = when {
        sessionTokens.get(gateway.gatewayUrl) != null -> Signin4PairShare.SessionToken
        nativeTokens.get(gateway.gatewayUrl) != null -> Signin4PairShare.AddressOnly
        shareableCookies(gateway).isNotEmpty() -> Signin4PairShare.Session
        else -> Signin4PairShare.AddressOnly
    }

    /** The sign-in for [gateway], as [share] says. */
    suspend fun collect(gateway: SavedGateway): Signin4PairSignIn {
        val url = gateway.gatewayUrl
        val share = share(gateway)
        return Signin4PairSignIn(
            url = gateway.url,
            localUrl = gateway.localUrl,
            name = gateway.name,
            provider = gateway.provider,
            sessionToken = if (share == Signin4PairShare.SessionToken) sessionTokens.get(url) else null,
            cookies = if (share == Signin4PairShare.Session) shareableCookies(gateway) else emptyList(),
            access = access.get(url.host),
            proxyLogin = proxyLogins.get(gateway.url),
        )
    }

    /**
     * A password or tailnet session's cookies, as the gateway's API calls send them. Another provider's (an identity
     * provider's, whose refresh tokens are single-use) aren't shared: both devices refreshing would sign both out.
     */
    private suspend fun shareableCookies(gateway: SavedGateway): List<Signin4PairCookie> {
        val sent = cookies.get(Url(gateway.gatewayUrl.resolve("api/auth/me")))
        if (sent.isEmpty()) return emptyList()
        val provider = sent.firstOrNull { SESSION_PROVIDER_COOKIE in it.name }?.value ?: gateway.provider
        if (provider !in SHAREABLE_PROVIDERS) return emptyList()
        return sent.map { Signin4PairCookie(it.name, it.value, it.path, it.secure, it.httpOnly, it.expires?.timestamp) }
    }

    /**
     * Puts [signIn] into this computer's stores and returns the gateway to open: saved, when a sign-in came with it
     * (it then opens signed in), or only built, for the sign-in screen, when just the address came.
     */
    suspend fun apply(signIn: Signin4PairSignIn): SavedGateway {
        val url = GatewayUrl.parse(signIn.url)
        val local = signIn.localUrl?.let(GatewayUrl::parseOrNull)
        signIn.access?.let { access.set(url.host, it) }
        signIn.proxyLogin?.let { login ->
            proxyLogins.set(url.value, login)
            local?.let { proxyLogins.set(it.value, login) }
        }
        if (signIn.sessionToken != null) {
            sessionTokens.set(url, signIn.sessionToken)
            nativeTokens.set(url, null)
        } else if (signIn.cookies.isNotEmpty()) {
            nativeTokens.set(url, null)
            sessionTokens.set(url, null)
            for (target in listOfNotNull(url, local)) {
                val jar = Url(target.value)
                for (cookie in signIn.cookies) {
                    cookies.addCookie(
                        jar,
                        Cookie(
                            name = cookie.name, value = cookie.value, path = cookie.path ?: "/", secure = cookie.secure,
                            httpOnly = cookie.httpOnly, domain = jar.host, expires = cookie.expires?.let { GMTDate(it) },
                        ),
                    )
                }
            }
        }
        val gateway = SavedGateway(url.value, provider = signIn.provider, name = signIn.name, localUrl = local?.value?.takeIf { it != url.value })
        return if (signIn.signsIn) gateways.save(gateway) else gateway
    }

    private companion object {
        /** The gateway's provider cookie (`hermes_session_provider`, maybe prefixed and per-gateway). */
        const val SESSION_PROVIDER_COOKIE = "hermes_session_provider"

        /** Providers whose refresh token two devices may both use: the password, and the tailnet sign-in. */
        val SHAREABLE_PROVIDERS = setOf("basic", SIGNIN4_TAILNET_PROVIDER)
    }
}
