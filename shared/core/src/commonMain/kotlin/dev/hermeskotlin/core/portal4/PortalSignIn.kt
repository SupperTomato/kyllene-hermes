package dev.hermeskotlin.core.portal4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** The Nous Portal this app signs in to: the same origin the Hermes CLI and Desktop default to. */
const val NOUS_PORTAL_ORIGIN = "https://portal.nousresearch.com"

/**
 * The app's own Nous Portal sign-in, kept in the encrypted [KeyValueStore] beside the gateway credentials (never in
 * settings, backups or logs). [expiresAt] is epoch seconds, 0 when the Portal gave none.
 */
@Serializable
data class PortalTokens(val accessToken: String, val refreshToken: String = "", val scope: String = "", val expiresAt: Long = 0)

/** A pending device sign-in (`POST /api/oauth/device/code`, RFC 8628): the code to type, and where. */
data class PortalDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val verificationUriComplete: String,
    val expiresInSeconds: Long,
    val intervalSeconds: Long,
)

/** One poll of the token endpoint. */
sealed interface PortalPoll {
    data object Pending : PortalPoll
    data object SlowDown : PortalPoll
    data class Done(val tokens: PortalTokens) : PortalPoll
    data class Refused(val why: String) : PortalPoll
}

/** A Hermes Cloud agent as `GET /api/agents` lists it. [dashboardUrl] is null until it is provisioned. */
data class CloudAgent(val id: String, val name: String, val status: String, val dashboardUrl: String?, val gatewayState: String) {
    val connectable: Boolean get() = !dashboardUrl.isNullOrBlank() && dashboardUrl.startsWith("https://")
}

data class CloudOrg(val id: String, val slug: String?, val name: String, val personal: Boolean, val role: String)

sealed interface CloudAgents {
    data class Listed(val agents: List<CloudAgent>, val org: CloudOrg?) : CloudAgents
    /** A member of several orgs must pick one first (the Portal's 409 `org_selection_required`). */
    data class PickOrg(val orgs: List<CloudOrg>) : CloudAgents
    data object SignInAgain : CloudAgents
    data class Failed(val why: String) : CloudAgents
}

class PortalException(message: String) : Exception(message)

/**
 * Luna's own Nous Portal sign-in (the device-code flow the Hermes CLI uses: client `hermes-cli`, `POST
 * /api/oauth/device/code` then `/api/oauth/token`) and Hermes Cloud discovery (`GET /api/agents`), on a plain HTTP
 * client that carries no gateway credentials. Nothing here runs until the user taps Sign in on the Nous Portal page;
 * the page drives the polls while it is open. Adapted from Mercury's HermesCloudClient and PortalTokenStore (MIT),
 * which mirror Hermes Desktop's discoverCloudAgents.
 */
