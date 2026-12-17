package dev.hermeskotlin.android.wake

import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchGate
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchRing
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchUse
import org.koin.mp.KoinPlatform

/*
 * The wake phrase's round-3 extras (hands-free listening): Voice Match at the wake phrase, and what the listener needs
 * for it. PhoneWake calls these with a line each.
 */

/**
 * Whether the wake listen opens its own microphone first ([dev.hermeskotlin.core.voice.handsfree.PreBufferedMic]):
 * with Catch the first words on, and always with Voice Match at the wake phrase, which checks what that microphone
 * heard.
 */
internal fun wakeListening3PreBuffer(settings: SettingsStore): Boolean {
    val prefs = settings.settings.value?.wakeListening3 ?: return false
    return prefs.preBufferMic || prefs.voiceMatch && prefs.voiceMatchWake
}

/**
 * Whether the voice that just said the wake phrase may wake the app: Voice Match off, nothing enrolled, no model, or
 * no audio of it at all (a recognizer that kept its own microphone) let it through, as without Voice Match.
 */
internal fun wakeListening3VoiceOk(heard: VoiceMatchRing): Boolean {
    val gate = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceMatchGate>() }.getOrNull() ?: return true
    return runCatching { gate.accepts(VoiceMatchUse.Wake, heard.snapshot()) }.getOrDefault(true)
}
