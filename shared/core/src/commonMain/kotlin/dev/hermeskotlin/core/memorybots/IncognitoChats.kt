package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How marking a chat incognito went. */
enum class IncognitoMarkResult { Marked, NoPlugin, Failed }

/**
 * Incognito chats: a temporary chat (chats3's TemporaryChats, deleted from the gateway and this device once left)
 * that also keeps the agent's memory tool out, through the memory guard plugin. The new chat is marked before its
 * first message ([arm]); once it has a stored session it is marked on the gateway ([adopt]). Kept in memory only:
 * the chat itself goes when it's left, and the gateway's mark expires on its own.
 */
class IncognitoChats(private val guard: MemoryGuardApi) {
    private val _armed = MutableStateFlow<Long?>(null)

    /** The nonce of the new chat marked incognito before it was sent to. */
    val armed: StateFlow<Long?> = _armed.asStateFlow()

    private val _marked = MutableStateFlow<Map<String, IncognitoMarkResult>>(emptyMap())

    /** Chats marked this run, by `gateway \u0001 session`, with how the mark went. */
    val marked: StateFlow<Map<String, IncognitoMarkResult>> = _marked.asStateFlow()

    fun arm(nonce: Long, on: Boolean) {
        _armed.value = if (on) nonce else _armed.value.takeUnless { it == nonce }
    }

    fun result(gateway: GatewayUrl, sessionId: String?): IncognitoMarkResult? = sessionId?.let { _marked.value[key(gateway, it)] }

    /** The armed chat [nonce] got its stored session: it's marked incognito on the gateway now. */
    suspend fun adopt(nonce: Long, gateway: GatewayUrl, profile: String?, sessionId: String): IncognitoMarkResult? {
        if (_armed.value != nonce) return null
        _armed.value = null
        val result = when (val r = guard.setIncognito(gateway, profile, sessionId, true)) {
            is ApiResult.Success -> IncognitoMarkResult.Marked
            else -> if (MemoryGuardApi.missing(r)) IncognitoMarkResult.NoPlugin else IncognitoMarkResult.Failed
        }
        _marked.update { it + (key(gateway, sessionId) to result) }
        return result
    }

    /** The chat was left (and deleted): its mark goes too, best effort. */
    suspend fun leave(gateway: GatewayUrl, profile: String?, sessionId: String) {
        val k = key(gateway, sessionId)
        if (_marked.value[k] != IncognitoMarkResult.Marked) return
        _marked.update { it - k }
        runCatching { guard.setIncognito(gateway, profile, sessionId, false) }
    }

    private fun key(gateway: GatewayUrl, sessionId: String) = gateway.value + "\u0001" + sessionId
}
