package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.sessions.MACHINE_SOURCES
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One chat of the all-profiles list: the stored row and the profile that owns it (its name, `default` the default). */
data class ProfiledChat(val profile: String, val session: SessionSummary) {
    /** Rows of two profiles can share an id (a copied profile): the list keys them by both. */
    val key: String get() = "$profile/${session.id}"
}

/** What the all-profiles list read, and the profiles whose chats couldn't be read. */
data class AllProfilesPage(val chats: List<ProfiledChat>, val failedProfiles: List<String> = emptyList())

/**
 * Every profile's chats in one list, newest first (hermes_cli/web_routers/profiles.py `GET /api/profiles/sessions`,
 * "Unified, read-only session list aggregated across ALL profiles", which tags each row with its `profile`). A gateway
 * without that route is read one profile at a time through `GET /api/sessions` and merged here the same way.
 */
class AllProfilesChatsApi(private val client: HttpClient, private val sessions: SessionsApi = SessionsApi(client)) {

    suspend fun list(url: GatewayUrl, limit: Int = DEFAULT_LIMIT, fallbackProfiles: () -> List<String> = { emptyList() }): ApiResult<AllProfilesPage> {
        val result = apiCall {
            client.get(url.resolve("api/profiles/sessions")) {
                parameter("profile", "all")
                parameter("order", "recent")
                parameter("archived", "exclude")
                parameter("limit", limit.coerceIn(1, 500))
                parameter("exclude_sources", MACHINE_SOURCES.joinToString(","))
            }
        }
        if (result is ApiResult.Failed && result.status == 404) return perProfile(url, limit, fallbackProfiles())
        return result.map { parseAllProfilesPage(it.bodyAsText()) }
    }

    /** One read per profile, merged by recency: the gateway lacks the aggregated route. */
    private suspend fun perProfile(url: GatewayUrl, limit: Int, profiles: List<String>): ApiResult<AllProfilesPage> {
        if (profiles.isEmpty()) return ApiResult.Failed(404, "This gateway can't list every profile's chats.")
        val reads = coroutineScope {
            profiles.map { name -> async { name to sessions.list(url, limit = limit.coerceAtMost(100), profile = name) } }.awaitAll()
        }
        val ok = reads.mapNotNull { (name, read) -> (read as? ApiResult.Success)?.let { name to it.value.sessions } }
        if (ok.isEmpty()) return reads.first().second.map { AllProfilesPage(emptyList()) }
        val chats = ok.flatMap { (name, rows) -> rows.map { ProfiledChat(name, it) } }
        return ApiResult.Success(AllProfilesPage(mergeAllProfiles(chats).take(limit), reads.filter { it.second !is ApiResult.Success }.map { it.first }))
    }

    companion object {
        const val DEFAULT_LIMIT = 100
    }
}

/** The aggregated route's body: `sessions` rows each tagged with `profile`, and `errors` naming profiles it couldn't read. */
fun parseAllProfilesPage(body: String): AllProfilesPage {
    val root = runCatching { HermesJson.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return AllProfilesPage(emptyList())
    val chats = (root["sessions"] as? JsonArray).orEmpty().mapNotNull { row ->
        val obj = row as? JsonObject ?: return@mapNotNull null
        val profile = (obj["profile"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val session = runCatching { HermesJson.decodeFromJsonElement(SessionSummary.serializer(), obj) }.getOrNull() ?: return@mapNotNull null
        ProfiledChat(profile, session)
    }
    val failed = (root["errors"] as? JsonArray).orEmpty().mapNotNull {
        ((it as? JsonObject)?.get("profile") as? JsonPrimitive)?.contentOrNull
    }.distinct()
    return AllProfilesPage(mergeAllProfiles(chats), failed)
}

/** Newest activity first; one row per profile and id. */
fun mergeAllProfiles(chats: List<ProfiledChat>): List<ProfiledChat> =
    chats.distinctBy { it.key }.sortedByDescending { it.session.activityAt ?: 0.0 }

/** The all-profiles list's filter chips. */
enum class AllProfilesFilter { All, Active, Unread }

/** What a row of the all-profiles list says of its chat, after Hermes Desktop's sidebar states. */
enum class AllProfilesState { Working, NeedsYou, NewReply, Ready }

/**
 * A row's state: [waiting] on the user beats a running turn, which beats a reply not yet read (the gateway's shared
 * read flag). [running] comes from the gateway's live list; `is_active` only says the chat was busy in the last few
 * minutes, so it never makes a row Working (see [keeps]).
 */
fun allProfilesState(chat: ProfiledChat, running: Boolean, waiting: Boolean): AllProfilesState = when {
    waiting -> AllProfilesState.NeedsYou
    running -> AllProfilesState.Working
    chat.session.unread -> AllProfilesState.NewReply
    else -> AllProfilesState.Ready
}

/**
 * Whether [chat] in [state] stays in the list under this filter: Active keeps working and waiting chats and ones busy
 * in the last few minutes (`is_active`); Unread keeps new replies and waiting ones.
 */
fun AllProfilesFilter.keeps(chat: ProfiledChat, state: AllProfilesState): Boolean = when (this) {
    AllProfilesFilter.All -> true
    AllProfilesFilter.Active -> state == AllProfilesState.Working || state == AllProfilesState.NeedsYou || chat.session.isActive
    AllProfilesFilter.Unread -> state == AllProfilesState.NewReply || state == AllProfilesState.NeedsYou
}
