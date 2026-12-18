package dev.hermeskotlin.android.wake

import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.InMemoryReadAloudVoices
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.ui.voice.LaterRepliesAloud
import dev.hermeskotlin.ui.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.core.Koin

/**
 * Starts Read background results aloud for the app's lifetime: its own voice (a [VoiceController] no screen drives, on
 * the main thread as Read aloud expects), following the setting. Nothing is read until the setting is on and a request
 * was spoken.
 */
fun startLaterRepliesAloud(koin: Koin, appScope: CoroutineScope) {
    val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val voice = VoiceController(
        koin.get(), koin.get(), koin.get(), main, appScope,
        readAloudVoices = koin.getOrNull<ReadAloudVoices>() ?: InMemoryReadAloudVoices(),
        readAloudKeepAlive = koin.getOrNull(),
    )
    val enabled = koin.get<SettingsStore>().settings.map { it?.readLaterRepliesAloud == true }.stateIn(main, SharingStarted.Eagerly, false)
    LaterRepliesAloud(koin.get(), voice, enabled, main).start()
    // The watch's chat too, read on the watch, and the watch as a reader of spoken replies (talkwatch4).
    dev.hermeskotlin.android.wear.startTalkWatch4(koin, voice, enabled, main)
}
