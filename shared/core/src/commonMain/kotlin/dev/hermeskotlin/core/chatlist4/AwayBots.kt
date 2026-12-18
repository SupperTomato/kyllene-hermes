package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.profiles.Profile
import dev.hermeskotlin.core.profiles.ProfilesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Another signed-in gateway's bots (its profiles), as the Bots roster last read them. */
data class AwayBots(
    val gateway: SavedGateway,
    val bots: List<Profile> = emptyList(),
    val loading: Boolean = true,
    /** The last read failed; [bots] are from before, if any. */
    val failed: Boolean = false,
)

/**
 * The Bots roster's other gateways (chatlist4, after k02miu/hermes-client's server+profile roster): every saved
 * gateway the user is signed in to but the one in use, each with its profiles as bots, read over REST
 * (`GET /api/profiles`). [watch] reads them while the roster is on screen and stops when it goes: no socket is
 * opened and nothing is read in the background. A bot is keyed by its gateway and profile.
 */
class AwayBotsReader(
    private val profiles: ProfilesApi,
    private val gateways: GatewayRepository,
    private val auth: AuthApi,
    private val everyMs: Long = AWAY_BOTS_EVERY_MS,
) {
    private val _state = MutableStateFlow<List<AwayBots>>(emptyList())
    val state: StateFlow<List<AwayBots>> = _state.asStateFlow()

    /** Reads the other gateways now and every [everyMs] until cancelled, for the roster beside [bound]. */
    suspend fun watch(bound: GatewayUrl) {
        while (true) {
            refresh(bound)
            delay(everyMs)
        }
    }

    /** One read of every signed-in gateway but [bound]; one that can't be read keeps what it showed. */
    suspend fun refresh(bound: GatewayUrl) {
        val others = gateways.all().ordered.filter { it.gatewayUrl != bound && auth.hasStoredSession(it.gatewayUrl) }
        val known = _state.value.associateBy { it.gateway.url }
        _state.value = others.map { known[it.url] ?: AwayBots(it) }
        if (others.isEmpty()) return
        val read = coroutineScope {
            others.map { gw -> async { gw to profiles.roster(gw.gatewayUrl) } }.awaitAll()
        }
        _state.value = read.map { (gw, result) ->
            when (result) {
                is ApiResult.Success -> AwayBots(gw, result.value.profiles.sortedWith(compareBy({ !it.isDefault }, { it.label.lowercase() })), loading = false)
                else -> AwayBots(gw, known[gw.url]?.bots.orEmpty(), loading = false, failed = true)
            }
        }
    }

    /** The roster went to another gateway, or was turned off: what was read goes. */
    fun clear() {
        _state.value = emptyList()
    }
}

/** How often the roster reads the other gateways' bots again while it's on screen. */
const val AWAY_BOTS_EVERY_MS = 60_000L
