package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The Qwen server the user set up: its [address] (Luna's proxy, `host:port`, or DashScope's own `wss://` address with
 * `?model=`), the [key] it takes (the proxy's token, or a DashScope key), and an optional [voice].
 */
@Serializable
data class QwenLiveServer(val address: String = "", val key: String = "", val voice: String = "") {
    /** The WebSocket address; null when [address] isn't one. */
    val url: String? get() = qwenLiveWebSocketUrl(address)

    val ready: Boolean get() = url != null
}

/**
 * Where the Qwen server's address and key live: the device's encrypted [KeyValueStore], as the gateway's sign-in and
 * service tokens do; never in settings (which sync and back up) or in a log.
 */
class QwenLiveServers(private val store: KeyValueStore) {
    suspend fun load(): QwenLiveServer? =
        store.get(KEY)?.let { runCatching { json.decodeFromString(QwenLiveServer.serializer(), it) }.getOrNull() }

    suspend fun save(server: QwenLiveServer) {
        val clean = server.copy(address = server.address.trim(), key = server.key.trim(), voice = server.voice.trim())
        if (clean == QwenLiveServer()) store.remove(KEY) else store.put(KEY, json.encodeToString(QwenLiveServer.serializer(), clean))
    }

    suspend fun clear() = store.remove(KEY)

    private companion object {
        const val KEY = "engines4.qwen_live_server"
        val json = Json { ignoreUnknownKeys = true }
    }
}
