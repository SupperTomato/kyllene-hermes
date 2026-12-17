package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * A small value kept in the encrypted [KeyValueStore] under [key]: read once at start, then changed in memory at once
 * and saved behind, the newest value winning when writes queue up. [loaded] says when the stored copy has been read.
 */
open class PhoneAccessKept<T>(
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val key: String,
    private val serializer: KSerializer<T>,
    private val empty: T,
) {
    private val _value = MutableStateFlow(empty)
    val value: StateFlow<T> = _value.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val writes = Mutex()
    private var changedBeforeLoad = false

    init {
        scope.launch {
            val stored = store.get(key)?.let { runCatching { HermesJson.decodeFromString(serializer, it) }.getOrNull() }
            // A change made before the read finished wins over the stored copy.
            if (stored != null && !changedBeforeLoad) _value.value = stored
            _loaded.value = true
        }
    }

    fun update(change: (T) -> T): T {
        changedBeforeLoad = true
        val next = _value.updateAndGet(change)
        scope.launch {
            writes.withLock { if (_value.value == next) store.put(key, HermesJson.encodeToString(serializer, next)) }
        }
        return next
    }
}

/**
 * Which agents may use what on this phone through the connector, per gateway (by its address) and profile. Kept on the
 * phone only: the phone's choices are the ones that count, and the gateway learns them from each registration.
 */
class PhoneAccessStore(store: KeyValueStore, scope: CoroutineScope) : PhoneAccessKept<Map<String, List<PhoneAgentAccess>>>(
    store, scope, "phone.access.agents.v1",
    MapSerializer(String.serializer(), ListSerializer(PhoneAgentAccess.serializer())), emptyMap(),
) {
    fun forGateway(gateway: String): List<PhoneAgentAccess> = value.value[gateway].orEmpty()

    fun agent(gateway: String, profile: String): PhoneAgentAccess? = forGateway(gateway).firstOrNull { it.profile == profile }

    /**
     * Sets [access] for its profile on [gateway]. An entry with nothing in it stays: on a gateway with Kyllene's own
     * plugin it still limits that agent, where an agent with no entry keeps every tool switched on.
     */
    fun set(gateway: String, access: PhoneAgentAccess) {
        update { all ->
            val list = all[gateway].orEmpty().filter { it.profile != access.profile } + access
            all + (gateway to list.sortedBy { it.profile })
        }
    }

    /** Forgets [profile]'s entry on [gateway]: through the connector it has no access again. */
    fun remove(gateway: String, profile: String) {
        update { all ->
            val list = all[gateway].orEmpty().filter { it.profile != profile }
            if (list.isEmpty()) all - gateway else all + (gateway to list)
        }
    }
}
