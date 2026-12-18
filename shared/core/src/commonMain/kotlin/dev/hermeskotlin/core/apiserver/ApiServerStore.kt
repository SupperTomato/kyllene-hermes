package dev.hermeskotlin.core.apiserver

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.random.Random

/*
 * endpoints4: a second kind of connection beside the dashboard (GatewayConnection): Hermes's OpenAI-compatible API
 * server, `api_server` on :8642 by default, which answers only to its static bearer key (API_SERVER_KEY). The protocol
 * is the gateway's own (gateway/platforms/api_server*.py); clients that use it: liamlai88/hermes-agent-clients
 * (HermesClient.swift, MIT), tinyleed/hermes-agent-ios (HermesAgentCore.swift, MIT).
 */

/** An API server the user added: where it is and what they call it. Its key is kept apart ([ApiServerStore.key]). */
@Serializable
data class ApiServerEntry(val id: String, val url: String, val name: String? = null) {
    val gatewayUrl: GatewayUrl get() = GatewayUrl.parse(url)

    /** What lists show: the given name, else the address without its scheme. */
    val label: String get() = name?.trim()?.takeIf { it.isNotEmpty() } ?: url.substringAfter("://")
}

/**
 * The API servers added, in the app's encrypted [KeyValueStore] as the gateways' credentials are: the list under one
 * key, each bearer key under its own, never in AppSettings, a backup or a log. Nothing here touches the saved
 * dashboard gateways (GatewayRepository), which connect exactly as before.
 */
class ApiServerStore(private val store: KeyValueStore) {
    private val mutex = Mutex()
    private var loaded = false
    private val _entries = MutableStateFlow<List<ApiServerEntry>>(emptyList())

    /** Empty until the first [all] or change. */
    val entries: StateFlow<List<ApiServerEntry>> = _entries.asStateFlow()

    suspend fun all(): List<ApiServerEntry> = mutex.withLock { load() }

    suspend fun find(id: String): ApiServerEntry? = all().firstOrNull { it.id == id }

    /** Adds the server at [url] with [key], or replaces the key of the one saved there already. */
    suspend fun add(url: GatewayUrl, key: String, name: String? = null): ApiServerEntry = mutex.withLock {
        val list = load()
        val existing = list.firstOrNull { it.url == url.value }
        val entry = existing?.let { if (name.isNullOrBlank()) it else it.copy(name = name.trim()) }
            ?: ApiServerEntry(newId(list), url.value, name?.trim()?.takeIf { it.isNotEmpty() })
        store.put(keyKey(entry.id), key.trim())
        save(if (existing == null) list + entry else list.map { if (it.id == entry.id) entry else it })
        entry
    }

    /** Forgets the server and its key. */
    suspend fun remove(id: String) = mutex.withLock {
        store.remove(keyKey(id))
        if (store.get(LAST_KEY) == id) store.remove(LAST_KEY)
        save(load().filterNot { it.id == id })
    }

    suspend fun key(id: String): String? = store.get(keyKey(id))?.takeIf { it.isNotBlank() }

    /** The server last opened, so a phone with only API servers goes back to it on launch. */
    suspend fun lastOpened(): String? = store.get(LAST_KEY)

    suspend fun setLastOpened(id: String?) {
        if (id == null) store.remove(LAST_KEY) else store.put(LAST_KEY, id)
    }

    private suspend fun load(): List<ApiServerEntry> {
        if (!loaded) {
            _entries.value = store.get(LIST_KEY)
                ?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }
                .orEmpty()
            loaded = true
        }
        return _entries.value
    }

    private suspend fun save(list: List<ApiServerEntry>) {
        if (list.isEmpty()) store.remove(LIST_KEY) else store.put(LIST_KEY, HermesJson.encodeToString(SERIALIZER, list))
        _entries.value = list
    }

    private fun newId(list: List<ApiServerEntry>): String {
        while (true) {
            val id = Random.nextLong(0x1000_0000L, 0xFFFF_FFFFL).toString(16)
            if (list.none { it.id == id }) return id
        }
    }

    private companion object {
        const val LIST_KEY = "endpoints4.api_servers.v1"
        const val LAST_KEY = "endpoints4.api_servers.last"
        val SERIALIZER = ListSerializer(ApiServerEntry.serializer())
        fun keyKey(id: String) = "endpoints4.api_server_key.$id"
    }
}
