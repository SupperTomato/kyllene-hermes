package dev.hermeskotlin.android.wake

import android.app.Application
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.voice.VoiceButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The hands-free gestures (round 3), started with the wake phrase ([PhoneWake.start]); each off until it's turned on.
 * Look to talk: the front camera, only while Kyllene is in sight, Look to talk is on and a voice chat on screen waits
 * for its Talk press; looking at the phone then presses it. Shake to talk: the accelerometer, only while Kyllene is in
 * sight with it on.
 */
internal object WakeListening3Gestures {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(app: Application, settings: SettingsStore, visibility: AppVisibility, links: ChatLinks, scope: CoroutineScope) {
        val look = LookToTalk(app)
        scope.launch(Dispatchers.Main) {
            val on = settings.settings.filterNotNull().map { it.wakeListening3.lookToTalk }.distinctUntilChanged()
            combine(on, visibility.visible, VoiceButton.waitingToTalk) { wanted, visible, waiting -> wanted && visible && waiting }
                .distinctUntilChanged()
                .collectLatest { armed -> if (armed) look.watch { VoiceButton.gesture(talkOnly = true) } }
        }
        // Shake to talk: the accelerometer only while Kyllene is in sight with it on.
        val shake = PhoneShake(app)
        scope.launch(Dispatchers.Main) {
            val on = settings.settings.filterNotNull().map { it.wakeListening3.shakeToTalk }.distinctUntilChanged()
            combine(on, visibility.visible) { wanted, visible -> wanted && visible }
                .distinctUntilChanged()
                .collectLatest { armed ->
                    // Talk where a chat waits for it, a voice chat where none is on screen; hands-free listening goes on.
                    if (armed) shake.watch { if (!VoiceButton.gesture() && !VoiceButton.bound) links.follow(AppLink.VoiceChat) }
                }
        }
    }
}
