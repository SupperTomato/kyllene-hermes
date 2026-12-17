package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.DictationClips
import org.koin.mp.KoinPlatform

/**
 * How dictation listens, round 2: the dictation recordings kept until they're written down ([clips]). The app's,
 * from Koin; none in tests and previews.
 */
object Listening2 {
    /** The app's kept dictation recordings; null without a device to keep them on. */
    fun clips(): DictationClips? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DictationClips>() }.getOrNull()
}
