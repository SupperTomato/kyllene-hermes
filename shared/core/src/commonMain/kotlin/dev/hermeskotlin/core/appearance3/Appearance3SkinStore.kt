package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.network.HermesJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The skin the connected gateway announces: `gateway.ready`'s `skin` when the socket comes up, then each
 * `skin.changed` (a `/skin` on the server, or its skin file edited). Only what the open connection already receives is
 * read; nothing is asked of the gateway. The last one is kept on the device, so the app opens in it before it connects.
 * Made only once the app follows the skin (Settings › Appearance).
 */
class Appearance3SkinStore(
    private val connection: GatewayConnection,
    private val store: KeyValueStore,
    scope: CoroutineScope,
) {
    private val _skin = MutableStateFlow<Appearance3GatewaySkin?>(null)

    /** The gateway's skin; null until one is known (or when its skin has no colours). */
    val skin: StateFlow<Appearance3GatewaySkin?> = _skin.asStateFlow()

    init {
        scope.launch {
            if (_skin.value == null) _skin.value = runCatching { store.get(KEY)?.let(::decode) }.getOrNull()
            announced().collect { next ->
                if (next == _skin.value) return@collect
                _skin.value = next
                runCatching { store.put(KEY, encode(next)) }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun announced() = connection.state.flatMapLatest { state ->
        val connected = state as? ConnectionState.Connected ?: return@flatMapLatest emptyFlow()
        flow {
            Appearance3GatewaySkin.parse(connected.ready["skin"])?.let { emit(it) }
            emitAll(
                connected.client.events
                    .filter { it.type == SKIN_CHANGED }
                    .map { Appearance3GatewaySkin.parse(it.payload) }
                    .filter { it != null }
                    .map { it!! },
            )
        }
    }

    internal companion object {
        const val KEY = "appearance3.skin.v1"
        const val SKIN_CHANGED = "skin.changed"
        private val roles = MapSerializer(String.serializer(), String.serializer())

        fun encode(skin: Appearance3GatewaySkin): String = buildJsonObject {
            put("name", skin.name)
            put("colors", HermesJson.encodeToJsonElement(roles, skin.colors))
            put("light_colors", HermesJson.encodeToJsonElement(roles, skin.lightColors))
            put("dark_colors", HermesJson.encodeToJsonElement(roles, skin.darkColors))
        }.toString()

        fun decode(text: String): Appearance3GatewaySkin? =
            Appearance3GatewaySkin.parse(HermesJson.parseToJsonElement(text) as? JsonObject)
    }
}