class PortalSignIn(
    private val client: HttpClient,
    private val store: KeyValueStore,
    private val origin: String = NOUS_PORTAL_ORIGIN,
    private val nowSeconds: () -> Long = { kotlin.time.Clock.System.now().epochSeconds },
) {
    private val lock = Mutex()

    suspend fun tokens(): PortalTokens? = runCatching { store.get(KEY)?.let { HermesJson.decodeFromString(PortalTokens.serializer(), it) } }.getOrNull()

    suspend fun signedIn(): Boolean = tokens() != null

    /** Forgets the sign-in on this device (Sign out, or Switch account before signing in again). */
    suspend fun signOut() = store.remove(KEY)

    suspend fun startDeviceSignIn(scope: String = SCOPE): PortalDeviceCode {
        val response = client.post("$origin/api/oauth/device/code") {
            header("Accept", "application/json")
            setBody(TextContent(form("client_id" to CLIENT_ID, "scope" to scope), ContentType.Application.FormUrlEncoded))
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw PortalException("HTTP ${response.status.value}")
        return parseDeviceCode(body) ?: throw PortalException("incomplete answer")
    }

    /** One poll; on [PortalPoll.Done] the tokens are already stored. */
    suspend fun poll(code: PortalDeviceCode): PortalPoll {
        val response = client.post("$origin/api/oauth/token") {
            header("Accept", "application/json")
            setBody(
                TextContent(
                    form("grant_type" to DEVICE_GRANT, "client_id" to CLIENT_ID, "device_code" to code.deviceCode),
                    ContentType.Application.FormUrlEncoded,
                ),
            )
        }
        val body = response.bodyAsText()
        if (response.status.isSuccess()) {
            val tokens = parseTokens(body, nowSeconds()) ?: return PortalPoll.Refused("incomplete answer")
            save(tokens)
            return PortalPoll.Done(tokens)
        }
        return when (val error = errorCode(body)) {
            "authorization_pending" -> PortalPoll.Pending
            "slow_down" -> PortalPoll.SlowDown
            else -> PortalPoll.Refused(error ?: "HTTP ${response.status.value}")
        }
    }

    /** A usable access token: the stored one, refreshed first when it is about to run out; null when signed out. */
    suspend fun accessToken(): String? = lock.withLock {
        val held = tokens() ?: return@withLock null
        if (held.expiresAt == 0L || held.expiresAt - REFRESH_SKEW > nowSeconds() || held.refreshToken.isBlank()) return@withLock held.accessToken
        val response = client.post("$origin/api/oauth/token") {
            header("Accept", "application/json")
            // The Portal takes the refresh token in a header, and rotates it: the new one replaces it at once.
            header("x-nous-refresh-token", held.refreshToken)
            setBody(TextContent(form("grant_type" to "refresh_token", "client_id" to CLIENT_ID), ContentType.Application.FormUrlEncoded))
        }
        val body = response.bodyAsText()
        if (response.status.isSuccess()) {
            val fresh = parseTokens(body, nowSeconds()) ?: return@withLock null
            val kept = if (fresh.refreshToken.isBlank()) fresh.copy(refreshToken = held.refreshToken) else fresh
            save(kept)
            return@withLock kept.accessToken
        }
        if (errorCode(body) in TERMINAL_REFRESH) signOut()
        null
    }

    /** The signed-in account's Hermes Cloud agents, in [org] when given. */
    suspend fun cloudAgents(org: String? = null): CloudAgents {
        val token = try {
            accessToken()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return CloudAgents.Failed(e.message ?: "")
        } ?: return CloudAgents.SignInAgain
        val response: HttpResponse = try {
            client.get("$origin/api/agents") {
                header("Accept", "application/json")
                bearerAuth(token)
                if (!org.isNullOrBlank()) parameter("org", org)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return CloudAgents.Failed(e.message ?: "")
        }
        val body = response.bodyAsText()
        return when {
            response.status.isSuccess() -> parseAgents(body)
            response.status.value == 401 -> CloudAgents.SignInAgain
            // 403: signed in without the Cloud scope; a new sign-in asks for it.
            response.status.value == 403 -> CloudAgents.SignInAgain
            response.status.value == 409 -> parseOrgPicker(body)?.let { CloudAgents.PickOrg(it) } ?: CloudAgents.Failed("HTTP 409")
            else -> CloudAgents.Failed("HTTP ${response.status.value}")
        }
    }

    private suspend fun save(tokens: PortalTokens) = store.put(KEY, HermesJson.encodeToString(PortalTokens.serializer(), tokens))

    companion object {
        const val KEY = "portal4.tokens.v1"
        const val CLIENT_ID = "hermes-cli"

        /** Inference (what every hermes-cli sign-in asks for) and listing the account's Hermes Cloud agents. */
        const val SCOPE = "inference:invoke cloud_agents:manage"
        private const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        private const val REFRESH_SKEW = 120L
        private val TERMINAL_REFRESH = setOf("invalid_grant", "invalid_token", "refresh_token_reused", "session_revoked")

        private fun form(vararg pairs: Pair<String, String>) = pairs.joinToString("&") { (k, v) -> "${k.encodeURLParameter()}=${v.encodeURLParameter()}" }

        private fun obj(body: String): JsonObject? = runCatching { HermesJson.parseToJsonElement(body) as? JsonObject }.getOrNull()

        private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

        private fun JsonObject?.long(key: String): Long? = (this?.get(key) as? JsonPrimitive)?.longOrNull

        fun errorCode(body: String): String? = obj(body).str("error")

        fun parseDeviceCode(body: String): PortalDeviceCode? {
            val root = obj(body) ?: return null
            val device = root.str("device_code") ?: return null
            val user = root.str("user_code") ?: return null
            val uri = root.str("verification_uri") ?: return null
            return PortalDeviceCode(
                deviceCode = device,
                userCode = user,
                verificationUri = uri,
                verificationUriComplete = root.str("verification_uri_complete") ?: uri,
                expiresInSeconds = root.long("expires_in") ?: 600,
                intervalSeconds = (root.long("interval") ?: 5).coerceIn(1, 30),
            )
        }

        fun parseTokens(body: String, now: Long): PortalTokens? {
            val root = obj(body) ?: return null
            val access = root.str("access_token") ?: return null
            val expiresIn = root.long("expires_in")
            return PortalTokens(
                accessToken = access,
                refreshToken = root.str("refresh_token").orEmpty(),
                scope = root.str("scope").orEmpty(),
                expiresAt = if (expiresIn != null && expiresIn > 0) now + expiresIn else 0,
            )
        }

        fun parseAgents(body: String): CloudAgents.Listed {
            val root = obj(body)
            val agents = (root?.get("agents") as? JsonArray).orEmpty().mapNotNull { row ->
                val o = row as? JsonObject ?: return@mapNotNull null
                val id = o.str("id") ?: return@mapNotNull null
                CloudAgent(id, o.str("name") ?: id, o.str("status") ?: "unknown", o.str("dashboardUrl"), o.str("dashboardGatewayState") ?: "unknown")
            }
            return CloudAgents.Listed(agents, org(root?.get("org")))
        }

        fun parseOrgPicker(body: String): List<CloudOrg>? {
            val root = obj(body) ?: return null
            if (root.str("error") != "org_selection_required") return null
            return (root["orgs"] as? JsonArray).orEmpty().mapNotNull { org(it) }
        }

        private fun org(element: JsonElement?): CloudOrg? {
            val o = element as? JsonObject ?: return null
            val id = o.str("id") ?: return null
            return CloudOrg(id, o.str("slug"), o.str("name") ?: id, (o["isPersonal"] as? JsonPrimitive)?.booleanOrNull ?: false, o.str("role") ?: "MEMBER")
        }
    }
}
