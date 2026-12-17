package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.storage.KeyValueStore
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/**
 * Read aloud's app-wide objects (round 3), made from the app's own the first time they're asked for, so no module has
 * to list them: the store of replies that didn't play. Null in previews and tests without the app.
 */
object VoiceOutput3Services {
    private var unplayedStore: UnplayedReplyStore? = null

    /** The replies kept for a Replay ([UnplayedReplyStore]), in the app's key-value store. */
    fun unplayed(): UnplayedReplyStore? = unplayedStore ?: runCatching {
        KoinPlatform.getKoinOrNull()?.getOrNull<KeyValueStore>()?.let { store ->
            UnplayedReplyStore(store, now = { Clock.System.now().toEpochMilliseconds() })
        }
    }.getOrNull()?.also { unplayedStore = it }
}
