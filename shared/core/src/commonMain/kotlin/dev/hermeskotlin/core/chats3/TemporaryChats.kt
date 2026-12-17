package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** A temporary chat that has a stored session on the gateway, to delete once it's left. */
@Serializable
data class TemporaryChat(val gateway: String, val profile: String? = null, val sessionId: String)

/** How leaving a temporary chat went. */
enum class TemporaryLeave { Deleted, KeptAfterFailure, NotTemporary }

/**
 * Temporary chats: a new chat the user marks temporary (before its first message) is deleted from the gateway, with its
 * copy on this device, as soon as another chat is opened. One whose delete fails stays listed here and is tried again
 * the next time the app starts on that gateway ([sweep]). Saved and pinned messages from it stay on this device.
 */
class TemporaryChats(
    private val store: KeyValueStore,
    private val sessions: SessionsApi,
    private val cache: OfflineCache?,
) {
    private val mutex = Mutex()
    private var loaded = false
    private val _chats = MutableStateFlow<List<TemporaryChat>>(emptyList())

    /** Temporary chats with a stored session, not yet deleted. */
    val chats: StateFlow<List<TemporaryChat>> = _chats.asStateFlow()

    private val _armed = MutableStateFlow<Long?>(null)

    /** The nonce of the new chat marked temporary before it was sent to; null when none is. */
    val armed: StateFlow<Long?> = _armed.asStateFlow()

    /** Marks the open new chat ([nonce]) temporary, or not. */
    fun arm(nonce: Long, on: Boolean) {
        _armed.value = if (on) nonce else _armed.value.takeUnless { it == nonce }
    }

    fun isTemporary(gateway: String, sessionId: String?): Boolean =
        sessionId != null && _chats.value.any { it.gateway == gateway && it.sessionId == sessionId }

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** The armed new chat [nonce] got its stored session [sessionId]: it's temporary from now on. */
    suspend fun adopt(nonce: Long, gateway: String, profile: String?, sessionId: String) = mutex.withLock {
        if (_armed.value != nonce) return@withLock
        _armed.value = null
        val list = stored()
        if (list.none { it.gateway == gateway && it.sessionId == sessionId }) write(list + TemporaryChat(gateway, profile, sessionId))
    }

    /** The chat [sessionId] was left: deleted when it's temporary. */
    suspend fun leave(gateway: GatewayUrl, sessionId: String): TemporaryLeave {
        val chat = mutex.withLock { stored().firstOrNull { it.gateway == gateway.value && it.sessionId == sessionId } }
            ?: return TemporaryLeave.NotTemporary
        return if (delete(gateway, chat)) TemporaryLeave.Deleted else TemporaryLeave.KeptAfterFailure
    }

    /** Deletes the temporary chats left on [gateway] by a run that ended before it could (the app was closed). */
    suspend fun sweep(gateway: GatewayUrl, except: String? = null) {
        val left = mutex.withLock { stored().filter { it.gateway == gateway.value && it.sessionId != except } }
        left.forEach { delete(gateway, it) }
    }

    private suspend fun delete(gateway: GatewayUrl, chat: TemporaryChat): Boolean {
        val result = sessions.delete(gateway, chat.sessionId, chat.profile)
        if (result !is ApiResult.Success) return false
        cache?.forgetChat(gateway, chat.profile, chat.sessionId)
        mutex.withLock { write(stored() - chat) }
        return true
    }

    private suspend fun write(list: List<TemporaryChat>) {
        if (list.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, list))
        _chats.value = list
    }

    private suspend fun stored(): List<TemporaryChat> {
        if (loaded) return _chats.value
        val list = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _chats.value = list
        return list
    }

    private companion object {
        const val KEY = "chats3.temporary_chats.v1"
        val SERIALIZER = ListSerializer(TemporaryChat.serializer())
    }
}
