package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/**
 * Read aloud's app-wide objects (round 3), made from the app's own the first time they're asked for, so no module has
 * to list them: the store of replies that didn't play. Null in previews and tests without the app.
 */
object VoiceOutput3Services {
    private var unplayedStore: UnplayedReplyStore? = null
    private var voices: GatewayVoicesApi? = null

    /** The Kokoro offline voice, where the app has one (Android's `full` flavour). */
    fun kokoro(): dev.hermeskotlin.core.voice.engines.KokoroVoice? =
        runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<dev.hermeskotlin.core.voice.engines.KokoroVoice>() }.getOrNull()

    /** The gateway's voices: lists, samples, and the profile's voice in its config ([GatewayVoicesApi]). */
    fun gatewayVoices(): GatewayVoicesApi? = voices ?: runCatching {
        KoinPlatform.getKoinOrNull()?.let { koin ->
            val client = koin.getOrNull<HttpClient>() ?: return@let null
            val config = koin.getOrNull<ConfigApi>() ?: return@let null
            GatewayVoicesApi(client, config)
        }
    }.getOrNull()?.also { voices = it }

    /** The replies kept for a Replay ([UnplayedReplyStore]), in the app's key-value store. */
    fun unplayed(): UnplayedReplyStore? = unplayedStore ?: runCatching {
        KoinPlatform.getKoinOrNull()?.getOrNull<KeyValueStore>()?.let { store ->
            UnplayedReplyStore(store, now = { Clock.System.now().toEpochMilliseconds() })
        }
    }.getOrNull()?.also { unplayedStore = it }
}
